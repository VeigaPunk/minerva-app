package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class LibgenResolverTest {
    private static final String MD5 = "0123456789abcdef0123456789abcdef";
    private static final String KEYED_PAGE = "<html><a href=\"get.php?md5=" + MD5 + "&amp;key=K3Y9\"><h2>GET</h2></a></html>";
    private static final String CDN = "https://cdn3.booksdl.lc/get.php?md5=" + MD5 + "&key=K3Y9&file=book.epub";

    private static final class Reply extends HttpURLConnection {
        final int status;
        final String body;
        String location;
        String contentType;
        Reply(URI uri, int status, String body) throws IOException {
            super(uri.toURL());
            this.status = status;
            this.body = body;
        }
        @Override public int getResponseCode() { return status; }
        @Override public String getHeaderField(String name) { return "Location".equalsIgnoreCase(name) ? location : null; }
        @Override public String getContentType() { return contentType; }
        @Override public InputStream getInputStream() { return CatalogMetadataTest.input(body); }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() {}
        @Override public void disconnect() {}
    }

    private static Reply redirect(URI uri, String location) throws IOException {
        Reply reply = new Reply(uri, 302, "");
        reply.location = location;
        return reply;
    }

    private static Reply file(URI uri) throws IOException {
        Reply reply = new Reply(uri, 206, "x");
        reply.contentType = "application/octet-stream";
        return reply;
    }

    @Test public void keyedGetRedirectsToTheCdnFile() throws Exception {
        List<URI> requests = new ArrayList<>();
        LibgenResolver resolver = new LibgenResolver(uri -> {
            requests.add(uri);
            if (uri.getPath().equals("/ads.php")) return new Reply(uri, 200, KEYED_PAGE);
            if (uri.getHost().equals("libgen.li")) return redirect(uri, CDN);
            return file(uri);
        });
        assertEquals(CDN, resolver.resolve("https://libgen.li/get.php?md5=" + MD5));
        assertEquals(Arrays.asList(URI.create("https://libgen.li/ads.php?md5=" + MD5),
                URI.create("https://libgen.li/get.php?md5=" + MD5 + "&key=K3Y9"), URI.create(CDN)), requests);
    }

    @Test public void adsPagesWithoutAKeyFailAfterEveryMirror() {
        List<String> hosts = new ArrayList<>();
        LibgenResolver resolver = new LibgenResolver(uri -> {
            hosts.add(uri.getHost());
            assertEquals("/ads.php", uri.getPath());
            return new Reply(uri, 200, "<html>No key here: get.php?md5=" + MD5 + "</html>");
        });
        IOException failure = assertThrows(IOException.class, () -> resolver.resolve("https://libgen.bz/get.php?md5=" + MD5));
        assertEquals("LibGen download unavailable", failure.getMessage());
        assertEquals(Arrays.asList("libgen.bz", "libgen.bz", "libgen.li", "libgen.li", "libgen.vg", "libgen.vg"), hosts);
    }

    @Test public void transientKeyedFailureIsRetried() throws Exception {
        AtomicInteger keyed = new AtomicInteger();
        LibgenResolver resolver = new LibgenResolver(uri -> {
            if (uri.getPath().equals("/ads.php")) return new Reply(uri, 200, KEYED_PAGE);
            if (uri.getHost().equals("libgen.li")) {
                return keyed.getAndIncrement() == 0 ? new Reply(uri, 503, "") : redirect(uri, CDN);
            }
            return file(uri);
        });
        assertEquals(CDN, resolver.resolve("https://libgen.li/get.php?md5=" + MD5));
        assertEquals(2, keyed.get());
    }

    @Test public void htmlAndUntrustedRedirectsAreNotFiles() throws Exception {
        LibgenResolver resolver = new LibgenResolver(uri -> {
            if (uri.getPath().equals("/ads.php")) return new Reply(uri, 200, KEYED_PAGE);
            if (uri.getHost().equals("libgen.li")) return redirect(uri, "https://cdn.example.org/book.epub");
            Reply page = new Reply(uri, 200, "<html/>");
            page.contentType = "text/html; charset=utf-8";
            return page;
        });
        assertThrows(IOException.class, () -> resolver.resolve("https://libgen.li/get.php?md5=" + MD5));
    }

    @Test public void otherUrlsPassThroughUntouched() throws Exception {
        LibgenResolver resolver = new LibgenResolver(uri -> { throw new AssertionError(uri); });
        String gutenberg = "https://www.gutenberg.org/ebooks/7.epub3.images";
        assertSame(gutenberg, resolver.resolve(gutenberg));
    }
}
