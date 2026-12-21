package com.minervaapk.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.Map;

public final class DownloadStatesTest {
    private static final String BOOK = "https://example.org/a.epub";
    private static final String PAPER = "https://example.org/b.pdf";
    private final DownloadStates states = new DownloadStates();

    private void running(String url, long id) {
        assertTrue(states.prepare(url));
        states.started(url, id);
    }

    @Test public void aDownloadRunsFromPreparingToDone() {
        assertEquals(DownloadState.NONE, states.get(BOOK));
        assertTrue(states.prepare(BOOK));
        assertEquals(DownloadState.PREPARING, states.get(BOOK));
        states.started(BOOK, 7);
        assertEquals(DownloadState.RUNNING, states.get(BOOK));
        assertFalse(states.update(Map.of(7L, DownloadState.DONE)));
        assertEquals(DownloadState.DONE, states.get(BOOK));
        assertEquals(7, states.id(BOOK));
        assertEquals(DownloadState.NONE, states.get(PAPER));
    }

    @Test public void aSecondTapDoesNotDownloadTwice() {
        assertTrue(states.prepare(BOOK));
        assertFalse(states.prepare(BOOK));
        states.started(BOOK, 7);
        assertFalse(states.prepare(BOOK));
    }

    @Test public void aDownloadThatCannotStartIsOfferedAgain() {
        assertTrue(states.prepare(BOOK));
        states.started(BOOK, -1);
        assertEquals(DownloadState.NONE, states.get(BOOK));
        assertTrue(states.prepare(BOOK));
    }

    @Test public void aFailureIsReportedOnceAndCanBeRetried() {
        running(BOOK, 7);
        assertTrue(states.update(Map.of(7L, DownloadState.FAILED)));
        assertFalse(states.update(Map.of(7L, DownloadState.FAILED)));
        assertEquals(DownloadState.FAILED, states.get(BOOK));
        assertTrue(states.prepare(BOOK));
    }

    @Test public void aCancelledOrDeletedDownloadIsForgottenWithoutAFailure() {
        running(BOOK, 7);
        running(PAPER, 8);
        assertFalse(states.update(Map.of(8L, DownloadState.RUNNING)));
        assertEquals(DownloadState.NONE, states.get(BOOK));
        assertEquals(DownloadState.RUNNING, states.get(PAPER));
    }

    @Test public void anUpdateLeavesADownloadStillBeingPreparedAlone() {
        assertTrue(states.prepare(BOOK));
        assertFalse(states.update(Collections.emptyMap()));
        assertEquals(DownloadState.PREPARING, states.get(BOOK));
    }

    @Test public void savedDownloadsAreFoundAgain() {
        running(BOOK, 7);
        assertTrue(states.prepare(PAPER));
        assertEquals(Map.of(BOOK, 7L), states.ids());

        DownloadStates restored = new DownloadStates();
        states.ids().forEach(restored::restore);
        restored.update(Map.of(7L, DownloadState.DONE));
        assertEquals(DownloadState.DONE, restored.get(BOOK));
    }
}
