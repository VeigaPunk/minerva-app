package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.Test;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class CatalogMetadataTest {
    static ByteArrayInputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    static String libgenRow(String titleCell, String author, String year, String extension, String mirrors) {
        return "<tr><td>" + titleCell + "</td><td>" + author + "</td><td>Publisher</td><td>" + year
                + "</td><td>English</td><td>300</td><td><a href=\"file.php?id=1\">1 MB</a></td><td>" + extension
                + "</td><td>" + mirrors + "</td></tr>";
    }

    static String libgenPage(String... rows) {
        return "<html><body><table id=\"tablelibgen\"><thead><tr><th>Title</th></tr></thead><tbody>"
                + String.join("", rows) + "</tbody></table></body></html>";
    }

    static String libgenMirrors(String md5) {
        return "<a href=\"/ads.php?md5=" + md5 + "\">[1]</a><a href=\"https://annas-archive.org/md5/" + md5 + "\">[2]</a>";
    }

    @Test public void libgenRowsYieldEpubThenPdfDownloadsOnTheSameMirror() throws Exception {
        String pdfMd5 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", epubMd5 = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        String html = libgenPage(
                libgenRow("<a href=\"edition.php?id=1\">Paper  book</a>", "P. Author", "2001", "PDF", libgenMirrors(pdfMd5)),
                libgenRow("<a href=\"series.php?id=9\">Dune</a><a href=\"edition.php?id=2\">Dune</a><br>"
                        + "<a href=\"edition.php?id=2\">Tom &amp; Jerry &eacute;t&eacute;</a>", "A &amp; B", "n/a", "epub", libgenMirrors(epubMd5)),
                libgenRow("<a href=\"edition.php?id=3\">Comic</a>", "C", "1999", "cbr", libgenMirrors("cccccccccccccccccccccccccccccccc")),
                libgenRow("<a href=\"edition.php?id=4\">Duplicate</a>", "D", "2002", "epub", libgenMirrors(epubMd5.toUpperCase())),
                libgenRow("<a href=\"edition.php?id=5\">No mirror</a>", "E", "2003", "epub", "<a href=\"/elsewhere\">x</a>"),
                libgenRow("<a href=\"series.php?id=6\">Only series</a>", "F", "2004", "epub", libgenMirrors("dddddddddddddddddddddddddddddddd")),
                "<tr><td>short</td><td>row</td></tr>");
        List<Work> works = LibgenHtml.read(input(html), "https://libgen.bz");
        assertEquals(2, works.size());
        Work epub = works.get(0);
        assertEquals(epubMd5, epub.getId());
        assertEquals("Tom & Jerry été", epub.getTitle());
        assertEquals("A & B", epub.getCreator());
        assertEquals("LibGen", epub.getDetail());
        assertEquals("epub", epub.getExtension());
        assertEquals("https://libgen.bz/get.php?md5=" + epubMd5, epub.getDownloadUrl());
        Work pdf = works.get(1);
        assertEquals("Paper book", pdf.getTitle());
        assertEquals("P. Author", pdf.getCreator());
        assertEquals("LibGen · 2001", pdf.getDetail());
        assertEquals("pdf", pdf.getExtension());
        assertEquals("https://libgen.bz/get.php?md5=" + pdfMd5.toLowerCase(), pdf.getDownloadUrl());
        assertTrue(CatalogUrls.isLibgenDownload(pdf.getDownloadUrl()));
        assertTrue(LibgenHtml.read(input("<html><body>No results</body></html>"), "https://libgen.li").isEmpty());
    }

    @Test public void crossrefMetadataBecomesSciHubPapers() throws Exception {
        String doiJson = "{\"message\":{\"DOI\":\"10.1234/x\",\"title\":[\"A <i>quantum</i>&amp;\\n study\"],"
                + "\"author\":[{\"given\":\"Ada\",\"family\":\"Lovelace\"},{\"name\":\"CERN Team\"},{\"family\":\"Solo\"}],"
                + "\"issued\":{\"date-parts\":[[2020,5,1]]}}}";
        Work paper = CatalogJson.crossrefDoi(input(doiJson), "10.1234/x", "https://sci.bban.top/pdf/10.1234/x.pdf").get(0);
        assertEquals("10.1234/x", paper.getId());
        assertEquals("A quantum& study", paper.getTitle());
        assertEquals("Ada Lovelace, CERN Team, Solo", paper.getCreator());
        assertEquals("Sci-Hub · 2020", paper.getDetail());
        assertEquals("https://sci.bban.top/pdf/10.1234/x.pdf", paper.getDownloadUrl());
        assertEquals("pdf", paper.getExtension());
        Work untitled = CatalogJson.crossrefDoi(input("{\"message\":{\"issued\":{\"date-parts\":[[null]]}}}"), "10.1/y", "u").get(0);
        assertEquals("10.1/y", untitled.getTitle());
        assertEquals("Sci-Hub", untitled.getDetail());

        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            items.append(",{\"DOI\":\"10.1234/item(").append(i).append(")\",\"title\":[\"Item ").append(i)
                    .append("\"],\"issued\":{\"date-parts\":[[1999]]}}");
        }
        String search = "{\"message\":{\"items\":[{\"DOI\":\"\",\"title\":[\"No DOI\"]},{\"DOI\":\"10.1234/untitled\",\"title\":[]}"
                + items + "]}}";
        List<Work> found = CatalogJson.crossrefSearch(input(search));
        assertEquals(8, found.size());
        assertEquals("Item 0", found.get(0).getTitle());
        assertEquals("Sci-Hub · 1999", found.get(0).getDetail());
        assertEquals("https://sci.bban.top/pdf/10.1234/item%280%29.pdf", found.get(0).getDownloadUrl());
        assertEquals("10.1234/item(7)", found.get(7).getId());
    }

    @Test public void sciHubAndCrossrefUrlsEncodeEveryDoiSegment() {
        String doi = "10.1002/(SICI)1097-4636(199706)35:4<x>;2-B?a&b";
        assertEquals("https://sci.bban.top/pdf/10.1002/%28SICI%291097-4636%28199706%2935%3A4%3Cx%3E%3B2-B%3Fa%26b.pdf",
                CatalogUrls.sciHubPdf(doi).toString());
        assertEquals("https://api.crossref.org/works/10.1002/%28SICI%291097-4636%28199706%2935%3A4%3Cx%3E%3B2-B%3Fa%26b",
                CatalogUrls.crossrefDoi(doi).toString());
        assertEquals("https://api.crossref.org/works?query.bibliographic=S%C3%A3o+%26+C%2B%2B&rows=8&select=DOI,title,author,issued,publisher",
                CatalogUrls.crossrefSearch("São & C++").toString());
        assertEquals("https://libgen.li/index.php?req=S%C3%A3o+%26+C%2B%2B&res=25",
                CatalogUrls.libgenSearch("https://libgen.li", "São & C++").toString());
        assertEquals("10.1234/abc", CatalogUrls.doi("https://doi.org/10.1234/abc.;,"));
        assertThrows(IllegalArgumentException.class, () -> CatalogUrls.sciHubPdf("10.1234//x"));
    }

    @Test public void newProviderOriginsAreExactHosts() {
        for (String host : new String[] {"libgen.li", "LIBGEN.BZ", "libgen.vg"}) {
            assertTrue(host, CatalogUrls.allowedRedirect(URI.create("https://" + host + "/index.php"), CatalogUrls.Source.LIBGEN));
        }
        for (String host : new String[] {"sci.bban.top", "sci-hub.ren", "sci-hub.se", "sci-hub.st", "Sci-Hub.RU"}) {
            assertTrue(host, CatalogUrls.allowedRedirect(URI.create("https://" + host + "/pdf/x"), CatalogUrls.Source.SCI_HUB));
        }
        assertTrue(CatalogUrls.allowedRedirect(URI.create("https://api.crossref.org/works"), CatalogUrls.Source.CROSSREF));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("http://libgen.li/x"), CatalogUrls.Source.LIBGEN));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://libgen.is/x"), CatalogUrls.Source.LIBGEN));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://mirror.libgen.li/x"), CatalogUrls.Source.LIBGEN));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://sci-hub.ru.example/x"), CatalogUrls.Source.SCI_HUB));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://sci-hub.se/x"), CatalogUrls.Source.CROSSREF));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://crossref.org/works"), CatalogUrls.Source.CROSSREF));
        assertTrue(CatalogUrls.isDownloadUrl("https://cdn3.booksdl.lc/get.php?md5=x&key=y", "epub"));
        assertTrue(CatalogUrls.isDownloadUrl("https://sci.bban.top/pdf/10.1234/x.pdf", "pdf"));
        for (String url : new String[] {"http://cdn3.booksdl.lc/a", "https://cdn3.booksdl.lc", "https://u:p@cdn3.booksdl.lc/a", "file:///sdcard/a"}) {
            assertFalse(url, CatalogUrls.isDownloadUrl(url, "epub"));
        }
        assertFalse(CatalogUrls.isDownloadUrl("https://cdn3.booksdl.lc/a", "cbr"));
    }

    @Test public void libgenDownloadsAreKnownMirrorGetPhpWithMd5() {
        String md5 = "0123456789abcdef0123456789ABCDEF";
        assertTrue(CatalogUrls.isLibgenDownload("https://libgen.li/get.php?md5=" + md5));
        assertTrue(CatalogUrls.isLibgenDownload("https://LIBGEN.VG/get.php?key=x&md5=" + md5));
        for (String url : new String[] {"http://libgen.li/get.php?md5=" + md5, "https://libgen.is/get.php?md5=" + md5,
                "https://libgen.li/ads.php?md5=" + md5, "https://libgen.li/get.php?md5=" + md5.substring(1),
                "https://libgen.li/get.php?md5=" + md5 + "0", "https://u@libgen.li/get.php?md5=" + md5,
                "https://libgen.li:8443/get.php?md5=" + md5, "https://libgen.li/get.php", "not a url", null}) {
            assertFalse(String.valueOf(url), CatalogUrls.isLibgenDownload(url));
        }
    }

    @Test public void queryStringsKeepLiteralPunctuationAndUnicode() {
        assertEquals("https://gutendex.com/books?search=S%C3%A3o+%26+C%2B%2B&copyright=false&mime_type=application%2Fepub%2Bzip",
                CatalogUrls.books("São & C++").toString());
        assertEquals("search_query=all%3Aquantum+%26+space&start=0&max_results=20",
                papers("quantum & space").getRawQuery());
        assertEquals("id_list=2301.00456v2&max_results=1", papers("arXiv:2301.00456v2").getRawQuery());
        assertEquals("id_list=hep-th%2F9901001&max_results=1", papers("hep-th/9901001").getRawQuery());
        assertEquals("id_list=2301.00456&max_results=1", papers("https://doi.org/10.48550/arXiv.2301.00456").getRawQuery());
        for (String prefix : new String[] {"", "doi:", "DOI: ", "http://doi.org/", "https://doi.org/"}) {
            assertEquals("search_query=doi%3A10.1234%2FA%2BB%3FC%23D&max_results=1", papers(prefix + "10.1234/A+B?C#D").getRawQuery());
        }
        assertNull(CatalogUrls.doi("words 10.1234/a"));
        URI s2 = CatalogUrls.semanticScholar("10.1234/A+B?C#D");
        assertEquals("/graph/v1/paper/DOI:10.1234/A%2BB%3FC%23D", s2.getRawPath());
        assertEquals("fields=paperId,title,authors.name,year,externalIds,openAccessPdf", s2.getRawQuery());
    }

    private static URI papers(String query) { return CatalogUrls.papers(query, CatalogUrls.doi(query)); }

    @Test public void redirectOriginsAreScopedAndNeverDowngraded() {
        assertTrue(CatalogUrls.allowedRedirect(URI.create("https://www.gutenberg.org/a"), CatalogUrls.Source.GUTENBERG));
        for (String host : new String[] {"arxiv.org", "export.arxiv.org"}) {
            assertTrue(CatalogUrls.allowedRedirect(URI.create("https://" + host + "/x"), CatalogUrls.Source.ARXIV));
        }
        for (String url : new String[] {"http://arxiv.org/x", "https://arxiv.org.example/x", "https://notarxiv.org/x",
                "https://arxiv.org@other.example/x", "https://user@arxiv.org/x", "https://arxiv.org:8080/x",
                "https://other.arxiv.org/x", "https://gutendex.com/x"}) {
            assertFalse(url, CatalogUrls.allowedRedirect(URI.create(url), CatalogUrls.Source.ARXIV));
        }
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://example.semanticscholar.org/"), CatalogUrls.Source.SEMANTIC_SCHOLAR));
        assertNull(CatalogUrls.catalogDownload("http://gutenberg.org.evil.example/a", CatalogUrls.Source.GUTENBERG));
    }

    @Test public void booksRequirePublicDomainEpubAndDisplayPlainMetadata() throws Exception {
        String good = "{\"id\":7,\"copyright\":false,\"title\":\"  \u00a0Test\\nbook  \",\"authors\":[{\"name\":\"A\\t B\"},{\"name\":\"C\"}],"
                + "\"formats\":{\"application/epub+zip\":\"http://www.gutenberg.org/ebooks/7.epub3.images\"}}";
        List<Work> works = CatalogJson.books(input("{\"results\":[" + good + "," + good.replace("false", "true") + ","
                + good.replace("application/epub+zip", "text/html") + "," + good.replace("www.gutenberg.org", "not-gutenberg.org") + "]}"));
        assertEquals(1, works.size());
        Work work = works.get(0);
        assertEquals("7", work.getId());
        assertEquals("Test book", work.getTitle());
        assertEquals("A B, C", work.getCreator());
        assertEquals("Project Gutenberg", work.getDetail());
        assertEquals("https://www.gutenberg.org/ebooks/7.epub3.images", work.getDownloadUrl());
        assertEquals("epub", work.getExtension());
    }

    @Test public void onlyLegitimateOpenAccessPdfsAreReturned() throws Exception {
        String begin = "{\"paperId\":\"abc\",\"title\":\"My paper\",\"year\":2012,\"authors\":[{\"name\":\"Ána\"}],\"openAccessPdf\":";
        String url = "\"url\":\"https://publisher.example/file.pdf?sig=abc%2Bdef\"";
        for (String status : new String[] {"", ",\"status\":null", ",\"status\":\"GOLD\"", ",\"status\":\"GREEN\"", ",\"status\":\"HYBRID\"", ",\"status\":\"BRONZE\""}) {
            Work work = CatalogJson.semanticScholar(input(begin + "{" + url + status + "}}")).get(0);
            assertEquals("2012", work.getDetail());
            assertEquals("Ána", work.getCreator());
            assertEquals("https://publisher.example/file.pdf?sig=abc%2Bdef", work.getDownloadUrl());
            assertEquals("pdf", work.getExtension());
        }
        for (String pdf : new String[] {"null", "{}", "{" + url + ",\"status\":\"CLOSED\"}", "{" + url + ",\"status\":\"unknown\"}",
                "{\"url\":\"http://example.org/x\"}", "{\"url\":\"file:///sdcard/secret\"}", "{\"url\":\"https://u:p@example.org/x\"}"}) {
            assertTrue(pdf, CatalogJson.semanticScholar(input(begin + pdf + "}")).isEmpty());
        }
    }

    @Test public void atomPapersUseOnlyNamespaceCorrectMetadataAndArxivPdfs() throws Exception {
        String entry = "<entry><id>http://arxiv.org/abs/2301.00001</id><x:title>Wrong title</x:title><title>Math\n &amp;  art</title>"
                + "<author><name>A</name></author><author><name>B\n C</name></author><published>2023-01-01T00:00:00Z</published>"
                + "<link type='application/pdf' href='http://arxiv.org/pdf/2301.00001'/></entry>";
        String xml = "<feed xmlns='http://www.w3.org/2005/Atom' xmlns:x='urn:other'>" + entry + entry.replace("http://arxiv.org/pdf", "https://other.example/pdf") + "</feed>";
        List<Work> works = ArxivFeed.read(input(xml));
        assertEquals(1, works.size());
        Work paper = works.get(0);
        assertEquals("Math & art", paper.getTitle());
        assertEquals("A, B C", paper.getCreator());
        assertEquals("2023", paper.getDetail());
        assertEquals("https://arxiv.org/pdf/2301.00001", paper.getDownloadUrl());
        assertThrows(XmlPullParserException.class, () -> ArxivFeed.read(input("<!DOCTYPE feed [<!ENTITY x 'forbidden'>]>" + xml)));
        assertThrows(XmlPullParserException.class, () -> ArxivFeed.read(input("<html/>")));
    }
}
