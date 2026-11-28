package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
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
        Reply(URI uri, int status, String body) throws IOException {
            super(uri.toURL());
            this.status = status;
            this.body = body;
        }
        @Override public int getResponseCode() throws IOException { return status; }
        @Override public String getHeaderField(String name) { return "Location".equalsIgnoreCase(name) ? location : null; }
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

    @Test public void unexpectedParserFailureEndsLoadingWithAnError() throws Exception {
        repo = new CatalogRepository(uri -> { throw new StackOverflowError("deep JSON"); });
        Result result = new Result();
        repo.search(Category.BOOKS, "malformed metadata", result);
        result.await();
        assertTrue(result.error, result.error.contains("unreadable"));
        assertEquals(1, result.deliveries);
        assertNotNull(repo.getSearchExecutor().submit(() -> "alive").get(2, TimeUnit.SECONDS));
    }

    @Test public void emptyArxivDoiQueriesAloneUseSemanticScholar() throws Exception {
        List<URI> requests = new ArrayList<>();
        repo = new CatalogRepository(uri -> {
            requests.add(uri);
            return new Reply(uri, 200, uri.getHost().equals("export.arxiv.org") ? EMPTY_ATOM : "{\"openAccessPdf\":null}");
        });
        Result doi = new Result();
        repo.search(Category.PAPERS, "\u00a0 doi:10.1234/a+b  ", doi);
        doi.await();
        assertEquals(CatalogRepository.NO_OPEN_PDF, doi.error);
        assertEquals(Arrays.asList(CatalogUrls.papers("doi:10.1234/a+b", "10.1234/a+b"), CatalogUrls.semanticScholar("10.1234/a+b")), requests);
        Result terms = new Result();
        repo.search(Category.PAPERS, "  quantum AI  ", terms);
        terms.await();
        assertEquals(Collections.emptyList(), terms.works);
        assertEquals(3, requests.size());
        assertEquals(CatalogUrls.papers("quantum AI", null), requests.get(2));
        assertSame(repo.getSearchExecutor().submit(Thread::currentThread).get(2, TimeUnit.SECONDS), terms.thread);
        assertEquals(1, doi.deliveries);
        assertEquals(1, terms.deliveries);
    }

    @Test public void serverErrorsAndUntrustedRedirectsNeverTriggerDoiFallback() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        repo = new CatalogRepository(uri -> {
            int index = requests.getAndIncrement();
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
        assertEquals(2, requests.get());
    }

    @Test public void boundedTransportRejectsOversizeEvenWithoutContentLength() throws Exception {
        repo = new CatalogRepository(uri -> new Reply(uri, 200, "") {
            @Override public InputStream getInputStream() {
                return new InputStream() {
                    @Override public int read() { return ' '; }
                    @Override public int read(byte[] b, int off, int len) {
                        Arrays.fill(b, off, off + len, (byte) ' ');
                        return len;
                    }
                };
            }
        });
        Result oversized = new Result();
        repo.search(Category.BOOKS, "foo", oversized);
        oversized.await();
        assertTrue(oversized.error, oversized.error.contains("too large"));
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
        repo = new CatalogRepository(uri -> { assertTrue(opened.compareAndSet(null, uri)); return new Reply(uri, 200, EMPTY_JSON); });
        repo.getSearchExecutor().submit(() -> { try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        Result stale = new Result(), fresh = new Result();
        repo.search(Category.BOOKS, "old", stale);
        repo.search(Category.BOOKS, "new", fresh);
        release.countDown();
        fresh.await();
        assertEquals(0, stale.deliveries);
        assertEquals(CatalogUrls.books("new"), opened.get());
        assertEquals(Collections.emptyList(), fresh.works);
    }
}
