package com.minervaapk.data;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CatalogUrls {
    enum Source { LIBGEN, SCI_HUB, CROSSREF, GUTENBERG, ARXIV, SEMANTIC_SCHOLAR }
    static final String[] LIBGEN_MIRRORS = {"https://libgen.li", "https://libgen.bz", "https://libgen.vg"};
    private static final String[] LIBGEN_HOSTS = {"libgen.li", "libgen.bz", "libgen.vg"};
    private static final String[] SCI_HUB_HOSTS = {"sci.bban.top", "sci-hub.ren", "sci-hub.se", "sci-hub.st", "sci-hub.ru"};
    private static final String ARXIV_API = "https://export.arxiv.org/api/query?";
    private static final Pattern ARXIV_ID = Pattern.compile(
            "(?:[0-9]{4}\\.[0-9]{4,5}|[a-z][a-z.-]*/[0-9]{7})(?:v[1-9][0-9]*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOI = Pattern.compile("10\\.[0-9]{4,9}/[^\\s\\p{Z}\\p{Cntrl}]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARXIV_DOI = Pattern.compile("10\\.48550/arxiv\\.(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MD5 = Pattern.compile("[0-9a-fA-F]{32}");

    private CatalogUrls() {}

    private static String form(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static URI books(String query) {
        return URI.create("https://gutendex.com/books?search=" + form(query)
                + "&copyright=false&mime_type=application%2Fepub%2Bzip");
    }

    static URI libgenSearch(String mirror, String query) {
        return URI.create(mirror + "/index.php?req=" + form(query) + "&res=25");
    }

    static String libgenDownload(String mirror, String md5) {
        return mirror + "/get.php?md5=" + md5;
    }

    private static String stripPrefix(String value, String... prefixes) {
        for (String prefix : prefixes) {
            if (value.regionMatches(true, 0, prefix, 0, prefix.length())) {
                return value.substring(prefix.length()).trim();
            }
        }
        return value;
    }

    static String doi(String query) {
        String bare = stripPrefix(query, "https://doi.org/", "http://doi.org/", "doi:");
        int end = bare.length();
        while (end > 0 && ".,;".indexOf(bare.charAt(end - 1)) >= 0) end--;
        bare = bare.substring(0, end);
        return DOI.matcher(bare).matches() ? bare : null;
    }

    static URI papers(String query, String doi) {
        String id = stripPrefix(query, "arXiv:", "https://arxiv.org/abs/", "http://arxiv.org/abs/");
        if (doi != null) {
            Matcher match = ARXIV_DOI.matcher(doi);
            if (match.matches()) id = match.group(1);
        }
        if (ARXIV_ID.matcher(id).matches()) {
            return URI.create(ARXIV_API + "id_list=" + form(id) + "&max_results=1");
        }
        if (doi != null) {
            return URI.create(ARXIV_API + "search_query=" + form("doi:" + doi) + "&max_results=1");
        }
        return URI.create(ARXIV_API + "search_query=" + form("all:" + query) + "&start=0&max_results=20");
    }

    /** Percent-encodes each DOI path segment, keeping the separating slashes. */
    private static String doiPath(String doi) {
        StringBuilder segments = new StringBuilder(doi.length());
        for (String segment : doi.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("DOI is not a valid path identifier.");
            }
            if (segments.length() != 0) segments.append('/');
            segments.append(form(segment).replace("+", "%20"));
        }
        return segments.toString();
    }

    static URI semanticScholar(String doi) {
        return URI.create("https://api.semanticscholar.org/graph/v1/paper/DOI:"
                + doiPath(doi) + "?fields=paperId,title,authors.name,year,externalIds,openAccessPdf");
    }

    static URI sciHubPdf(String doi) {
        return URI.create("https://sci.bban.top/pdf/" + doiPath(doi) + ".pdf");
    }

    static URI crossrefDoi(String doi) {
        return URI.create("https://api.crossref.org/works/" + doiPath(doi));
    }

    static URI crossrefSearch(String query) {
        return URI.create("https://api.crossref.org/works?query.bibliographic=" + form(query)
                + "&rows=8&select=DOI,title,author,issued,publisher");
    }

    private static boolean anyHost(String host, String... hosts) {
        for (String candidate : hosts) {
            if (candidate.equalsIgnoreCase(host)) return true;
        }
        return false;
    }

    static boolean isLibgenHost(String host) {
        return host != null && anyHost(host, LIBGEN_HOSTS);
    }

    private static boolean allowedHost(String host, Source source) {
        if (host == null) return false;
        switch (source) {
            case LIBGEN: return anyHost(host, LIBGEN_HOSTS);
            case SCI_HUB: return anyHost(host, SCI_HUB_HOSTS);
            case CROSSREF: return host.equalsIgnoreCase("api.crossref.org");
            case GUTENBERG: return host.equalsIgnoreCase("gutenberg.org") || host.equalsIgnoreCase("www.gutenberg.org")
                    || host.equalsIgnoreCase("gutendex.com") || host.equalsIgnoreCase("www.gutendex.com");
            case ARXIV: return host.equalsIgnoreCase("arxiv.org") || host.equalsIgnoreCase("export.arxiv.org");
            case SEMANTIC_SCHOLAR: return host.equalsIgnoreCase("api.semanticscholar.org");
            default: throw new AssertionError(source);
        }
    }

    static boolean allowedRedirect(URI uri, Source source) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443) && allowedHost(uri.getHost(), source);
    }

    static String catalogDownload(String raw, Source source) {
        if (raw == null) return null;
        try {
            URI uri = new URI(raw);
            if ("http".equalsIgnoreCase(uri.getScheme()) && allowedHost(uri.getHost(), source)) {
                uri = URI.create("https:" + uri.getRawSchemeSpecificPart());
            }
            return allowedRedirect(uri, source) && !uri.getRawPath().isEmpty() ? uri.toASCIIString() : null;
        } catch (URISyntaxException | IllegalArgumentException invalid) {
            return null;
        }
    }

    /** The 32-hex md5 of a LibGen get.php URL on a known mirror, or null for any other URL. */
    static String libgenMd5(String raw) {
        if (raw == null) return null;
        try {
            URI uri = new URI(raw);
            String path = uri.getRawPath();
            String query = uri.getRawQuery();
            if (!allowedRedirect(uri, Source.LIBGEN) || path == null || !path.endsWith("/get.php") || query == null) return null;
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

    /** Catalog files can live on publisher or CDN domains (LibGen resolves to cdn*.booksdl.lc). */
    public static boolean isDownloadUrl(String raw, String extension) {
        if (raw == null || !("epub".equals(extension) || "pdf".equals(extension))) return false;
        try {
            URI uri = new URI(raw);
            String path = uri.getRawPath();
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null
                    && uri.getPort() != 0 && uri.getPort() <= 65535 && path != null && !path.isEmpty();
        } catch (URISyntaxException invalid) {
            return false;
        }
    }
}
