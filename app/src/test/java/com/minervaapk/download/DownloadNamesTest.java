package com.minervaapk.download;

import static org.junit.Assert.*;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class DownloadNamesTest {
    @Test public void titleIsANameNotAPath() {
        String filename = DownloadNames.filename(" ../\\..／ 100%2f  Résumé\u202e 物語\n\t✨  ", "epub");
        assertEquals("100 2f Résumé 物語 ✨.epub", filename);
        assertFalse(filename.contains(".."));
        assertFalse(filename.contains("/"));
        assertFalse(filename.contains("\\"));
        assertThrows(IllegalArgumentException.class, () -> DownloadNames.filename("../..", "pdf"));
        assertThrows(IllegalArgumentException.class, () -> DownloadNames.filename("OK", "../bad"));
    }

    @Test public void unicodeNamesStayWithinFilesystemByteLimit() {
        String filename = DownloadNames.filename("𠜎".repeat(100), "pdf");
        assertTrue(filename.endsWith(".pdf"));
        assertTrue(filename.getBytes(StandardCharsets.UTF_8).length <= 200);
        assertEquals("𠜎".repeat(49) + ".pdf", filename);
    }
}
