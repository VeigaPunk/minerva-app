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
        assertEquals("/graph/v1/paper/DOI:10.1234%2FA%2BB%3FC%23D", s2.getRawPath());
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
