package com.minervaapk.data;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/** LibGen and Sci-Hub origins of the sideload build. The Play build has no counterpart to this class. */
public final class Mirrors {
    private static final String BROWSER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36";
    static final String[] LIBGEN_MIRRORS = {"https://libgen.li", "https://libgen.bz", "https://libgen.vg"};
    static final CatalogUrls.Source LIBGEN = new CatalogUrls.Source("text/html", BROWSER_AGENT, 10_000, 20_000,
            "libgen.li", "libgen.bz", "libgen.vg");
    static final CatalogUrls.Source SCI_HUB = new CatalogUrls.Source("application/pdf", BROWSER_AGENT, 10_000, 20_000,
            "sci.bban.top", "sci-hub.ren", "sci-hub.se", "sci-hub.st", "sci-hub.ru");
    private static final Pattern MD5 = Pattern.compile("[0-9a-fA-F]{32}");

    private Mirrors() {}

    static URI libgenSearch(String mirror, String query) {
        return URI.create(mirror + "/index.php?req=" + CatalogUrls.form(query) + "&res=25");
    }

    static String libgenDownload(String mirror, String md5) {
        return mirror + "/get.php?md5=" + md5;
    }

    static URI sciHubPdf(String doi) {
        return URI.create("https://sci.bban.top/pdf/" + CatalogUrls.doiPath(doi) + ".pdf");
    }

    static boolean isLibgenHost(String host) {
        return LIBGEN.allows(host);
    }

    /** The 32-hex md5 of a LibGen get.php URL on a known mirror, or null for any other URL. */
    static String libgenMd5(String raw) {
        if (raw == null) return null;
        try {
            URI uri = new URI(raw);
            String path = uri.getRawPath();
            String query = uri.getRawQuery();
            if (!CatalogUrls.allowedRedirect(uri, LIBGEN) || path == null || !path.endsWith("/get.php") || query == null) return null;
            for (String parameter : query.split("&")) {
                if (parameter.startsWith("md5=") && MD5.matcher(parameter.substring(4)).matches()) return parameter.substring(4);
            }
            return null;
        } catch (URISyntaxException invalid) {
            return null;
        }
    }

    public static boolean isLibgenDownload(String raw) {
        return libgenMd5(raw) != null;
    }
}
