package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class CatalogRepositoryTest {
    private static final String EMPTY_ATOM = "<feed xmlns='http://www.w3.org/2005/Atom'/>";
    private static final String EMPTY_JSON = "{\"results\":[]}";
    private static final String EMPTY_CROSSREF = "{\"message\":{\"items\":[]}}";
    private CatalogRepository repo;

    @After public void stop() throws InterruptedException {
        if (repo != null) {
            repo.cancelPendingSearch();
            repo.getSearchExecutor().shutdownNow();
            assertTrue(repo.getSearchExecutor().awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    private static class Reply extends HttpURLConnection {
        final String body;
        final int status;
        String location;
        String contentType = "text/html";
        Reply(URI uri, int status, String body) throws IOException {
            super(uri.toURL());
            this.status = status;
            this.body = body;
        }
        @Override public int getResponseCode() throws IOException { return status; }
        @Override public String getHeaderField(String name) { return "Location".equalsIgnoreCase(name) ? location : null; }
        @Override public String getContentType() { return contentType; }
        @Override public InputStream getInputStream() throws IOException { return CatalogMetadataTest.input(body); }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() {}
        @Override public void disconnect() {}
    }

    private static final class Result implements SearchCallback {
        List<Work> works;
        String error;
        Thread thread;
        int deliveries;
        final CountDownLatch finished = new CountDownLatch(1);
        @Override public void onSuccess(List<Work> items) { works = items; done(); }
        @Override public void onError(String message) { error = message; done(); }
        private void done() { deliveries++; thread = Thread.currentThread(); finished.countDown(); }
        void await() throws InterruptedException { assertTrue("callback was not delivered", finished.await(2, TimeUnit.SECONDS)); }
    }

    private static Reply pdf(URI uri) throws IOException {
        Reply reply = new Reply(uri, 200, "");
        reply.contentType = "application/pdf";
        return reply;
    }

    @Test public void unexpectedParserFailureEndsLoadingWithAnError() throws Exception {
        repo = new CatalogRepository(uri -> { throw new StackOverflowError("deep JSON"); });
        Result result = new Result();
        repo.search(Category.BOOKS, "malformed metadata", result);
        result.await();
        assertTrue(result.error, result.error.contains("unreadable"));
        assertEquals(1, result.deliveries);
        assertNotNull(repo.getSearchExecutor().submit(() -> "alive").get(2, TimeUnit.SECONDS));
    }

    @Test public void paperMissesFallBackFromSciHubToArxivThenSemanticScholar() throws Exception {
        List<URI> requests = new ArrayList<>();
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            switch (uri.getHost()) {
                case "sci.bban.top": return new Reply(uri, 404, "Not found");
                case "api.crossref.org": return new Reply(uri, 200, EMPTY_CROSSREF);
                case "export.arxiv.org": return new Reply(uri, 200, EMPTY_ATOM);
                default: return new Reply(uri, 200, "{\"openAccessPdf\":null}");
            }
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "\u00a0 doi:10.1234/a+b  ", doi);
        doi.await();
        assertEquals(CatalogRepository.NO_OPEN_PDF, doi.error);
        assertEquals(Arrays.asList(Mirrors.sciHubPdf("10.1234/a+b"), CatalogUrls.papers("doi:10.1234/a+b", "10.1234/a+b"),
                CatalogUrls.semanticScholar("10.1234/a+b")), requests);
        Result terms = new Result();
        repo.search(Category.PAPERS, "  quantum AI  ", terms);
        terms.await();
        assertEquals(Collections.emptyList(), terms.works);
        assertEquals(Arrays.asList(Crossref.searchUrl("quantum AI"), CatalogUrls.papers("quantum AI", null)),
                requests.subList(3, requests.size()));
        assertSame(repo.getSearchExecutor().submit(Thread::currentThread).get(2, TimeUnit.SECONDS), terms.thread);
        assertEquals(1, doi.deliveries);
        assertEquals(1, terms.deliveries);
    }

    @Test public void arxivIdsGoStraightToArxivWithoutFallback() throws Exception {
        List<URI> requests = new ArrayList<>();
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            if (uri.getHost().equals("export.arxiv.org")) return new Reply(uri, 200, EMPTY_ATOM);
            throw new AssertionError("arXiv ID should not query " + uri);
        });
        String[] ids = {"1706.03762", "arXiv:1706.03762", "https://arxiv.org/abs/1706.03762", "9999.99999"};
        for (String id : ids) {
            Result result = new Result();
            repo.search(Category.PAPERS, id, result);
            result.await();
            assertNull(result.error);
            assertEquals(Collections.emptyList(), result.works);
            assertEquals(Collections.singletonList(CatalogUrls.papers(id, null)),
                    requests.subList(requests.size() - 1, requests.size()));
        }
        assertEquals(4, requests.size());
    }

    @Test public void blockedSciHubTopicProbesStopAfterTwoTimeoutsAndSearchArxiv() throws Exception {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i > 0) items.append(',');
            items.append("{\"DOI\":\"10.1/p").append(i).append("\",\"title\":[\"Paper ").append(i).append("\"]}");
        }
        String searchJson = "{\"message\":{\"items\":[" + items + "]}}";
        List<URI> requests = new ArrayList<>();
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            if (uri.getHost().equals("api.crossref.org")) return new Reply(uri, 200, searchJson);
            if (uri.getHost().equals("sci.bban.top")) throw new SocketTimeoutException("blackholed");
            return new Reply(uri, 200, EMPTY_ATOM);
        });
        Result result = new Result();
        repo.search(Category.PAPERS, "graphene", result);
        result.await();
        assertNull(result.error);
        assertEquals(Collections.emptyList(), result.works);
        assertEquals(Arrays.asList(Crossref.searchUrl("graphene"), Mirrors.sciHubPdf("10.1/p0"),
                Mirrors.sciHubPdf("10.1/p1"), CatalogUrls.papers("graphene", null)), requests);
    }

    @Test public void unreachableOpenAccessPdfServerIsNotReportedAsNoOpenPdf() throws Exception {
        repo = new CatalogRepository(uri -> {
            switch (uri.getHost()) {
                case "sci.bban.top": return new Reply(uri, 404, "");
                case "export.arxiv.org": return new Reply(uri, 200, EMPTY_ATOM);
                case "api.semanticscholar.org":
                    return new Reply(uri, 200, "{\"paperId\":\"abc\",\"title\":\"Paper\","
                            + "\"openAccessPdf\":{\"url\":\"https://publisher.example/paper.pdf\",\"status\":\"GOLD\"}}");
                default: return new Reply(uri, 503, "");
            }
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "10.1234/busy", doi);
        doi.await();
        assertEquals(CatalogRepository.PDF_UNAVAILABLE, doi.error);
    }

    @Test public void unreachableCrossrefStillSearchesArxiv() throws Exception {
        List<URI> requests = new ArrayList<>();
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            if (uri.getHost().equals("api.crossref.org")) throw new IOException("offline");
            return new Reply(uri, 200, EMPTY_ATOM);
        });
        Result terms = new Result();
        repo.search(Category.PAPERS, "graphene", terms);
        terms.await();
        assertEquals(Collections.emptyList(), terms.works);
        assertEquals(Arrays.asList(Crossref.searchUrl("graphene"), CatalogUrls.papers("graphene", null)), requests);
    }

    @Test public void sciHubPdfWithCrossrefMetadataShortCircuitsArxiv() throws Exception {
        List<URI> requests = new ArrayList<>();
        String doiMetadata = "{\"message\":{\"title\":[\"A <i>study</i>\"],\"author\":[{\"given\":\"Ada\",\"family\":\"Lovelace\"}],"
                + "\"issued\":{\"date-parts\":[[2020,1]]}}}";
        String search = "{\"message\":{\"items\":[{\"DOI\":\"10.1/missing\",\"title\":[\"Missing\"]},"
                + "{\"DOI\":\"10.1/found\",\"title\":[\"Found\"]}]}}";
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            if (uri.getHost().equals("sci.bban.top")) return uri.getPath().contains("missing") ? new Reply(uri, 404, "") : pdf(uri);
            if (uri.getHost().equals("api.crossref.org")) return new Reply(uri, 200, uri.getRawQuery() == null ? doiMetadata : search);
            throw new AssertionError("unexpected request " + uri);
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "https://doi.org/10.1234/xyz.", doi);
        doi.await();
        assertNull(doi.error);
        assertEquals(Arrays.asList(Mirrors.sciHubPdf("10.1234/xyz"), Crossref.doiUrl("10.1234/xyz")), requests);
        Work paper = doi.works.get(0);
        assertEquals("A study", paper.getTitle());
        assertEquals("Ada Lovelace", paper.getCreator());
        assertEquals("Sci-Hub · 2020", paper.getDetail());
        assertEquals(Mirrors.sciHubPdf("10.1234/xyz").toString(), paper.getDownloadUrl());

        requests.clear();
        Result terms = new Result();
        repo.search(Category.PAPERS, "found it", terms);
        terms.await();
        assertNull(terms.error);
        assertEquals(Arrays.asList(Crossref.searchUrl("found it"), Mirrors.sciHubPdf("10.1/missing"),
                Mirrors.sciHubPdf("10.1/found")), requests);
        assertEquals(1, terms.works.size());
        assertEquals("10.1/found", terms.works.get(0).getId());
    }

    @Test public void sciHubPdfSurvivesMissingCrossrefMetadata() throws Exception {
        repo = new CatalogRepository(uri -> uri.getHost().equals("sci.bban.top") ? pdf(uri) : new Reply(uri, 404, ""));
        Result doi = new Result();
        repo.search(Category.PAPERS, "10.1234/abc", doi);
        doi.await();
        Work paper = doi.works.get(0);
        assertEquals("10.1234/abc", paper.getTitle());
        assertEquals("Sci-Hub", paper.getDetail());
        assertEquals("pdf", paper.getExtension());
    }

    @Test public void libgenRowShortCircuitsGutenberg() throws Exception {
        String md5 = "0123456789abcdef0123456789abcdef";
        String page = MirrorsTest.libgenPage(MirrorsTest.libgenRow(
                "<a href=\"edition.php?id=1\">Dune</a>", "Frank Herbert", "1965", "epub", MirrorsTest.libgenMirrors(md5)));
        List<URI> requests = new ArrayList<>();
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            switch (uri.getHost()) {
                case "libgen.li": return new Reply(uri, 503, "");
                case "libgen.bz": return new Reply(uri, 200, page);
                default: throw new AssertionError("unexpected request " + uri);
            }
        });
        Result books = new Result();
        repo.search(Category.BOOKS, "dune", books);
        books.await();
        assertNull(books.error);
        assertEquals(Arrays.asList(Mirrors.libgenSearch("https://libgen.li", "dune"),
                Mirrors.libgenSearch("https://libgen.bz", "dune")), requests);
        assertEquals(1, books.works.size());
        assertEquals("Dune", books.works.get(0).getTitle());
        assertEquals("https://libgen.bz/get.php?md5=" + md5, books.works.get(0).getDownloadUrl());
    }

    @Test public void serverErrorsAndUntrustedRedirectsNeverTriggerDoiFallback() throws Exception {
        AtomicInteger arxiv = new AtomicInteger();
        AtomicInteger requests = new AtomicInteger();
        repo = new CatalogRepository(uri -> {
            requests.incrementAndGet();
            if (uri.getHost().equals("sci.bban.top")) return new Reply(uri, 404, "");
            int index = arxiv.getAndIncrement();
            Reply reply = new Reply(uri, index == 0 ? 503 : 302, "");
            reply.location = "https://api.semanticscholar.org/not-an-approved-arxiv-redirect";
            return reply;
        });
        Result unavailable = new Result(), unsafe = new Result();
        repo.search(Category.PAPERS, "10.1234/test", unavailable);
        unavailable.await();
        assertTrue(unavailable.error, unavailable.error.contains("503"));
        repo.search(Category.PAPERS, "10.1234/test", unsafe);
        unsafe.await();
        assertTrue(unsafe.error, unsafe.error.contains("redirect"));
        assertEquals(2, arxiv.get());
        assertEquals(4, requests.get());
    }

    @Test public void boundedTransportRejectsOversizeEvenWithoutContentLength() throws Exception {
        List<URI> requests = new ArrayList<>();
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            return new Reply(uri, 200, "") {
                @Override public InputStream getInputStream() {
                    return new InputStream() {
                        @Override public int read() { return ' '; }
                        @Override public int read(byte[] b, int off, int len) {
                            Arrays.fill(b, off, off + len, (byte) ' ');
                            return len;
                        }
                    };
                }
            };
        });
        Result oversized = new Result();
        repo.search(Category.BOOKS, "foo", oversized);
        oversized.await();
        assertTrue(oversized.error, oversized.error.contains("too large"));
        assertEquals(Arrays.asList(Mirrors.libgenSearch("https://libgen.li", "foo"), Mirrors.libgenSearch("https://libgen.bz", "foo"),
                Mirrors.libgenSearch("https://libgen.vg", "foo"), Gutendex.search("foo")), requests);
    }

    @Test public void noSilentTruncationOrEmptySearch() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        repo = new CatalogRepository(uri -> { requests.incrementAndGet(); return new Reply(uri, 200, EMPTY_JSON); });
        for (String query : new String[]{"   ", "a".repeat(513)}) {
            Result result = new Result();
            repo.search(Category.BOOKS, query, result);
            result.await();
            assertNotNull(result.error);
        }
        assertEquals(0, requests.get());
    }

    @Test public void cancellationInterruptsActiveSearchAndNeverDeliversItsCallback() throws Exception {
        CountDownLatch reading = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        CountDownLatch releaseSocket = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        repo = new CatalogRepository(uri -> {
            if (requests.getAndIncrement() > 0) return new Reply(uri, 200, EMPTY_JSON);
            return new Reply(uri, 200, EMPTY_JSON) {
                @Override public int getResponseCode() throws IOException {
                    reading.countDown();
                    try { releaseSocket.await(2, TimeUnit.SECONDS); }
                    catch (InterruptedException expected) { interrupted.countDown(); throw new InterruptedIOException(); }
                    return 200;
                }
            };
        });
        Result stale = new Result(), fresh = new Result();
        try {
            repo.search(Category.BOOKS, "old", stale);
            assertTrue(reading.await(2, TimeUnit.SECONDS));
            repo.cancelPendingSearch();
            repo.search(Category.BOOKS, "new", fresh);
            fresh.await();
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            assertEquals(0, stale.deliveries);
            assertEquals(Collections.emptyList(), fresh.works);
        } finally { releaseSocket.countDown(); }
    }

    @Test public void supersedingAQueuedSearchRemovesItBeforeTheNextRequest() throws Exception {
        AtomicReference<URI> opened = new AtomicReference<>();
        CountDownLatch release = new CountDownLatch(1);
        repo = new CatalogRepository(uri -> { opened.compareAndSet(null, uri); return new Reply(uri, 200, EMPTY_JSON); });
        repo.getSearchExecutor().submit(() -> { try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        Result stale = new Result(), fresh = new Result();
        repo.search(Category.BOOKS, "old", stale);
        repo.search(Category.BOOKS, "new", fresh);
        release.countDown();
        fresh.await();
        assertEquals(0, stale.deliveries);
        assertEquals(Mirrors.libgenSearch("https://libgen.li", "new"), opened.get());
        assertEquals(Collections.emptyList(), fresh.works);
    }
}
