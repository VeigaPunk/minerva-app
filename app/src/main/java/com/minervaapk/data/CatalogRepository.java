package com.minervaapk.data;

import org.json.JSONException;
import org.xmlpull.v1.XmlPullParserException;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class CatalogRepository {
    public static final String NO_OPEN_PDF = "No open-access PDF was found for this DOI.";
    public static final String PDF_UNAVAILABLE = "Couldn’t check the PDF with its server. Check your connection and try again.";
    static final int RESPONSE_LIMIT = 2 * 1024 * 1024;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "Minerva catalog"));
    private final Connections connections;
    private final Shelf shelf = new Shelf(this);
    // All three fields below are protected by this repository's monitor. Lookups may run
    // concurrently, so a cancel or newer search disconnects every open connection.
    private long generation;
    private Future<?> pending;
    private final Set<HttpURLConnection> active = new HashSet<>();

    interface Connections { HttpURLConnection open(URI uri) throws IOException; }
    interface Parse { List<Work> read(InputStream in) throws IOException, JSONException, XmlPullParserException; }

    public CatalogRepository() {
        this(uri -> (HttpURLConnection) uri.toURL().openConnection());
    }

    CatalogRepository(Connections connections) { this.connections = connections; }

    public ExecutorService getSearchExecutor() { return executor; }

    public void search(Category category, String query, SearchCallback callback) {
        List<HttpURLConnection> previous;
        synchronized (this) {
            previous = supersede();
            long ticket = generation;
            pending = executor.submit(() -> runSearch(ticket, category, query, callback));
        }
        disconnect(previous);
    }

    public void cancelPendingSearch() {
        List<HttpURLConnection> previous;
        synchronized (this) { previous = supersede(); }
        disconnect(previous);
    }

    private List<HttpURLConnection> supersede() {
        generation++;
        if (pending != null) {
            pending.cancel(true);
            executor.remove((Runnable) pending);
            pending = null;
        }
        List<HttpURLConnection> previous = new ArrayList<>(active);
        active.clear();
        return previous;
    }

    private static void disconnect(List<HttpURLConnection> connections) {
        for (HttpURLConnection connection : connections) connection.disconnect();
    }

    private static String queryText(String query) throws Notice {
        if (query == null) throw new Notice("Enter a search term.");
        int start = 0, end = query.length();
        while (start < end && isSpace(query.codePointAt(start))) start += Character.charCount(query.codePointAt(start));
        while (end > start && isSpace(query.codePointBefore(end))) end -= Character.charCount(query.codePointBefore(end));
        if (end == start) throw new Notice("Enter a search term.");
        if (end - start > 1024 || query.codePointCount(start, end) > 512) {
            throw new Notice("Use a search term of 512 characters or fewer.");
        }
        return query.substring(start, end);
    }

    private static boolean isSpace(int cp) { return Character.isWhitespace(cp) || Character.isSpaceChar(cp); }

    private void runSearch(long ticket, Category category, String query, SearchCallback callback) {
        if (callback == null) return;
        List<Work> works = null;
        String error = null;
        try {
            String term = queryText(query);
            if (category == Category.BOOKS) works = shelf.books(ticket, term);
            else if (category == Category.PAPERS) works = shelf.papers(ticket, term);
            else throw new Notice("Choose Books or Papers.");
        } catch (Notice notice) {
            error = notice.getMessage();
        } catch (SocketTimeoutException timeout) {
            error = "The catalog took too long to respond. Try again.";
        } catch (XmlPullParserException | JSONException malformed) {
            error = "The catalog returned an unreadable response. Try again later.";
        } catch (IOException | SecurityException failure) {
            error = "Could not reach the catalog. Check your connection and try again.";
        } catch (RuntimeException | StackOverflowError unexpected) {
            error = "The catalog returned an unreadable response. Try again later.";
        }
        // A cancel/new search and callback delivery must have one total order. The
        // activity's callback posts to its UI thread; it must not wait for it here.
        synchronized (this) {
            if (generation != ticket || Thread.currentThread().isInterrupted()) return;
            pending = null;
            if (error == null) callback.onSuccess(works); else callback.onError(error);
        }
    }

    /** Fallback steps swallow provider failures, but never a cancellation or a superseded search. */
    void rethrowIfCancelled(long ticket, Exception failure) throws InterruptedIOException {
        if (failure instanceof InterruptedIOException && !(failure instanceof SocketTimeoutException)) {
            throw (InterruptedIOException) failure;
        }
        synchronized (this) {
            if (generation != ticket || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        }
    }

    /** Opens a connection that a cancel or a newer search can disconnect; callers must {@link #release} it. */
    HttpURLConnection open(long ticket, URI uri, CatalogUrls.Source source) throws IOException {
        HttpURLConnection connection = track(ticket, connections.open(uri));
        connection.setConnectTimeout(source.connectTimeout);
        connection.setReadTimeout(source.readTimeout);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", source.accept);
        connection.setRequestProperty("User-Agent", source.agent);
        return connection;
    }

    private HttpURLConnection track(long ticket, HttpURLConnection connection) throws InterruptedIOException {
        synchronized (this) {
            if (generation != ticket || Thread.currentThread().isInterrupted()) {
                connection.disconnect();
                throw new InterruptedIOException();
            }
            active.add(connection);
        }
        return connection;
    }

    void release(HttpURLConnection connection) {
        synchronized (this) { active.remove(connection); }
        connection.disconnect();
    }

    /** How a result's PDF link responds; the probe is cancelled with this search. */
    PdfProbe.Result probePdf(long ticket, String url) throws InterruptedIOException {
        return new PdfProbe(new PdfProbe.Connections() {
            @Override public HttpURLConnection open(URI uri) throws IOException { return track(ticket, connections.open(uri)); }
            @Override public void release(HttpURLConnection connection) { CatalogRepository.this.release(connection); }
        }).probe(url);
    }

    static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    List<Work> fetch(long ticket, URI uri, CatalogUrls.Source source, Parse parser)
            throws IOException, JSONException, XmlPullParserException {
        for (int redirects = 0; ; redirects++) {
            if (!CatalogUrls.allowedRedirect(uri, source)) throw new Notice("The catalog supplied an untrusted redirect.");
            HttpURLConnection connection = open(ticket, uri, source);
            try {
                int status = connection.getResponseCode();
                if (isRedirect(status)) {
                    String location = connection.getHeaderField("Location");
                    if (redirects == 4 || location == null || location.isEmpty()) throw new Notice("The catalog could not finish its redirect.");
                    try { uri = uri.resolve(location); }
                    catch (IllegalArgumentException invalid) { throw new Notice("The catalog supplied an invalid redirect."); }
                    continue;
                }
                if (status == 404 && source == CatalogUrls.Source.SEMANTIC_SCHOLAR) throw new Notice(NO_OPEN_PDF);
                if (status == 429) throw new Notice("The catalog is receiving too many requests. Try again later.");
                if (status != 200) throw new Notice("The catalog could not complete the search (HTTP " + status + ").");
                if (connection.getContentLengthLong() > RESPONSE_LIMIT) throw tooLarge();
                try (InputStream in = new LimitedInput(connection.getInputStream())) { return parser.read(in); }
            } finally {
                release(connection);
            }
        }
    }

    static final class Notice extends IOException {
        Notice(String message) { super(message); }
    }

    private static Notice tooLarge() { return new Notice("The catalog response was too large. Try a more specific search."); }

    private static final class LimitedInput extends FilterInputStream {
        private int remaining = RESPONSE_LIMIT;
        LimitedInput(InputStream source) { super(source); }
        @Override public int read() throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int value = in.read();
            if (value != -1 && --remaining < 0) throw tooLarge();
            return value;
        }
        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int n = in.read(buffer, offset, Math.min(length, remaining + 1));
            if (n > remaining) throw tooLarge();
            if (n > 0) remaining -= n;
            return n;
        }
    }
}
