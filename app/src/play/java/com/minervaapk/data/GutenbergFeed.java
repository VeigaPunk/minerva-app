package com.minervaapk.data;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Project Gutenberg's own OPDS search: each book entry becomes its EPUB download on gutenberg.org. */
final class GutenbergFeed {
    static final CatalogUrls.Source SOURCE = new CatalogUrls.Source("application/atom+xml", CatalogUrls.Source.APP_AGENT,
            20_000, 30_000, "gutenberg.org", "www.gutenberg.org");
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final Pattern BOOK = Pattern.compile("https?://www\\.gutenberg\\.org/ebooks/([1-9][0-9]{0,8})\\.opds");
    private static final int LIMIT = 20;

    private GutenbergFeed() {}

    static URI search(String query) {
        return URI.create("https://www.gutenberg.org/ebooks/search.opds/?query=" + CatalogUrls.form(query));
    }

    /** Author and subject navigation entries share the feed with books; only numbered book entries are kept. */
    static List<Work> read(InputStream in) throws XmlPullParserException, IOException {
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser xml = factory.newPullParser();
        if (xml.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        xml.setInput(in, null);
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
                if (works.size() < LIMIT && id != null && !title.isEmpty()) {
                    works.add(new Work(id, title, author, "Project Gutenberg",
                            "https://www.gutenberg.org/ebooks/" + id + ".epub3.images", "epub"));
                }
                entry = false;
            }
        }
        if (!feed) throw new XmlPullParserException("Expected Atom feed");
        return works;
    }
}
