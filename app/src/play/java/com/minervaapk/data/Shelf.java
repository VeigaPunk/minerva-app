package com.minervaapk.data;

import org.json.JSONException;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Play search order: Project Gutenberg for books; arXiv, then Semantic Scholar open-access PDFs for papers. */
final class Shelf {
    private static final int BOOK_LIMIT = 20;
    private static final int LOOKUPS = 6;
    private final CatalogRepository repo;
    // Book-feed lookups run a few at a time; idle threads exit so no executor outlives the activity.
    private final ThreadPoolExecutor lookups = new ThreadPoolExecutor(LOOKUPS, LOOKUPS, 10L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> {
                Thread thread = new Thread(task, "Minerva book lookup");
                thread.setDaemon(true);
                return thread;
            });

    Shelf(CatalogRepository repo) {
        this.repo = repo;
        lookups.allowCoreThreadTimeOut(true);
    }

    /**
     * Gutenberg search, then each book's own feed for the file it really has, kept in search order. A book
     * whose feed fails is dropped; when nothing is left and a lookup failed, that failure is the search's error.
     */
    List<Work> books(long ticket, String term) throws IOException, JSONException, XmlPullParserException {
        List<Work> entries = repo.fetch(ticket, GutenbergFeed.search(term), GutenbergFeed.SOURCE, GutenbergFeed::read);
        List<Future<List<Work>>> pending = new ArrayList<>(entries.size());
        try {
            for (Work entry : entries) {
                pending.add(lookups.submit(() -> repo.fetch(ticket, GutenbergFeed.book(entry.getId()), GutenbergFeed.SOURCE,
                        in -> GutenbergFeed.download(entry, in))));
            }
            List<Work> works = new ArrayList<>(Math.min(entries.size(), BOOK_LIMIT));
            Throwable failure = null;
            for (Future<List<Work>> lookup : pending) {
                if (works.size() == BOOK_LIMIT) break;
                try {
                    works.addAll(lookup.get());
                } catch (ExecutionException miss) {
                    Throwable cause = miss.getCause();
                    if (cause instanceof Exception) repo.rethrowIfCancelled(ticket, (Exception) cause);
                    if (failure == null) failure = cause;
                }
            }
            if (works.isEmpty() && failure != null) throw rethrow(failure);
            return works;
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } finally {
            for (Future<List<Work>> lookup : pending) lookup.cancel(true);
        }
    }

    private static IOException rethrow(Throwable failure) throws JSONException, XmlPullParserException {
        if (failure instanceof IOException) return (IOException) failure;
        if (failure instanceof JSONException) throw (JSONException) failure;
        if (failure instanceof XmlPullParserException) throw (XmlPullParserException) failure;
        if (failure instanceof RuntimeException) throw (RuntimeException) failure;
        throw (Error) failure;
    }

    /** arXiv answers topics, arXiv IDs and DOIs; a DOI arXiv lacks falls back to Semantic Scholar's open-access PDF. */
    List<Work> papers(long ticket, String term) throws IOException, JSONException, XmlPullParserException {
        String doi = CatalogUrls.doi(term);
        List<Work> works = repo.fetch(ticket, CatalogUrls.papers(term, doi), CatalogUrls.Source.ARXIV, ArxivFeed::read);
        if (doi == null || !works.isEmpty()) return works;
        works = repo.fetch(ticket, CatalogUrls.semanticScholar(doi), CatalogUrls.Source.SEMANTIC_SCHOLAR,
                CatalogJson::semanticScholar);
        // Semantic Scholar's open-access link can be a publisher landing page, not a PDF.
        if (works.isEmpty()) throw new CatalogRepository.Notice(CatalogRepository.NO_OPEN_PDF);
        PdfProbe.Result probe = repo.probePdf(ticket, works.get(0).getDownloadUrl());
        if (probe == PdfProbe.Result.UNAVAILABLE) throw new CatalogRepository.Notice(CatalogRepository.PDF_UNAVAILABLE);
        if (probe != PdfProbe.Result.PDF) throw new CatalogRepository.Notice(CatalogRepository.NO_OPEN_PDF);
        return works;
    }
}
