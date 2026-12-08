package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class PlayShelfTest {
    private static final String EMPTY_ATOM = "<feed xmlns='http://www.w3.org/2005/Atom'/>";
    private CatalogRepository repo;

    @After public void stop() throws InterruptedException {
        if (repo != null) {
            repo.cancelPendingSearch();
            repo.getSearchExecutor().shutdownNow();
            assertTrue(repo.getSearchExecutor().awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    private static final class Reply extends HttpURLConnection {
        final int status;
        final String body;
        Reply(URI uri, int status, String body) throws IOException {
            super(uri.toURL());
            this.status = status;
            this.body = body;
        }
        @Override public int getResponseCode() { return status; }
        @Override public InputStream getInputStream() { return CatalogMetadataTest.input(body); }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() {}
        @Override public void disconnect() {}
    }

    private static final class Result implements SearchCallback {
        List<Work> works;
        String error;
        final CountDownLatch finished = new CountDownLatch(1);
        @Override public void onSuccess(List<Work> items) { works = items; finished.countDown(); }
        @Override public void onError(String message) { error = message; finished.countDown(); }
        void await() throws InterruptedException { assertTrue("callback was not delivered", finished.await(2, TimeUnit.SECONDS)); }
    }

    private List<URI> search(Category category, String query, Result result, String body) throws Exception {
        List<URI> requests = Collections.synchronizedList(new ArrayList<>());
        repo = new CatalogRepository(uri -> { requests.add(uri); return new Reply(uri, 200, body); });
        repo.search(category, query, result);
        result.await();
        return requests;
    }

    @Test public void booksComeOnlyFromProjectGutenbergsOwnCatalog() throws Exception {
        String feed = "<feed xmlns='http://www.w3.org/2005/Atom'><title>Books: austen</title>"
                + "<author><name>Project Gutenberg</name></author>"
                + "<entry><id>https://www.gutenberg.org/ebooks/authors/search.opds/?query=austen</id><title>Authors</title>"
                + "<content type='text'>One author name matches your search.</content></entry>"
                + "<entry><id>https://www.gutenberg.org/ebooks/1342.opds</id><title>Pride and\n Prejudice</title>"
                + "<content type='text'>Jane Austen</content></entry>"
                + "<entry><id>https://www.gutenberg.org/ebooks/1342.opds.evil</id><title>Spoof</title></entry>"
                + "<entry><id>https://www.gutenberg.org/ebooks/161.opds</id><title></title></entry></feed>";
        Result books = new Result();
        List<URI> requests = search(Category.BOOKS, "S\u00e3o & austen", books, feed);
        assertNull(books.error);
        assertEquals(Collections.singletonList(URI.create("https://www.gutenberg.org/ebooks/search.opds/?query=S%C3%A3o+%26+austen")),
                requests);
        assertEquals(1, books.works.size());
        Work book = books.works.get(0);
        assertEquals("1342", book.getId());
        assertEquals("Pride and Prejudice", book.getTitle());
        assertEquals("Jane Austen", book.getCreator());
        assertEquals("Project Gutenberg", book.getDetail());
        assertEquals("https://www.gutenberg.org/ebooks/1342.epub3.images", book.getDownloadUrl());
        assertEquals("epub", book.getExtension());
    }

    @Test public void topicSearchAsksOnlyArxiv() throws Exception {
        Result terms = new Result();
        List<URI> requests = search(Category.PAPERS, "quantum AI", terms, EMPTY_ATOM);
        assertEquals(Collections.emptyList(), terms.works);
        assertEquals(Collections.singletonList(CatalogUrls.papers("quantum AI", null)), requests);
    }

    @Test public void doiMissingFromArxivFallsBackToOpenAccessPdfOnly() throws Exception {
        List<URI> requests = Collections.synchronizedList(new ArrayList<>());
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            return new Reply(uri, 200, uri.getHost().equals("export.arxiv.org") ? EMPTY_ATOM
                    : "{\"openAccessPdf\":{\"url\":\"https://publisher.example/paper.pdf\",\"status\":\"CLOSED\"}}");
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "doi:10.1234/a+b", doi);
        doi.await();
        assertEquals(CatalogRepository.NO_OPEN_PDF, doi.error);
        assertEquals(Arrays.asList(CatalogUrls.papers("doi:10.1234/a+b", "10.1234/a+b"), CatalogUrls.semanticScholar("10.1234/a+b")),
                requests);
    }
}
