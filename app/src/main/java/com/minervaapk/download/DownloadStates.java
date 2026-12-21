package com.minervaapk.download;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** What became of each download asked for while Minerva is open, keyed by the result's link. Main thread only. */
final class DownloadStates {
    private static final class Entry {
        final long id;
        final DownloadState state;

        Entry(long id, DownloadState state) {
            this.id = id;
            this.state = state;
        }
    }

    private static final long NO_ID = -1;
    private final Map<String, Entry> entries = new HashMap<>();

    DownloadState get(String url) {
        Entry entry = entries.get(url);
        return entry == null ? DownloadState.NONE : entry.state;
    }

    /** The DownloadManager id, or -1 when there is none yet. */
    long id(String url) {
        Entry entry = entries.get(url);
        return entry == null ? NO_ID : entry.id;
    }

    /** False when this link is already on its way, so a second tap does not download it twice. */
    boolean prepare(String url) {
        DownloadState state = get(url);
        if (state == DownloadState.PREPARING || state == DownloadState.RUNNING) return false;
        entries.put(url, new Entry(NO_ID, DownloadState.PREPARING));
        return true;
    }

    /** A negative id means the download could not be started. */
    void started(String url, long id) {
        if (id < 0) entries.remove(url);
        else entries.put(url, new Entry(id, DownloadState.RUNNING));
    }

    void forget(String url) { entries.remove(url); }

    /** Every known download by link, in the form {@link #restore} takes back. */
    Map<String, Long> ids() {
        Map<String, Long> ids = new HashMap<>();
        for (Map.Entry<String, Entry> entry : entries.entrySet()) {
            DownloadState state = entry.getValue().state;
            if (state == DownloadState.RUNNING || state == DownloadState.DONE) {
                ids.put(entry.getKey(), entry.getValue().id);
            }
        }
        return ids;
    }

    void restore(String url, long id) {
        if (id >= 0) entries.put(url, new Entry(id, DownloadState.RUNNING));
    }

    /**
     * Takes over what Download Manager reports for {@link #ids}. A download it no longer lists was
     * cancelled or deleted, so its result goes back to offering a download.
     *
     * @return true when a download failed since the last call
     */
    boolean update(Map<Long, DownloadState> reported) {
        boolean failed = false;
        for (Iterator<Map.Entry<String, Entry>> all = entries.entrySet().iterator(); all.hasNext();) {
            Map.Entry<String, Entry> item = all.next();
            Entry entry = item.getValue();
            if (entry.state != DownloadState.RUNNING && entry.state != DownloadState.DONE) continue;
            DownloadState now = reported.get(entry.id);
            if (now == null) {
                all.remove();
            } else if (now != entry.state) {
                failed |= now == DownloadState.FAILED;
                item.setValue(new Entry(entry.id, now));
            }
        }
        return failed;
    }
}
