package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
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
        final byte[] body;
        String location;
        Reply(URI uri, int status, String body) throws IOException {
            this(uri, status, body.getBytes(StandardCharsets.UTF_8));
        }
        Reply(URI uri, int status, byte[] body) throws IOException {
            super(uri.toURL());
            this.status = status;
            this.body = body;
        }
        @Override public int getResponseCode() { return status; }
        @Override public String getHeaderField(String name) { return "Location".equalsIgnoreCase(name) ? location : null; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(body); }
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
        String book = GutenbergFeedTest.fixture("book-2701.opds").replace("2701", "1342");
        List<URI> requests = Collections.synchronizedList(new ArrayList<>());
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            return new Reply(uri, 200, uri.getPath().equals("/ebooks/1342.opds") ? book : feed);
        });
        Result books = new Result();
        repo.search(Category.BOOKS, "S\u00e3o & austen", books);
        books.await();
        assertNull(books.error);
        assertEquals(Arrays.asList(URI.create("https://www.gutenberg.org/ebooks/search.opds/?query=S%C3%A3o+%26+austen"),
                URI.create("https://www.gutenberg.org/ebooks/1342.opds")), requests);
        assertEquals(1, books.works.size());
        Work found = books.works.get(0);
        assertEquals("1342", found.getId());
        assertEquals("Pride and Prejudice", found.getTitle());
        assertEquals("Jane Austen", found.getCreator());
        assertEquals("Project Gutenberg", found.getDetail());
        assertEquals("https://www.gutenberg.org/ebooks/1342.epub3.images", found.getDownloadUrl());
        assertEquals("epub", found.getExtension());
    }

    /** Moby Dick's real search page lists two audiobooks; only books with a file Minerva can save are shown. */
    @Test public void booksWithoutEpubOrPdfAreLeftOutInSearchOrder() throws Exception {
        String search = GutenbergFeedTest.fixture("search-moby-dick.opds");
        String text = GutenbergFeedTest.fixture("book-2701.opds");
        String audio = GutenbergFeedTest.fixture("book-28794.opds");
        String pdfOnly = GutenbergFeedTest.fixture("book-17204.opds");
        List<URI> requests = Collections.synchronizedList(new ArrayList<>());
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            switch (uri.getPath()) {
                case "/ebooks/search.opds/": return new Reply(uri, 200, search);
                case "/ebooks/2701.opds": return new Reply(uri, 200, text);
                case "/ebooks/2489.opds": return new Reply(uri, 200, text.replace("2701", "2489"));
                case "/ebooks/60547.opds": return new Reply(uri, 200, pdfOnly.replace("17204", "60547"));
                case "/ebooks/28794.opds": return new Reply(uri, 200, audio);
                case "/ebooks/9147.opds": return new Reply(uri, 200, audio.replace("28794", "9147"));
                default: return new Reply(uri, 503, "");
            }
        });
        Result books = new Result();
        repo.search(Category.BOOKS, "moby dick", books);
        books.await();
        assertNull(books.error);
        List<String> urls = new ArrayList<>();
        for (Work work : books.works) urls.add(work.getId() + " " + work.getExtension() + " " + work.getDownloadUrl());
        assertEquals(Arrays.asList(
                "2701 epub https://www.gutenberg.org/ebooks/2701.epub3.images",
                "2489 epub https://www.gutenberg.org/ebooks/2489.epub3.images",
                "60547 pdf https://www.gutenberg.org/files/60547/60547-pdf.pdf"), urls);
        assertEquals("one search plus one feed per book", 7, requests.size());
        assertEquals(7, new HashSet<>(requests).size());
    }

    @Test public void failedBookLookupsWithNothingLeftReportTheFailure() throws Exception {
        String search = GutenbergFeedTest.fixture("search-moby-dick.opds");
        repo = new CatalogRepository(uri -> new Reply(uri, uri.getPath().equals("/ebooks/search.opds/") ? 200 : 429, search));
        Result books = new Result();
        repo.search(Category.BOOKS, "moby dick", books);
        books.await();
        assertEquals("The catalog is receiving too many requests. Try again later.", books.error);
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

    private static Reply redirect(URI uri, String location) throws IOException {
        Reply reply = new Reply(uri, 302, "");
        reply.location = location;
        return reply;
    }

    private static Reply semanticScholar(URI uri, String pdfUrl) throws IOException {
        return new Reply(uri, 200, "{\"paperId\":\"e93d035dc12252576b9e23a1e72b5f7cf465a5ed\",\"title\":\"Sharing Detailed Research Data\","
                + "\"year\":2007,\"openAccessPdf\":{\"url\":\"" + pdfUrl + "\",\"status\":\"GOLD\"}}");
    }

    /** Semantic Scholar gives doi.org for this PLOS paper; following it ends on the HTML article page. */
    @Test public void openAccessLinkToALandingPageIsNoOpenPdf() throws Exception {
        String doiLink = "https://doi.org/10.1371/journal.pone.0000308";
        String article = "https://journals.plos.org/plosone/article?id=10.1371/journal.pone.0000308";
        byte[] landing = PdfProbeTest.fixture("plos-landing-head.html");
        List<URI> requests = Collections.synchronizedList(new ArrayList<>());
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            switch (uri.getHost()) {
                case "export.arxiv.org": return new Reply(uri, 200, EMPTY_ATOM);
                case "api.semanticscholar.org": return semanticScholar(uri, doiLink);
                case "doi.org": return redirect(uri, article);
                default: return new Reply(uri, 200, landing);
            }
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "10.1371/journal.pone.0000308", doi);
        doi.await();
        assertEquals(CatalogRepository.NO_OPEN_PDF, doi.error);
        assertEquals(URI.create(article), requests.get(requests.size() - 1));
    }

    @Test public void unreachableOpenAccessPdfServerIsNotReportedAsNoOpenPdf() throws Exception {
        repo = new CatalogRepository(uri -> {
            switch (uri.getHost()) {
                case "export.arxiv.org": return new Reply(uri, 200, EMPTY_ATOM);
                case "api.semanticscholar.org": return semanticScholar(uri, "https://publisher.example/paper.pdf");
                default: return new Reply(uri, 503, "");
            }
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "10.1371/journal.pone.0000308", doi);
        doi.await();
        assertEquals(CatalogRepository.PDF_UNAVAILABLE, doi.error);
    }

    @Test public void openAccessLinkServingAPdfIsKept() throws Exception {
        String pdfUrl = "https://europepmc.org/articles/PMC1817752?pdf=render";
        byte[] pdf = PdfProbeTest.fixture("arxiv-1706.03762-head.pdf");
        repo = new CatalogRepository(uri -> {
            switch (uri.getHost()) {
                case "export.arxiv.org": return new Reply(uri, 200, EMPTY_ATOM);
                case "api.semanticscholar.org": return semanticScholar(uri, pdfUrl);
                default: return new Reply(uri, 206, pdf);
            }
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "10.1371/journal.pone.0000308", doi);
        doi.await();
        assertNull(doi.error);
        assertEquals(1, doi.works.size());
        assertEquals(pdfUrl, doi.works.get(0).getDownloadUrl());
        assertEquals("pdf", doi.works.get(0).getExtension());
    }
}
