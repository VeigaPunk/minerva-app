package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.net.URI;
import java.util.List;

public class GutendexTest {
    @Test public void searchKeepsLiteralPunctuationAndUnicode() {
        assertEquals("https://gutendex.com/books?search=S%C3%A3o+%26+C%2B%2B&copyright=false&mime_type=application%2Fepub%2Bzip",
                Gutendex.search("São & C++").toString());
    }

    @Test public void downloadsStayOnGutenbergHosts() {
        assertTrue(CatalogUrls.allowedRedirect(URI.create("https://www.gutenberg.org/a"), Gutendex.SOURCE));
        assertNull(CatalogUrls.catalogDownload("http://gutenberg.org.evil.example/a", Gutendex.SOURCE));
    }

    @Test public void booksRequirePublicDomainEpubAndDisplayPlainMetadata() throws Exception {
        String good = "{\"id\":7,\"copyright\":false,\"title\":\"  \u00a0Test\\nbook  \",\"authors\":[{\"name\":\"A\\t B\"},{\"name\":\"C\"}],"
                + "\"formats\":{\"application/epub+zip\":\"http://www.gutenberg.org/ebooks/7.epub3.images\"}}";
        List<Work> works = Gutendex.books(CatalogMetadataTest.input("{\"results\":[" + good + "," + good.replace("false", "true") + ","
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
}
