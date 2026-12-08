package com.minervaapk.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Crossref metadata for the sideload build's Sci-Hub paper results. */
final class Crossref {
    static final CatalogUrls.Source SOURCE = new CatalogUrls.Source("application/json", CatalogUrls.Source.APP_AGENT,
            10_000, 20_000, "api.crossref.org");

    private Crossref() {}

    static URI doiUrl(String doi) {
        return URI.create("https://api.crossref.org/works/" + CatalogUrls.doiPath(doi));
    }

    static URI searchUrl(String query) {
        return URI.create("https://api.crossref.org/works?query.bibliographic=" + CatalogUrls.form(query)
                + "&rows=8&select=DOI,title,author,issued,publisher");
    }

    /** Crossref titles may carry JATS/HTML markup such as {@code <i>} or {@code <sub>}. */
    private static String markupText(String value) {
        return DisplayText.clean(Jsoup.parse(value).text());
    }

    private static String title(JSONObject item) {
        JSONArray titles = item.optJSONArray("title");
        if (titles == null) return "";
        Object value = titles.opt(0);
        return value instanceof String ? markupText((String) value) : "";
    }

    private static String creators(JSONObject item) {
        JSONArray authors = item.optJSONArray("author");
        StringBuilder joined = new StringBuilder();
        if (authors != null) {
            for (int i = 0; i < authors.length(); i++) {
                JSONObject author = authors.optJSONObject(i);
                if (author == null) continue;
                String name = DisplayText.clean(CatalogJson.text(author, "given") + " " + CatalogJson.text(author, "family"));
                if (name.isEmpty()) name = CatalogJson.text(author, "name");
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

    static List<Work> doiPaper(InputStream in, String doi, String pdfUrl) throws IOException, JSONException {
        JSONObject message = CatalogJson.object(in).getJSONObject("message");
        String title = title(message);
        return Collections.singletonList(new Work(doi, title.isEmpty() ? doi : title, creators(message),
                sciHubDetail(message), pdfUrl, "pdf"));
    }

    static List<Work> sciHubPapers(InputStream in) throws IOException, JSONException {
        JSONArray items = CatalogJson.object(in).getJSONObject("message").getJSONArray("items");
        List<Work> works = new ArrayList<>(Math.min(items.length(), 8));
        for (int i = 0; i < items.length() && works.size() < 8; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String doi = CatalogJson.text(item, "DOI");
            String title = title(item);
            if (doi.isEmpty() || title.isEmpty()) continue;
            String pdf;
            try {
                pdf = Mirrors.sciHubPdf(doi).toASCIIString();
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            works.add(new Work(doi, title, creators(item), sciHubDetail(item), pdf, "pdf"));
        }
        return works;
    }
}
