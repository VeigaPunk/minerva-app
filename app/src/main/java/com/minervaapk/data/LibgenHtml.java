package com.minervaapk.data;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the libgen.li-family search table: title, author, publisher, year, language, pages, size, extension, mirrors. */
final class LibgenHtml {
    private static final int LIMIT = 20;
    private static final Pattern MD5 = Pattern.compile("(?i)md5=([0-9a-f]{32})");
    private static final Pattern YEAR = Pattern.compile("\\d{4}");

    private LibgenHtml() {}

    static List<Work> read(InputStream in, String mirror) throws IOException {
        Document page = Jsoup.parse(in, "UTF-8", mirror + "/");
        List<Work> epubs = new ArrayList<>();
        List<Work> pdfs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element row : page.select("#tablelibgen tbody tr")) {
            Elements cells = row.select("> td");
            if (cells.size() < 9) continue;
            String extension = cells.get(7).text().trim().toLowerCase(Locale.ROOT);
            boolean epub = "epub".equals(extension);
            if (!epub && !"pdf".equals(extension)) continue;
            String title = title(cells.get(0));
            if (title.isEmpty()) continue;
            Matcher md5 = MD5.matcher(cells.get(8).html());
            if (!md5.find()) continue;
            String id = md5.group(1).toLowerCase(Locale.ROOT);
            if (!seen.add(id)) continue;
            String year = cells.get(3).text().trim();
            String detail = YEAR.matcher(year).matches() ? "LibGen · " + year : "LibGen";
            Work work = new Work(id, title, DisplayText.clean(cells.get(1).text()), detail,
                    CatalogUrls.libgenDownload(mirror, id), extension);
            (epub ? epubs : pdfs).add(work);
        }
        List<Work> works = new ArrayList<>(Math.min(LIMIT, epubs.size() + pdfs.size()));
        for (Work work : epubs) if (works.size() < LIMIT) works.add(work);
        for (Work work : pdfs) if (works.size() < LIMIT) works.add(work);
        return works;
    }

    /** Series rows carry a short series link next to the full edition title; keep the longest edition link. */
    private static String title(Element cell) {
        String best = "";
        for (Element link : cell.select("a[href*=edition.php]")) {
            String text = DisplayText.clean(link.text());
            if (text.length() > best.length()) best = text;
        }
        return best;
    }
}
