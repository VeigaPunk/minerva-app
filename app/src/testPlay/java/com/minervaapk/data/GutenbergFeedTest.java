package com.minervaapk.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Fixtures are trimmed copies of gutenberg.org's OPDS search and book feeds (2026-12-08). */
public class GutenbergFeedTest {
    static String fixture(String name) throws IOException {
        try (InputStream in = GutenbergFeedTest.class.getResourceAsStream("/gutenberg/" + name)) {
            assertNotNull("missing fixture " + name, in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Work entry(String id) {
        return new Work(id, "Moby Dick; Or, The Whale", "Herman Melville", "Project Gutenberg",
                GutenbergFeed.book(id).toASCIIString(), null);
    }

    private static List<Work> download(Work entry, String feed) throws Exception {
        return GutenbergFeed.download(entry, CatalogMetadataTest.input(feed));
    }

    @Test public void searchEntriesAreBooksAwaitingTheirOwnFeed() throws Exception {
        List<Work> entries = GutenbergFeed.read(CatalogMetadataTest.input(fixture("search-moby-dick.opds")));
        List<String> ids = new ArrayList<>();
        for (Work entry : entries) ids.add(entry.getId());
        assertEquals(Arrays.asList("2701", "28794", "15", "2489", "9147", "60547"), ids);
        assertEquals("https://www.gutenberg.org/ebooks/28794.opds", entries.get(1).getDownloadUrl());
        assertNull("no file is chosen from the search feed", entries.get(1).getExtension());
    }

    @Test public void textBookDownloadsItsEpub3WithImages() throws Exception {
        Work entry = entry("2701");
        List<Work> works = download(entry, fixture("book-2701.opds"));
        assertEquals(1, works.size());
        Work book = works.get(0);
        assertEquals("https://www.gutenberg.org/ebooks/2701.epub3.images", book.getDownloadUrl());
        assertEquals("epub", book.getExtension());
        assertEquals("2701", book.getId());
        assertEquals(entry.getTitle(), book.getTitle());
        assertEquals(entry.getCreator(), book.getCreator());
        assertEquals("Project Gutenberg", book.getDetail());
    }

    @Test public void audiobookWithoutEpubOrPdfIsDropped() throws Exception {
        assertEquals(Collections.emptyList(), download(entry("28794"), fixture("book-28794.opds")));
    }

    @Test public void pdfOnlyBookFallsBackToItsPdf() throws Exception {
        List<Work> works = download(entry("17204"), fixture("book-17204.opds"));
        assertEquals(1, works.size());
        assertEquals("https://www.gutenberg.org/files/17204/17204-pdf.pdf", works.get(0).getDownloadUrl());
        assertEquals("pdf", works.get(0).getExtension());
    }

    @Test public void anyEpubBeatsPdfAndForeignOrNavigationLinksAreIgnored() throws Exception {
        String acquisition = "http://opds-spec.org/acquisition";
        String feed = "<feed xmlns='http://www.w3.org/2005/Atom'>"
                + "<link rel='" + acquisition + "' type='application/epub+zip' href='https://www.gutenberg.org/feed-level.epub3.images'/>"
                + "<entry><link rel='" + acquisition + "' type='application/pdf' href='https://www.gutenberg.org/files/9/9.pdf'/>"
                + "<link rel='" + acquisition + "' type='application/epub+zip' href='https://evil.example/9.epub3.images'/>"
                + "<link rel='related' type='application/epub+zip' href='https://www.gutenberg.org/ebooks/10.epub3.images'/>"
                + "<link rel='" + acquisition + "' type='application/epub+zip' href='/relative/9.epub.noimages'/>"
                + "<link rel='" + acquisition + "' type='application/epub+zip' href='http://www.gutenberg.org/ebooks/9.epub.noimages'/>"
                + "</entry></feed>";
        List<Work> works = download(entry("9"), feed);
        assertEquals(1, works.size());
        assertEquals("https://www.gutenberg.org/ebooks/9.epub.noimages", works.get(0).getDownloadUrl());
        assertEquals("epub", works.get(0).getExtension());
    }

    @Test(expected = org.xmlpull.v1.XmlPullParserException.class)
    public void notAFeedIsAnError() throws Exception {
        download(entry("9"), "<html xmlns='http://www.w3.org/1999/xhtml'/>");
    }
}
