package com.minervaapk.data;

import org.json.JSONException;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.List;

/** Play search order: Project Gutenberg for books; arXiv, then Semantic Scholar open-access PDFs for papers. */
final class Shelf {
    private final CatalogRepository repo;

    Shelf(CatalogRepository repo) { this.repo = repo; }

    List<Work> books(long ticket, String term) throws IOException, JSONException, XmlPullParserException {
        return repo.fetch(ticket, GutenbergFeed.search(term), GutenbergFeed.SOURCE, GutenbergFeed::read);
    }

    /** arXiv answers topics, arXiv IDs and DOIs; a DOI arXiv lacks falls back to Semantic Scholar's open-access PDF. */
    List<Work> papers(long ticket, String term) throws IOException, JSONException, XmlPullParserException {
        String doi = CatalogUrls.doi(term);
        List<Work> works = repo.fetch(ticket, CatalogUrls.papers(term, doi), CatalogUrls.Source.ARXIV, ArxivFeed::read);
        if (doi == null || !works.isEmpty()) return works;
        works = repo.fetch(ticket, CatalogUrls.semanticScholar(doi), CatalogUrls.Source.SEMANTIC_SCHOLAR,
                CatalogJson::semanticScholar);
        if (works.isEmpty()) throw new CatalogRepository.Notice(CatalogRepository.NO_OPEN_PDF);
        return works;
    }
}
