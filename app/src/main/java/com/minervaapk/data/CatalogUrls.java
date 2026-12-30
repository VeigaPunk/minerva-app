package com.minervaapk.data;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CatalogUrls {
    /** A catalog origin: the exact HTTPS hosts it may redirect within, and how it is asked for data. */
    static final class Source {
        static final String APP_AGENT = "MinervaAPK/1.3.1 (+https://github.com/VeigaPunk/minervaapk)";
        static final Source ARXIV = new Source("application/atom+xml", APP_AGENT, 20_000, 30_000, "arxiv.org", "export.arxiv.org");
        static final Source SEMANTIC_SCHOLAR = new Source("application/json", APP_AGENT, 20_000, 30_000, "api.semanticscholar.org");

        final String accept;
        final String agent;
        final int connectTimeout;
        final int readTimeout;
        private final String[] hosts;

        Source(String accept, String agent, int connectTimeout, int readTimeout, String... hosts) {
            this.accept = accept;
            this.agent = agent;
            this.connectTimeout = connectTimeout;
            this.readTimeout = readTimeout;
            this.hosts = hosts;
        }

        boolean allows(String host) {
            if (host == null) return false;
            for (String candidate : hosts) {
                if (candidate.equalsIgnoreCase(host)) return true;
            }
            return false;
        }
    }

    private static final String ARXIV_API = "https://export.arxiv.org/api/query?";
    private static final Pattern ARXIV_ID = Pattern.compile(
            "(?:[0-9]{4}\\.[0-9]{4,5}|[a-z][a-z.-]*/[0-9]{7})(?:v[1-9][0-9]*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOI = Pattern.compile("10\\.[0-9]{4,9}/[^\\s\\p{Z}\\p{Cntrl}]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARXIV_DOI = Pattern.compile("10\\.48550/arxiv\\.(.+)", Pattern.CASE_INSENSITIVE);

    private CatalogUrls() {}

    static String form(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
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
        return bare.length() <= 256 && DOI.matcher(bare).matches() ? bare : null;
    }

    static String arxivId(String query) {
        if (query == null) return null;
        String id = stripPrefix(query, "arXiv:", "https://arxiv.org/abs/", "http://arxiv.org/abs/");
        return ARXIV_ID.matcher(id).matches() ? id : null;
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
    static String doiPath(String doi) {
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

    static boolean allowedRedirect(URI uri, Source source) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443) && source.allows(uri.getHost());
    }

    static String catalogDownload(String raw, Source source) {
        if (raw == null) return null;
        try {
            URI uri = new URI(raw);
            if ("http".equalsIgnoreCase(uri.getScheme()) && source.allows(uri.getHost())) {
                uri = URI.create("https:" + uri.getRawSchemeSpecificPart());
            }
            return allowedRedirect(uri, source) && !uri.getRawPath().isEmpty() ? uri.toASCIIString() : null;
        } catch (URISyntaxException | IllegalArgumentException invalid) {
            return null;
        }
    }

    /** Catalog files can live on publisher or CDN domains, not only on the catalog's own hosts. */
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
