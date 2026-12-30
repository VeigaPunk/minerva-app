package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class PdfProbeTest {
    private static final String DOI_LINK = "https://doi.org/10.1371/journal.pone.0000308";
    private static final String LANDING = "https://journals.plos.org/plosone/article?id=10.1371/journal.pone.0000308";
    private static final String ARXIV = "https://arxiv.org/pdf/1706.03762v7";

    static byte[] fixture(String name) throws IOException {
        try (InputStream in = PdfProbeTest.class.getResourceAsStream("/pdf/" + name)) {
            assertNotNull("missing fixture " + name, in);
            return in.readAllBytes();
        }
    }

    private static final class Reply extends HttpURLConnection {
        final int status;
        final byte[] body;
        String location;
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

    private static Reply redirect(URI uri, String location) throws IOException {
        Reply reply = new Reply(uri, 302, new byte[0]);
        reply.location = location;
        return reply;
    }

    /** Fake web: maps each URL to its reply, records every request and the Range header it carried. */
    private static final class Web implements PdfProbe.Connections {
        final Map<String, Reply> replies = new TreeMap<>();
        final List<String> requests = new ArrayList<>();
        final List<String> ranges = new ArrayList<>();
        int released;
        @Override public HttpURLConnection open(URI uri) throws IOException {
            String url = uri.toASCIIString();
            requests.add(url);
            Reply reply = replies.get(url);
            return reply != null ? reply : new Reply(uri, 404, new byte[0]);
        }
        @Override public void release(HttpURLConnection connection) {
            ranges.add(connection.getRequestProperty("Range"));
            released++;
        }
    }

    @Test public void pdfHeaderDecidesNotTheLinkOrContentType() throws IOException {
        byte[] pdf = fixture("arxiv-1706.03762-head.pdf");
        byte[] landing = fixture("plos-landing-head.html");
        assertTrue(PdfProbe.startsPdf(pdf, pdf.length));
        assertFalse(PdfProbe.startsPdf(landing, landing.length));
        assertFalse(PdfProbe.startsPdf(new byte[0], 0));
        assertFalse("a truncated header is not a PDF", PdfProbe.startsPdf(pdf, 4));
        byte[] junkFirst = "\r\n\uFEFF%PDF-1.7\n".getBytes(StandardCharsets.UTF_8);
        assertTrue("readers accept bytes before the header", PdfProbe.startsPdf(junkFirst, junkFirst.length));
        byte[] html = "<html><a href='paper.pdf'>%PDF</a></html>".getBytes(StandardCharsets.US_ASCII);
        assertFalse(PdfProbe.startsPdf(html, html.length));
        byte[] buffer = Arrays.copyOf(pdf, PdfProbe.HEAD_BYTES);
        assertFalse("only the bytes actually read count", PdfProbe.startsPdf(new byte[PdfProbe.HEAD_BYTES], 0));
        assertTrue(PdfProbe.startsPdf(buffer, 5));
    }

    @Test public void landingPageBehindDoiRedirectIsNotAPdf() throws Exception {
        Web web = new Web();
        web.replies.put(DOI_LINK, redirect(URI.create(DOI_LINK), LANDING));
        web.replies.put(LANDING, new Reply(URI.create(LANDING), 200, fixture("plos-landing-head.html")));
        assertFalse(new PdfProbe(web).isPdf(DOI_LINK));
        assertEquals(Arrays.asList(DOI_LINK, LANDING), web.requests);
        assertEquals("every connection is released", 2, web.released);
        assertEquals(Collections.nCopies(2, "bytes=0-1023"), web.ranges);
    }

    @Test public void redirectedPdfIsAcceptedFromItsFirstKilobyte() throws Exception {
        Web web = new Web();
        String abs = "https://arxiv.org/pdf/1706.03762";
        web.replies.put(abs, redirect(URI.create(abs), "/pdf/1706.03762v7"));
        web.replies.put(ARXIV, new Reply(URI.create(ARXIV), 206, fixture("arxiv-1706.03762-head.pdf")));
        assertTrue(new PdfProbe(web).isPdf(abs));
        assertEquals(Arrays.asList(abs, ARXIV), web.requests);
    }

    @Test public void failuresInsecureHopsAndEndlessRedirectsAreNotPdfs() throws Exception {
        Web web = new Web();
        assertFalse("missing file", new PdfProbe(web).isPdf(ARXIV));
        String insecure = "https://example.org/paper";
        web.replies.put(insecure, redirect(URI.create(insecure), "http://example.org/paper.pdf"));
        assertFalse(new PdfProbe(web).isPdf(insecure));
        assertFalse("never asks a cleartext host", web.requests.contains("http://example.org/paper.pdf"));
        String loop = "https://example.org/loop";
        web.replies.put(loop, redirect(URI.create(loop), loop));
        assertFalse(new PdfProbe(web).isPdf(loop));
        assertFalse(new PdfProbe(web).isPdf("http://arxiv.org/pdf/1706.03762v7"));
        assertFalse(new PdfProbe(web).isPdf("not a url"));
        PdfProbe broken = new PdfProbe(uri -> { throw new IOException("offline"); });
        assertFalse(broken.isPdf(ARXIV));
    }

    @Test public void probeTellsUnreachableServersApartFromMissingOrNonPdfLinks() throws Exception {
        Web web = new Web();
        String pdfUrl = "https://arxiv.org/pdf/1706.03762";
        String htmlUrl = "https://example.org/landing";
        String missing = "https://example.org/missing";
        web.replies.put(pdfUrl, new Reply(URI.create(pdfUrl), 206, fixture("arxiv-1706.03762-head.pdf")));
        web.replies.put(htmlUrl, new Reply(URI.create(htmlUrl), 200, fixture("plos-landing-head.html")));
        PdfProbe probe = new PdfProbe(web);
        assertEquals(PdfProbe.Result.PDF, probe.probe(pdfUrl));
        assertEquals(PdfProbe.Result.NOT_PDF, probe.probe(htmlUrl));
        assertEquals(PdfProbe.Result.NOT_PDF, probe.probe(missing));

        for (int status : new int[]{403, 429, 500, 503}) {
            web.replies.put(pdfUrl, new Reply(URI.create(pdfUrl), status, new byte[0]));
            assertEquals("HTTP " + status, PdfProbe.Result.UNAVAILABLE, probe.probe(pdfUrl));
            assertFalse(probe.isPdf(pdfUrl));
        }
        PdfProbe timingOut = new PdfProbe(uri -> { throw new java.net.SocketTimeoutException("timed out"); });
        assertEquals(PdfProbe.Result.UNAVAILABLE, timingOut.probe(ARXIV));
        assertFalse(timingOut.isPdf(ARXIV));
        assertEquals(PdfProbe.Result.UNAVAILABLE,
                new PdfProbe(uri -> { throw new IOException("offline"); }).probe(ARXIV));
    }

    @Test public void probeDeadlineStopsWorkAndCapsSocketTimeouts() throws Exception {
        Web web = new Web();
        PdfProbe probe = new PdfProbe(web);
        long expired = System.currentTimeMillis() - 1_000L;
        assertThrows(InterruptedIOException.class, () -> probe.probe(ARXIV, expired));
        assertTrue(web.requests.isEmpty());

        Reply missing = new Reply(URI.create(ARXIV), 404, new byte[0]);
        web.replies.put(ARXIV, missing);
        long deadline = System.currentTimeMillis() + 4_000L;
        assertEquals(PdfProbe.Result.NOT_PDF, probe.probe(ARXIV, deadline));
        assertTrue("connect timeout capped by deadline", missing.getConnectTimeout() <= 4_000);
        assertTrue("connect timeout positive", missing.getConnectTimeout() > 0);
    }
}
