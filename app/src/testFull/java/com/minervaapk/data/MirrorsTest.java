package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.net.URI;
import java.util.List;

public class MirrorsTest {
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
        List<Work> works = LibgenHtml.read(CatalogMetadataTest.input(html), "https://libgen.bz");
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
        assertTrue(Mirrors.isLibgenDownload(pdf.getDownloadUrl()));
        assertTrue(LibgenHtml.read(CatalogMetadataTest.input("<html><body>No results</body></html>"), "https://libgen.li").isEmpty());
    }

    @Test public void crossrefMetadataBecomesSciHubPapers() throws Exception {
        String doiJson = "{\"message\":{\"DOI\":\"10.1234/x\",\"title\":[\"A <i>quantum</i>&amp;\\n study\"],"
                + "\"author\":[{\"given\":\"Ada\",\"family\":\"Lovelace\"},{\"name\":\"CERN Team\"},{\"family\":\"Solo\"}],"
                + "\"issued\":{\"date-parts\":[[2020,5,1]]}}}";
        Work paper = Crossref.doiPaper(CatalogMetadataTest.input(doiJson), "10.1234/x", "https://sci.bban.top/pdf/10.1234/x.pdf").get(0);
        assertEquals("10.1234/x", paper.getId());
        assertEquals("A quantum& study", paper.getTitle());
        assertEquals("Ada Lovelace, CERN Team, Solo", paper.getCreator());
        assertEquals("Sci-Hub · 2020", paper.getDetail());
        assertEquals("https://sci.bban.top/pdf/10.1234/x.pdf", paper.getDownloadUrl());
        assertEquals("pdf", paper.getExtension());
        Work untitled = Crossref.doiPaper(CatalogMetadataTest.input("{\"message\":{\"issued\":{\"date-parts\":[[null]]}}}"), "10.1/y", "u").get(0);
        assertEquals("10.1/y", untitled.getTitle());
        assertEquals("Sci-Hub", untitled.getDetail());

        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            items.append(",{\"DOI\":\"10.1234/item(").append(i).append(")\",\"title\":[\"Item ").append(i)
                    .append("\"],\"issued\":{\"date-parts\":[[1999]]}}");
        }
        String search = "{\"message\":{\"items\":[{\"DOI\":\"\",\"title\":[\"No DOI\"]},{\"DOI\":\"10.1234/untitled\",\"title\":[]}"
                + items + "]}}";
        List<Work> found = Crossref.sciHubPapers(CatalogMetadataTest.input(search));
        assertEquals(8, found.size());
        assertEquals("Item 0", found.get(0).getTitle());
        assertEquals("Sci-Hub · 1999", found.get(0).getDetail());
        assertEquals("https://sci.bban.top/pdf/10.1234/item%280%29.pdf", found.get(0).getDownloadUrl());
        assertEquals("10.1234/item(7)", found.get(7).getId());
    }

    @Test public void sciHubAndCrossrefUrlsEncodeEveryDoiSegment() {
        String doi = "10.1002/(SICI)1097-4636(199706)35:4<x>;2-B?a&b";
        assertEquals("https://sci.bban.top/pdf/10.1002/%28SICI%291097-4636%28199706%2935%3A4%3Cx%3E%3B2-B%3Fa%26b.pdf",
                Mirrors.sciHubPdf(doi).toString());
        assertEquals("https://api.crossref.org/works/10.1002/%28SICI%291097-4636%28199706%2935%3A4%3Cx%3E%3B2-B%3Fa%26b",
                Crossref.doiUrl(doi).toString());
        assertEquals("https://api.crossref.org/works?query.bibliographic=S%C3%A3o+%26+C%2B%2B&rows=8&select=DOI,title,author,issued,publisher",
                Crossref.searchUrl("São & C++").toString());
        assertEquals("https://libgen.li/index.php?req=S%C3%A3o+%26+C%2B%2B&res=25",
                Mirrors.libgenSearch("https://libgen.li", "São & C++").toString());
        assertEquals("10.1234/abc", CatalogUrls.doi("https://doi.org/10.1234/abc.;,"));
        assertThrows(IllegalArgumentException.class, () -> Mirrors.sciHubPdf("10.1234//x"));
    }

    @Test public void newProviderOriginsAreExactHosts() {
        for (String host : new String[] {"libgen.li", "LIBGEN.BZ", "libgen.vg"}) {
            assertTrue(host, CatalogUrls.allowedRedirect(URI.create("https://" + host + "/index.php"), Mirrors.LIBGEN));
        }
        for (String host : new String[] {"sci.bban.top", "sci-hub.ren", "sci-hub.se", "sci-hub.st", "Sci-Hub.RU"}) {
            assertTrue(host, CatalogUrls.allowedRedirect(URI.create("https://" + host + "/pdf/x"), Mirrors.SCI_HUB));
        }
        assertTrue(CatalogUrls.allowedRedirect(URI.create("https://api.crossref.org/works"), Crossref.SOURCE));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("http://libgen.li/x"), Mirrors.LIBGEN));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://libgen.is/x"), Mirrors.LIBGEN));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://mirror.libgen.li/x"), Mirrors.LIBGEN));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://sci-hub.ru.example/x"), Mirrors.SCI_HUB));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://sci-hub.se/x"), Crossref.SOURCE));
        assertFalse(CatalogUrls.allowedRedirect(URI.create("https://crossref.org/works"), Crossref.SOURCE));
        assertTrue(CatalogUrls.isDownloadUrl("https://cdn3.booksdl.lc/get.php?md5=x&key=y", "epub"));
        assertTrue(CatalogUrls.isDownloadUrl("https://sci.bban.top/pdf/10.1234/x.pdf", "pdf"));
        for (String url : new String[] {"http://cdn3.booksdl.lc/a", "https://cdn3.booksdl.lc", "https://u:p@cdn3.booksdl.lc/a", "file:///sdcard/a"}) {
            assertFalse(url, CatalogUrls.isDownloadUrl(url, "epub"));
        }
        assertFalse(CatalogUrls.isDownloadUrl("https://cdn3.booksdl.lc/a", "cbr"));
    }

    @Test public void libgenDownloadsAreKnownMirrorGetPhpWithMd5() {
        String md5 = "0123456789abcdef0123456789ABCDEF";
        assertTrue(Mirrors.isLibgenDownload("https://libgen.li/get.php?md5=" + md5));
        assertTrue(Mirrors.isLibgenDownload("https://LIBGEN.VG/get.php?key=x&md5=" + md5));
        for (String url : new String[] {"http://libgen.li/get.php?md5=" + md5, "https://libgen.is/get.php?md5=" + md5,
                "https://libgen.li/ads.php?md5=" + md5, "https://libgen.li/get.php?md5=" + md5.substring(1),
                "https://libgen.li/get.php?md5=" + md5 + "0", "https://u@libgen.li/get.php?md5=" + md5,
                "https://libgen.li:8443/get.php?md5=" + md5, "https://libgen.li/get.php", "not a url", null}) {
            assertFalse(String.valueOf(url), Mirrors.isLibgenDownload(url));
        }
    }
}
