package com.minervaapk.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a LibGen get.php URL into the keyed, redirected CDN URL. A plain get.php request carrying
 * Android DownloadManager's User-Agent receives the ads HTML page instead of the file.
 */
public final class LibgenResolver {
    private static final int PAGE_LIMIT = 128 * 1024;
    private static final int ATTEMPTS = 2;
    private static final int MAX_REDIRECTS = 3;
    private static final String AGENT = "AndroidDownloadManager/14 (Linux; U; Android 14; Pixel 7 Build/AP1A)";
    private static final Pattern KEY = Pattern.compile("get\\.php\\?md5=[0-9a-fA-F]{32}&(?:amp;)?key=([A-Za-z0-9]+)");

    public interface Connections { HttpURLConnection open(URI uri) throws IOException; }

    private final Connections connections;

    public LibgenResolver() {
        this(uri -> (HttpURLConnection) uri.toURL().openConnection());
    }

    LibgenResolver(Connections connections) { this.connections = connections; }

    public String resolve(String raw) throws IOException {
        String md5 = CatalogUrls.libgenMd5(raw);
        if (md5 == null) return raw;
        for (String host : hosts(URI.create(raw).getHost())) {
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                checkInterrupted();
                try {
                    String key = key(host, md5);
                    if (key == null) continue;
                    String file = file(URI.create("https://" + host + "/get.php?md5=" + md5 + "&key=" + key));
                    if (file != null) return file;
                } catch (IOException | RuntimeException failure) {
                    if (failure instanceof InterruptedIOException && !(failure instanceof SocketTimeoutException)) {
                        throw (InterruptedIOException) failure;
                    }
                    checkInterrupted();
                }
            }
        }
        throw new IOException("LibGen download unavailable");
    }

    private static List<String> hosts(String first) {
        List<String> hosts = new ArrayList<>(CatalogUrls.LIBGEN_MIRRORS.length);
        hosts.add(first.toLowerCase(Locale.ROOT));
        for (String mirror : CatalogUrls.LIBGEN_MIRRORS) {
            String host = URI.create(mirror).getHost();
            if (!hosts.contains(host)) hosts.add(host);
        }
        return hosts;
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private HttpURLConnection open(URI uri) throws IOException {
        HttpURLConnection connection = connections.open(uri);
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(20_000);
        connection.setRequestProperty("User-Agent", AGENT);
        return connection;
    }

    /** Reads the ads page and returns its download key, or null when the page carries none. */
    private String key(String host, String md5) throws IOException {
        HttpURLConnection connection = open(URI.create("https://" + host + "/ads.php?md5=" + md5));
        try {
            connection.setRequestProperty("Accept", "text/html");
            if (connection.getResponseCode() != 200) return null;
            byte[] page = new byte[PAGE_LIMIT];
            int length = 0;
            try (InputStream in = connection.getInputStream()) {
                for (int n; length < PAGE_LIMIT && (n = in.read(page, length, PAGE_LIMIT - length)) != -1; length += n) {
                    checkInterrupted();
                }
            }
            Matcher match = KEY.matcher(new String(page, 0, length, StandardCharsets.ISO_8859_1));
            return match.find() ? match.group(1) : null;
        } finally {
            connection.disconnect();
        }
    }

    /** Follows the keyed URL to the file host without downloading the file; null if it is not a file. */
    private String file(URI uri) throws IOException {
        for (int redirects = 0; ; redirects++) {
            checkInterrupted();
            HttpURLConnection connection = open(uri);
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Range", "bytes=0-0");
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (redirects == MAX_REDIRECTS || location == null || location.isEmpty()) return null;
                    uri = uri.resolve(location);
                    if (!fileHost(uri)) return null;
                    continue;
                }
                String type = connection.getContentType();
                if ((status == 200 || status == 206) && type != null
                        && !type.trim().toLowerCase(Locale.ROOT).startsWith("text/html")) {
                    return uri.toASCIIString();
                }
                return null;
            } finally {
                connection.disconnect();
            }
        }
    }

    private static boolean fileHost(URI uri) {
        String host = uri.getHost();
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null && host != null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && (host.toLowerCase(Locale.ROOT).endsWith(".booksdl.lc") || CatalogUrls.isLibgenHost(host));
    }
}
