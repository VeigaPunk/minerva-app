package com.minervaapk.data;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Project Gutenberg's own OPDS catalog. Search entries carry no file links, so each book's own feed
 * names the formats it really has: audiobooks and other non-text items have no EPUB or PDF and are dropped.
 */
final class GutenbergFeed {
    static final CatalogUrls.Source SOURCE = new CatalogUrls.Source("application/atom+xml", CatalogUrls.Source.APP_AGENT,
            20_000, 30_000, "gutenberg.org", "www.gutenberg.org");
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final String ACQUISITION = "http://opds-spec.org/acquisition";
    private static final Pattern BOOK = Pattern.compile("https?://www\\.gutenberg\\.org/ebooks/([1-9][0-9]{0,8})\\.opds");
    /** One search page holds 25 entries; each costs a book-feed lookup. */
    static final int ENTRY_LIMIT = 25;

    private GutenbergFeed() {}

    static URI search(String query) {
        return URI.create("https://www.gutenberg.org/ebooks/search.opds/?query=" + CatalogUrls.form(query));
    }

    static URI book(String id) {
        return URI.create("https://www.gutenberg.org/ebooks/" + id + ".opds");
    }

    private static XmlPullParser parser(InputStream in) throws XmlPullParserException {
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser xml = factory.newPullParser();
        if (xml.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        xml.setInput(in, null);
        return xml;
    }

    /**
     * Author and subject navigation entries share the search feed with books; only numbered book entries
     * are kept. Their download URL is the book's own feed until {@link #download} picks a file.
     */
    static List<Work> read(InputStream in) throws XmlPullParserException, IOException {
        XmlPullParser xml = parser(in);
        List<Work> works = new ArrayList<>();
        boolean feed = false, entry = false;
        String id = null, title = "", author = "";
        for (int event; (event = xml.nextToken()) != XmlPullParser.END_DOCUMENT;) {
            if (event == XmlPullParser.DOCDECL) throw new XmlPullParserException("Unexpected document type");
            if (event != XmlPullParser.START_TAG && event != XmlPullParser.END_TAG) continue;
            if (!ATOM.equals(xml.getNamespace())) continue;
            int depth = xml.getDepth();
            String tag = xml.getName();
            if (event == XmlPullParser.START_TAG) {
                if (depth == 1 && "feed".equals(tag)) {
                    feed = true;
                } else if (feed && depth == 2 && "entry".equals(tag)) {
                    entry = true;
                    id = null;
                    title = "";
                    author = "";
                } else if (entry && depth == 3) {
                    switch (tag) {
                        case "id":
                            Matcher book = BOOK.matcher(xml.nextText().trim());
                            id = book.matches() ? book.group(1) : null;
                            break;
                        case "title": title = DisplayText.clean(xml.nextText()); break;
                        case "content": author = DisplayText.clean(xml.nextText()); break;
                    }
                }
            } else if (entry && depth == 2 && "entry".equals(tag)) {
                if (works.size() < ENTRY_LIMIT && id != null && !title.isEmpty()) {
                    works.add(new Work(id, title, author, "Project Gutenberg", book(id).toASCIIString(), null));
                }
                entry = false;
            }
        }
        if (!feed) throw new XmlPullParserException("Expected Atom feed");
        return works;
    }

    /**
     * Reads a book's own feed and returns the search entry with its best file: the EPUB3 with images,
     * else any EPUB, else a PDF. A book with none of those (an audiobook, say) yields no work.
     */
    static List<Work> download(Work entry, InputStream in) throws XmlPullParserException, IOException {
        XmlPullParser xml = parser(in);
        String epub3 = null, epub = null, pdf = null;
        boolean feed = false;
        for (int event; (event = xml.nextToken()) != XmlPullParser.END_DOCUMENT;) {
            if (event == XmlPullParser.DOCDECL) throw new XmlPullParserException("Unexpected document type");
            if (event != XmlPullParser.START_TAG || !ATOM.equals(xml.getNamespace())) continue;
            int depth = xml.getDepth();
            String tag = xml.getName();
            if (depth == 1 && "feed".equals(tag)) feed = true;
            if (!feed || depth != 3 || !"link".equals(tag)) continue;
            if (!ACQUISITION.equals(xml.getAttributeValue(null, "rel"))) continue;
            String type = xml.getAttributeValue(null, "type");
            String href = CatalogUrls.catalogDownload(xml.getAttributeValue(null, "href"), SOURCE);
            if (type == null || href == null) continue;
            switch (type.trim()) {
                case "application/epub+zip":
                    if (href.endsWith(".epub3.images")) { if (epub3 == null) epub3 = href; }
                    else if (epub == null) epub = href;
                    break;
                case "application/pdf":
                    if (pdf == null) pdf = href;
                    break;
            }
        }
        if (!feed) throw new XmlPullParserException("Expected Atom feed");
        String url = epub3 != null ? epub3 : epub;
        String extension = "epub";
        if (url == null) {
            url = pdf;
            extension = "pdf";
        }
        if (url == null) return Collections.emptyList();
        return Collections.singletonList(new Work(entry.getId(), entry.getTitle(), entry.getCreator(),
                entry.getDetail(), url, extension));
    }
}
