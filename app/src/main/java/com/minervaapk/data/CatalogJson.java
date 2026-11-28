package com.minervaapk.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class CatalogJson {
    private CatalogJson() {}

    // Android's org.json consumes a String. The transport caps bytes while we read,
    // including for chunked/gzip responses that have no usable Content-Length.
    private static JSONObject object(InputStream limited) throws IOException, JSONException {
        Reader reader = new InputStreamReader(limited, StandardCharsets.UTF_8);
        char[] buffer = new char[8192];
        StringBuilder json = new StringBuilder();
        int count;
        while ((count = reader.read(buffer)) != -1) json.append(buffer, 0, count);
        return new JSONObject(json.toString());
    }

    private static String text(JSONObject object, String name) {
        Object value = object.opt(name);
        return value instanceof String ? DisplayText.clean((String) value) : "";
    }

    private static String creators(JSONObject work) {
        JSONArray authors = work.optJSONArray("authors");
        StringBuilder joined = new StringBuilder();
        if (authors != null) {
            for (int i = 0; i < authors.length(); i++) {
                JSONObject author = authors.optJSONObject(i);
                if (author == null) continue;
                String name = text(author, "name");
                if (name.isEmpty()) continue;
                if (joined.length() > 0) joined.append(", ");
                joined.append(name);
            }
        }
        return joined.toString();
    }

    static List<Work> books(InputStream in) throws IOException, JSONException {
        JSONArray results = object(in).getJSONArray("results");
        List<Work> works = new ArrayList<>(Math.min(results.length(), 20));
        for (int i = 0; i < results.length() && works.size() < 20; i++) {
            JSONObject book = results.optJSONObject(i);
            if (book == null || !Boolean.FALSE.equals(book.opt("copyright"))) continue;
            long id = book.optLong("id", -1);
            String title = text(book, "title");
            JSONObject formats = book.optJSONObject("formats");
            if (formats == null || title.isEmpty() || id <= 0) continue;
            String epub = CatalogUrls.catalogDownload(formats.optString("application/epub+zip", ""), CatalogUrls.Source.GUTENBERG);
            if (epub != null) works.add(new Work(Long.toString(id), title, creators(book), "Project Gutenberg", epub, "epub"));
        }
        return works;
    }

    static List<Work> semanticScholar(InputStream in) throws IOException, JSONException {
        JSONObject paper = object(in);
        JSONObject pdf = paper.optJSONObject("openAccessPdf");
        if (pdf == null) return Collections.emptyList();
        if (!pdf.isNull("status")) {
            String status = pdf.optString("status", "");
            if (!("GOLD".equalsIgnoreCase(status) || "GREEN".equalsIgnoreCase(status)
                    || "HYBRID".equalsIgnoreCase(status) || "BRONZE".equalsIgnoreCase(status))) {
                return Collections.emptyList();
            }
        }
        String url = pdf.optString("url", "");
        if (!CatalogUrls.isDownloadUrl(url, "pdf")) return Collections.emptyList();
        String title = text(paper, "title");
        String id = text(paper, "paperId");
        if (title.isEmpty() || id.isEmpty()) throw new JSONException("Missing paper metadata");
        int year = paper.optInt("year", -1);
        return Collections.singletonList(new Work(id, title, creators(paper), year >= 1000 && year <= 9999
                ? Integer.toString(year) : "Semantic Scholar", url, "pdf"));
    }

    /** Crossref titles may carry JATS/HTML markup such as {@code <i>} or {@code <sub>}. */
    private static String markupText(String value) {
        return DisplayText.clean(Jsoup.parse(value).text());
    }

    private static String crossrefTitle(JSONObject item) {
        JSONArray titles = item.optJSONArray("title");
        if (titles == null) return "";
        Object value = titles.opt(0);
        return value instanceof String ? markupText((String) value) : "";
    }

    private static String crossrefCreators(JSONObject item) {
        JSONArray authors = item.optJSONArray("author");
        StringBuilder joined = new StringBuilder();
        if (authors != null) {
            for (int i = 0; i < authors.length(); i++) {
                JSONObject author = authors.optJSONObject(i);
                if (author == null) continue;
                String name = DisplayText.clean(text(author, "given") + " " + text(author, "family"));
                if (name.isEmpty()) name = text(author, "name");
                if (name.isEmpty()) continue;
                if (joined.length() > 0) joined.append(", ");
                joined.append(name);
            }
        }
        return joined.toString();
    }

    private static String sciHubDetail(JSONObject item) {
        JSONObject issued = item.optJSONObject("issued");
        JSONArray parts = issued == null ? null : issued.optJSONArray("date-parts");
        JSONArray first = parts == null ? null : parts.optJSONArray(0);
        int year = first == null ? -1 : first.optInt(0, -1);
        return year >= 1000 && year <= 9999 ? "Sci-Hub · " + year : "Sci-Hub";
    }

    static List<Work> crossrefDoi(InputStream in, String doi, String pdfUrl) throws IOException, JSONException {
        JSONObject message = object(in).getJSONObject("message");
        String title = crossrefTitle(message);
        return Collections.singletonList(new Work(doi, title.isEmpty() ? doi : title, crossrefCreators(message),
                sciHubDetail(message), pdfUrl, "pdf"));
    }

    static List<Work> crossrefSearch(InputStream in) throws IOException, JSONException {
        JSONArray items = object(in).getJSONObject("message").getJSONArray("items");
        List<Work> works = new ArrayList<>(Math.min(items.length(), 8));
        for (int i = 0; i < items.length() && works.size() < 8; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String doi = text(item, "DOI");
            String title = crossrefTitle(item);
            if (doi.isEmpty() || title.isEmpty()) continue;
            String pdf;
            try {
                pdf = CatalogUrls.sciHubPdf(doi).toASCIIString();
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            works.add(new Work(doi, title, crossrefCreators(item), sciHubDetail(item), pdf, "pdf"));
        }
        return works;
    }
}
