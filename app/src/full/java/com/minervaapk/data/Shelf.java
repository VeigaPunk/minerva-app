package com.minervaapk.data;

import org.json.JSONException;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Sideload search order: LibGen then Gutenberg for books; Sci-Hub, arXiv, then Semantic Scholar for papers. */
final class Shelf {
    private static final int PAPER_LIMIT = 8;
    private final CatalogRepository repo;

    Shelf(CatalogRepository repo) { this.repo = repo; }

    /** LibGen mirrors first; a mirror that fails or has no EPUB/PDF rows falls through to the next, then Gutenberg. */
    List<Work> books(long ticket, String term) throws IOException, JSONException, XmlPullParserException {
        for (String mirror : Mirrors.LIBGEN_MIRRORS) {
            try {
                List<Work> found = repo.fetch(ticket, Mirrors.libgenSearch(mirror, term), Mirrors.LIBGEN,
                        in -> LibgenHtml.read(in, mirror));
                if (!found.isEmpty()) return found;
            } catch (IOException | RuntimeException miss) {
                repo.rethrowIfCancelled(ticket, miss);
            }
        }
        return repo.fetch(ticket, Gutendex.search(term), Gutendex.SOURCE, Gutendex::books);
    }

    /** Sci-Hub first (Crossref supplies metadata), then arXiv, then Semantic Scholar for DOIs. */
    List<Work> papers(long ticket, String term) throws IOException, JSONException, XmlPullParserException {
        String doi = CatalogUrls.doi(term);
        if (doi != null) {
            URI sciHub;
            try {
                sciHub = Mirrors.sciHubPdf(doi);
            } catch (IllegalArgumentException invalid) {
                sciHub = null;
            }
            if (sciHub != null && hasPdf(ticket, sciHub)) {
                String pdfUrl = sciHub.toASCIIString();
                try {
                    List<Work> found = repo.fetch(ticket, Crossref.doiUrl(doi), Crossref.SOURCE,
                            in -> Crossref.doiPaper(in, doi, pdfUrl));
                    if (!found.isEmpty()) return found;
                } catch (IOException | JSONException | XmlPullParserException | RuntimeException missing) {
                    repo.rethrowIfCancelled(ticket, missing);
                }
                return Collections.singletonList(new Work(doi, doi, "", "Sci-Hub", pdfUrl, "pdf"));
            }
            List<Work> works = repo.fetch(ticket, CatalogUrls.papers(term, doi), CatalogUrls.Source.ARXIV, ArxivFeed::read);
            if (works.isEmpty()) {
                works = repo.fetch(ticket, CatalogUrls.semanticScholar(doi), CatalogUrls.Source.SEMANTIC_SCHOLAR,
                        CatalogJson::semanticScholar);
                // Semantic Scholar's open-access link can be a publisher landing page, not a PDF.
                if (works.isEmpty() || !repo.servesPdf(ticket, works.get(0).getDownloadUrl())) {
                    throw new CatalogRepository.Notice(CatalogRepository.NO_OPEN_PDF);
                }
            }
            return works;
        }
        List<Work> candidates;
        try {
            candidates = repo.fetch(ticket, Crossref.searchUrl(term), Crossref.SOURCE, Crossref::sciHubPapers);
        } catch (IOException | JSONException | XmlPullParserException | RuntimeException unreachable) {
            repo.rethrowIfCancelled(ticket, unreachable);
            candidates = Collections.emptyList();
        }
        List<Work> hits = new ArrayList<>(Math.min(candidates.size(), PAPER_LIMIT));
        for (Work candidate : candidates) {
            if (hits.size() == PAPER_LIMIT) break;
            URI pdf;
            try {
                pdf = URI.create(candidate.getDownloadUrl());
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            if (hasPdf(ticket, pdf)) hits.add(candidate);
        }
        if (!hits.isEmpty()) return hits;
        return repo.fetch(ticket, CatalogUrls.papers(term, null), CatalogUrls.Source.ARXIV, ArxivFeed::read);
    }

    /** Probes a Sci-Hub PDF URL without reading its body. Provider failures are a miss; cancellation is rethrown. */
    private boolean hasPdf(long ticket, URI uri) throws InterruptedIOException {
        try {
            for (int redirects = 0; ; redirects++) {
                if (!CatalogUrls.allowedRedirect(uri, Mirrors.SCI_HUB)) return false;
                HttpURLConnection connection = repo.open(ticket, uri, Mirrors.SCI_HUB);
                try {
                    connection.setConnectTimeout(8_000);
                    connection.setReadTimeout(12_000);
                    int status = connection.getResponseCode();
                    if (CatalogRepository.isRedirect(status)) {
                        String location = connection.getHeaderField("Location");
                        if (redirects == 3 || location == null || location.isEmpty()) return false;
                        uri = uri.resolve(location);
                        continue;
                    }
                    String type = connection.getContentType();
                    return (status == 200 || status == 206) && type != null
                            && type.trim().toLowerCase(Locale.ROOT).startsWith("application/pdf");
                } finally {
                    repo.release(connection);
                }
            }
        } catch (IOException | RuntimeException failure) {
            repo.rethrowIfCancelled(ticket, failure);
            return false;
        }
    }
}
