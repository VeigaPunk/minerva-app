package com.minervaapk.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Gutendex, a JSON index of Project Gutenberg: the sideload build's book fallback. */
final class Gutendex {
    static final CatalogUrls.Source SOURCE = new CatalogUrls.Source("application/json", CatalogUrls.Source.APP_AGENT,
            20_000, 30_000, "gutenberg.org", "www.gutenberg.org", "gutendex.com", "www.gutendex.com");

    private Gutendex() {}

    static URI search(String query) {
        return URI.create("https://gutendex.com/books?search=" + CatalogUrls.form(query)
                + "&copyright=false&mime_type=application%2Fepub%2Bzip");
    }

    static List<Work> books(InputStream in) throws IOException, JSONException {
        JSONArray results = CatalogJson.object(in).getJSONArray("results");
        List<Work> works = new ArrayList<>(Math.min(results.length(), 20));
        for (int i = 0; i < results.length() && works.size() < 20; i++) {
            JSONObject book = results.optJSONObject(i);
            if (book == null || !Boolean.FALSE.equals(book.opt("copyright"))) continue;
            long id = book.optLong("id", -1);
            String title = CatalogJson.text(book, "title");
            JSONObject formats = book.optJSONObject("formats");
            if (formats == null || title.isEmpty() || id <= 0) continue;
            String epub = CatalogUrls.catalogDownload(formats.optString("application/epub+zip", ""), SOURCE);
            if (epub != null) works.add(new Work(Long.toString(id), title, CatalogJson.creators(book), "Project Gutenberg", epub, "epub"));
        }
        return works;
    }
}
