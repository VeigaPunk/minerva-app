package com.minervaapk.data;

import org.json.JSONException;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Sideload search order: LibGen then Gutenberg for books; arXiv IDs direct, otherwise Sci-Hub, arXiv, Semantic Scholar. */
final class Shelf {
    private static final int PAPER_LIMIT = 8;
    private static final long TOPIC_SCIHUB_BUDGET_MS = 20_000L;
    private static final int TOPIC_TIMEOUT_LIMIT = 2;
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

    /** arXiv IDs go straight to arXiv; other papers try Sci-Hub, then arXiv, then Semantic Scholar for DOIs. */
    List<Work> papers(long ticket, String term) throws IOException, JSONException, XmlPullParserException {
        String doi = CatalogUrls.doi(term);
        if (doi == null && CatalogUrls.arxivId(term) != null) {
            return repo.fetch(ticket, CatalogUrls.papers(term, null), CatalogUrls.Source.ARXIV, ArxivFeed::read);
        }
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
                if (works.isEmpty()) throw new CatalogRepository.Notice(CatalogRepository.NO_OPEN_PDF);
                PdfProbe.Result probe = repo.probePdf(ticket, works.get(0).getDownloadUrl());
                if (probe == PdfProbe.Result.UNAVAILABLE) throw new CatalogRepository.Notice(CatalogRepository.PDF_UNAVAILABLE);
                if (probe != PdfProbe.Result.PDF) throw new CatalogRepository.Notice(CatalogRepository.NO_OPEN_PDF);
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
        long deadline = System.currentTimeMillis() + TOPIC_SCIHUB_BUDGET_MS;
        int timeouts = 0;
        for (Work candidate : candidates) {
            // A blocked Sci-Hub host times out repeatedly; give up early so arXiv can answer.
            if (hits.size() == PAPER_LIMIT || timeouts >= TOPIC_TIMEOUT_LIMIT || System.currentTimeMillis() >= deadline) break;
            URI pdf;
            try {
                pdf = URI.create(candidate.getDownloadUrl());
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            try {
                if (hasPdf(ticket, pdf, deadline)) hits.add(candidate);
            } catch (SocketTimeoutException timeout) {
                timeouts++;
            }
        }
        if (!hits.isEmpty()) return hits;
        return repo.fetch(ticket, CatalogUrls.papers(term, null), CatalogUrls.Source.ARXIV, ArxivFeed::read);
    }

    /** Probes a Sci-Hub PDF URL without reading its body. Provider failures are a miss; cancellation is rethrown. */
    private boolean hasPdf(long ticket, URI uri) throws InterruptedIOException {
        try {
            return hasPdf(ticket, uri, 0L);
        } catch (SocketTimeoutException timeout) {
            return false;
        }
    }

    /** Same probe under a wall-clock budget (0 means none); timeouts are thrown so callers can stop retrying. */
    private boolean hasPdf(long ticket, URI uri, long deadline) throws InterruptedIOException {
        try {
            for (int redirects = 0; ; redirects++) {
                long remaining = deadline > 0 ? deadline - System.currentTimeMillis() : 8_000L;
                if (remaining <= 0 || !CatalogUrls.allowedRedirect(uri, Mirrors.SCI_HUB)) return false;
                HttpURLConnection connection = repo.open(ticket, uri, Mirrors.SCI_HUB);
                try {
                    connection.setConnectTimeout((int) Math.min(8_000L, remaining));
                    long readRemaining = deadline > 0 ? deadline - System.currentTimeMillis() : 12_000L;
                    if (readRemaining <= 0) return false;
                    connection.setReadTimeout((int) Math.min(12_000L, readRemaining));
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
        } catch (SocketTimeoutException timeout) {
            repo.rethrowIfCancelled(ticket, timeout);
            throw timeout;
        } catch (IOException | RuntimeException failure) {
            repo.rethrowIfCancelled(ticket, failure);
            return false;
        }
    }
}
