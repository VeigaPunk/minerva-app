package com.minervaapk.data;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

final class ArxivFeed {
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private ArxivFeed() {}

    private static String publishedYear(String date) {
        if (date.length() < 4) return "arXiv";
        for (int i = 0; i < 4; i++) {
            if (date.charAt(i) < '0' || date.charAt(i) > '9') return "arXiv";
        }
        return date.substring(0, 4);
    }

    static List<Work> read(InputStream in) throws XmlPullParserException, IOException {
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser xml = factory.newPullParser();
        if (xml.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        xml.setInput(in, null);
        List<Work> works = new ArrayList<>();
        boolean feed = false, author = false;
        Entry entry = null;
        for (int event; (event = xml.nextToken()) != XmlPullParser.END_DOCUMENT;) {
            if (event == XmlPullParser.DOCDECL) throw new XmlPullParserException("Unexpected document type");
            if (event != XmlPullParser.START_TAG && event != XmlPullParser.END_TAG) continue;
            if (!ATOM.equals(xml.getNamespace())) continue;
            int depth = xml.getDepth();
            String tag = xml.getName();
            if (event == XmlPullParser.START_TAG) {
                if (depth == 1 && "feed".equals(tag)) feed = true;
                else if (feed && depth == 2 && "entry".equals(tag)) entry = new Entry();
                else if (entry != null && depth == 3) {
                    switch (tag) {
                        case "id": entry.id = xml.nextText().trim(); break;
                        case "title": entry.title = DisplayText.clean(xml.nextText()); break;
                        case "published": entry.year = publishedYear(xml.nextText().trim()); break;
                        case "author": author = true; break;
                        case "link":
                            if ("application/pdf".equalsIgnoreCase(xml.getAttributeValue(null, "type"))) {
                                String pdf = CatalogUrls.catalogDownload(xml.getAttributeValue(null, "href"), CatalogUrls.Source.ARXIV);
                                if (pdf != null) entry.pdf = pdf;
                            }
                            break;
                    }
                } else if (entry != null && author && depth == 4 && "name".equals(tag)) {
                    String name = DisplayText.clean(xml.nextText());
                    if (!name.isEmpty()) {
                        if (entry.authors.length() != 0) entry.authors.append(", ");
                        entry.authors.append(name);
                    }
                }
            } else if (depth == 3 && "author".equals(tag)) {
                author = false;
            } else if (depth == 2 && "entry".equals(tag) && entry != null) {
                // arXiv can return an Atom error entry with HTTP 200. This is not a DOI miss.
                if ("Error".equals(entry.title) && entry.id.contains("/api/errors")) {
                    throw new XmlPullParserException("arXiv rejected the query");
                }
                if (works.size() < 20 && !entry.id.isEmpty() && !entry.title.isEmpty() && entry.pdf != null) {
                    works.add(new Work(entry.id, entry.title, entry.authors.toString(), entry.year, entry.pdf, "pdf"));
                }
                entry = null;
                author = false;
            }
        }
        if (!feed) throw new XmlPullParserException("Expected Atom feed");
        return works;
    }

    private static final class Entry {
        String id = "", title = "", year = "arXiv", pdf;
        final StringBuilder authors = new StringBuilder();
    }
}
