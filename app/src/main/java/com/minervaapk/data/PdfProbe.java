package com.minervaapk.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;

/**
 * Checks that a PDF link serves a PDF before anything is saved under a .pdf name. Open-access links
 * are sometimes publisher landing pages; a ranged GET reads at most {@link #HEAD_BYTES} bytes.
 */
public final class PdfProbe {
    /** PDF for a PDF body, NOT_PDF for a non-PDF body or missing file, UNAVAILABLE when the check failed. */
    public enum Result { PDF, NOT_PDF, UNAVAILABLE }

    /** PDF readers accept the header anywhere in the first kilobyte. */
    static final int HEAD_BYTES = 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final byte[] MAGIC = {'%', 'P', 'D', 'F', '-'};

    public interface Connections {
        HttpURLConnection open(URI uri) throws IOException;
        default void release(HttpURLConnection connection) { connection.disconnect(); }
    }

    private final Connections connections;

    public PdfProbe() {
        this(uri -> (HttpURLConnection) uri.toURL().openConnection());
    }

    public PdfProbe(Connections connections) { this.connections = connections; }

    /** True only for a PDF body; a provider failure is false just like a non-PDF link. */
    public boolean isPdf(String url) throws InterruptedIOException {
        return probe(url) == Result.PDF;
    }

    /**
     * Blocks on the network; call it off the main thread. Follows HTTPS redirects as Download Manager
     * would. A non-PDF body or 404 is NOT_PDF; refusals, server errors, timeouts and I/O failures are
     * UNAVAILABLE. Only cancellation is thrown.
     */
    public Result probe(String url) throws InterruptedIOException {
        return probe(url, 0L);
    }

    /** Same as {@link #probe(String)}, but gives up once {@code deadlineMs} (System.currentTimeMillis) passes; 0 means no deadline. */
    public Result probe(String url, long deadlineMs) throws InterruptedIOException {
        try {
            URI uri = new URI(url);
            for (int redirects = 0; ; redirects++) {
                long remaining = deadlineMs - System.currentTimeMillis();
                if (deadlineMs > 0L && remaining <= 0L) throw new InterruptedIOException("PDF check timed out");
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return Result.NOT_PDF;
                HttpURLConnection connection = connections.open(uri);
                try {
                    long budget = Math.max(1L, remaining);
                    connection.setConnectTimeout((int) (deadlineMs > 0L ? Math.min(10_000L, budget) : 10_000L));
                    connection.setReadTimeout((int) (deadlineMs > 0L ? Math.min(15_000L, budget) : 15_000L));
                    connection.setInstanceFollowRedirects(false);
                    connection.setRequestProperty("Range", "bytes=0-" + (HEAD_BYTES - 1));
                    int status = connection.getResponseCode();
                    if (CatalogRepository.isRedirect(status)) {
                        String location = connection.getHeaderField("Location");
                        if (redirects == MAX_REDIRECTS || location == null || location.isEmpty()) return Result.NOT_PDF;
                        uri = uri.resolve(location);
                        continue;
                    }
                    if (status == 404) return Result.NOT_PDF;
                    if (status != 200 && status != 206) return Result.UNAVAILABLE;
                    byte[] head = new byte[HEAD_BYTES];
                    int length;
                    try (InputStream in = connection.getInputStream()) { length = readHead(in, head, deadlineMs); }
                    return startsPdf(head, length) ? Result.PDF : Result.NOT_PDF;
                } finally {
                    connections.release(connection);
                }
            }
        } catch (InterruptedIOException interrupted) {
            if (interrupted instanceof SocketTimeoutException) return Result.UNAVAILABLE;
            throw interrupted;
        } catch (IOException | URISyntaxException | RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            return Result.UNAVAILABLE;
        }
    }

    /** True when the first bytes carry the PDF header; HTML, JSON or an empty body never do. */
    static boolean startsPdf(byte[] head, int length) {
        int limit = Math.min(length, head.length) - MAGIC.length;
        for (int start = 0; start <= limit; start++) {
            int i = 0;
            while (i < MAGIC.length && head[start + i] == MAGIC[i]) i++;
            if (i == MAGIC.length) return true;
        }
        return false;
    }

    private static int readHead(InputStream in, byte[] head, long deadlineMs) throws IOException {
        int length = 0;
        for (int n; length < head.length && (n = in.read(head, length, head.length - length)) != -1;) {
            length += n;
            if (deadlineMs > 0L && System.currentTimeMillis() >= deadlineMs) {
                throw new SocketTimeoutException("PDF check timed out");
            }
        }
        return length;
    }
}
