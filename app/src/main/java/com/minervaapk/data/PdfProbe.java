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

    PdfProbe(Connections connections) { this.connections = connections; }

    /**
     * Blocks on the network; call it off the main thread. Follows HTTPS redirects as Download Manager
     * would. Anything but a PDF body is false, as is a provider failure; only cancellation is thrown.
     */
    public boolean isPdf(String url) throws InterruptedIOException {
        try {
            URI uri = new URI(url);
            for (int redirects = 0; ; redirects++) {
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return false;
                HttpURLConnection connection = connections.open(uri);
                try {
                    connection.setConnectTimeout(10_000);
                    connection.setReadTimeout(15_000);
                    connection.setInstanceFollowRedirects(false);
                    connection.setRequestProperty("Range", "bytes=0-" + (HEAD_BYTES - 1));
                    int status = connection.getResponseCode();
                    if (CatalogRepository.isRedirect(status)) {
                        String location = connection.getHeaderField("Location");
                        if (redirects == MAX_REDIRECTS || location == null || location.isEmpty()) return false;
                        uri = uri.resolve(location);
                        continue;
                    }
                    if (status != 200 && status != 206) return false;
                    byte[] head = new byte[HEAD_BYTES];
                    int length;
                    try (InputStream in = connection.getInputStream()) { length = readHead(in, head); }
                    return startsPdf(head, length);
                } finally {
                    connections.release(connection);
                }
            }
        } catch (InterruptedIOException interrupted) {
            if (interrupted instanceof SocketTimeoutException) return false;
            throw interrupted;
        } catch (IOException | URISyntaxException | RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            return false;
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

    private static int readHead(InputStream in, byte[] head) throws IOException {
        int length = 0;
        for (int n; length < head.length && (n = in.read(head, length, head.length - length)) != -1;) length += n;
        return length;
    }
}
