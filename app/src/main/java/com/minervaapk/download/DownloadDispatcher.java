package com.minervaapk.download;

import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import com.minervaapk.data.CatalogUrls;
import com.minervaapk.data.PdfProbe;
import com.minervaapk.data.Work;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;

/**
 * Hands works to Android's Download Manager and follows them until they can be opened. Survives a
 * rotation with its screen. Call it from the main thread, which is also where it reports back.
 */
public final class DownloadDispatcher {
    public enum Event { STARTED, NOT_STARTED, UNAVAILABLE, FAILED, CHANGED }

    /** Some download changed state; ask {@link #stateOf} for the new one. */
    public interface Listener { void onDownloadEvent(Event event); }

    private static final String KEY_URLS = "urls";
    private static final String KEY_IDS = "ids";
    private static final String PREFS_DOWNLOADS = "minerva.downloads";
    private static final String KEY_SAVED_IDS = "saved_ids";
    private static final long PREPARE_BUDGET_MS = 45_000L;

    private final Context context;
    private final DownloadManager manager;
    private final SharedPreferences prefs;
    private final DownloadStates states = new DownloadStates();
    private final DownloadLinks links = new DownloadLinks();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(3, task -> {
        Thread thread = new Thread(task, "Minerva download");
        thread.setDaemon(true);
        return thread;
    });
    /** Preparations in flight, by result link; guarded by the map itself. */
    private final Map<String, PrepTask> preparing = new HashMap<>();
    private final BroadcastReceiver finished = new BroadcastReceiver() {
        @Override
        public void onReceive(Context receiverContext, Intent intent) { refresh(); }
    };

    /** The screen on show; null between two screens and after {@link #close}. */
    private Listener listener;

    @SuppressLint("UnspecifiedRegisterReceiverFlag") // the flag exists, and is required, from Android 13
    public DownloadDispatcher(Context applicationContext) {
        context = applicationContext;
        manager = context.getSystemService(DownloadManager.class);
        prefs = context.getSharedPreferences(PREFS_DOWNLOADS, Context.MODE_PRIVATE);
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        // Download Manager is another app, so the receiver must be exported. It trusts nothing in the
        // broadcast: any sender can only make Minerva look up its own downloads again.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(finished, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(finished, filter);
        }
        loadSavedIds();
        refresh();
        persist();
    }

    /** Only URL-to-id pairs are kept between launches, never searches or result lists. */
    private void loadSavedIds() {
        Set<String> saved;
        try {
            saved = prefs.getStringSet(KEY_SAVED_IDS, Collections.emptySet());
        } catch (RuntimeException corrupt) {
            return;
        }
        for (String entry : saved) {
            int colon = entry.indexOf(':');
            if (colon <= 0 || colon == entry.length() - 1) continue;
            try {
                long id = Long.parseLong(entry.substring(0, colon));
                states.restore(entry.substring(colon + 1), id);
            } catch (NumberFormatException ignored) {
                // Skip an entry that could not be ours.
            }
        }
    }

    private void persist() {
        Set<String> entries = new HashSet<>();
        for (Map.Entry<String, Long> entry : states.ids().entrySet()) {
            entries.add(entry.getValue() + ":" + entry.getKey());
        }
        prefs.edit().putStringSet(KEY_SAVED_IDS, entries).apply();
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public DownloadState stateOf(Work work) { return states.get(work.getDownloadUrl()); }

    /**
     * Links that need resolving are resolved to their file URL, and PDF links are checked to serve a PDF,
     * off the main thread; other works enqueue immediately. Tapping again while PREPARING cancels the
     * preparation (and disconnects its open sockets); a work already downloading is left alone.
     */
    public void enqueue(Work work) {
        String url = work.getDownloadUrl();
        PrepTask running;
        synchronized (preparing) { running = preparing.get(url); }
        if (running != null) {
            cancelPreparation(running);
            return;
        }
        if (!states.prepare(url)) return;
        report(Event.CHANGED);
        boolean pdf = "pdf".equals(work.getExtension());
        if (!pdf && !links.needsResolving(url)) {
            deliver(work, tryEnqueue(work, url), Event.NOT_STARTED);
            return;
        }
        PrepTask task = new PrepTask(work, url);
        synchronized (preparing) { preparing.put(url, task); }
        main.postDelayed(task.timeout, PREPARE_BUDGET_MS);
        try {
            task.future = executor.submit(() -> runPreparation(task, work, pdf));
        } catch (RejectedExecutionException closed) {
            main.removeCallbacks(task.timeout);
            synchronized (preparing) { preparing.remove(url, task); }
            deliver(work, -1, Event.NOT_STARTED);
        }
    }

    private void runPreparation(PrepTask task, Work work, boolean pdf) {
        task.started = true;
        long id = -1;
        Event failure = Event.NOT_STARTED;
        try {
            if (task.cancelled || Thread.currentThread().isInterrupted()
                    || System.currentTimeMillis() >= task.deadline) throw new InterruptedIOException();
            String url = links.resolve(task.url);
            if (task.cancelled || System.currentTimeMillis() >= task.deadline) throw new InterruptedIOException();
            // A landing page saved as .pdf looks like a broken download; refuse it instead.
            if (pdf) {
                PdfProbe.Result probe = new PdfProbe(task).probe(url, task.deadline);
                if (probe == PdfProbe.Result.UNAVAILABLE) failure = Event.UNAVAILABLE;
                else if (probe == PdfProbe.Result.PDF && !task.cancelled) id = tryEnqueue(work, url);
            } else {
                id = tryEnqueue(work, url);
            }
        } catch (IOException failed) {
            id = -1;
            // Budget expiry is a connection failure, not Download Manager's.
            if (!task.cancelled && System.currentTimeMillis() >= task.deadline) failure = Event.UNAVAILABLE;
        } catch (RuntimeException failed) {
            id = -1;
        }
        // Cancellation can race manager.enqueue(); do not leave an untracked download running.
        if (id >= 0 && (task.cancelled || Thread.currentThread().isInterrupted())) {
            try { manager.remove(id); } catch (RuntimeException ignored) { }
            id = -1;
        }
        long result = id;
        Event why = failure;
        main.post(() -> finishPreparation(task, work, result, why));
    }

    private void finishPreparation(PrepTask task, Work work, long downloadId, Event failure) {
        synchronized (preparing) {
            // A cancelled task (or a newer one for the same link) must not overwrite the current state.
            if (preparing.get(task.url) != task) return;
            preparing.remove(task.url);
        }
        main.removeCallbacks(task.timeout);
        task.connections.clear();
        deliver(work, downloadId, failure);
    }

    /** Runs on the main thread at the budget: drops queued work and cuts sockets still open on a worker. */
    private void expirePreparation(PrepTask task) {
        synchronized (preparing) {
            if (preparing.get(task.url) != task) return;
        }
        task.disconnectAll();
        if (!task.started) {
            task.cancelled = true;
            if (task.future != null) task.future.cancel(false);
            finishPreparation(task, task.work, -1, Event.UNAVAILABLE);
        }
    }

    private void cancelPreparation(PrepTask task) {
        task.cancelled = true;
        main.removeCallbacks(task.timeout);
        synchronized (preparing) { preparing.remove(task.url, task); }
        task.disconnectAll();
        if (task.future != null) task.future.cancel(true);
        states.started(task.url, -1);
        report(Event.CHANGED);
    }

    /** A single preparation's tracked connections, so cancelling closes the socket a thread is reading. */
    private final class PrepTask implements PdfProbe.Connections {
        final Work work;
        final String url;
        final long deadline = System.currentTimeMillis() + PREPARE_BUDGET_MS;
        final Set<HttpURLConnection> connections = Collections.synchronizedSet(new HashSet<>());
        final Runnable timeout = () -> expirePreparation(this);
        Future<?> future;
        volatile boolean cancelled;
        volatile boolean started;

        PrepTask(Work work, String url) { this.work = work; this.url = url; }

        @Override public HttpURLConnection open(URI uri) throws IOException {
            if (cancelled || Thread.currentThread().isInterrupted()
                    || System.currentTimeMillis() >= deadline) throw new InterruptedIOException();
            HttpURLConnection connection;
            try {
                connection = (HttpURLConnection) uri.toURL().openConnection();
            } catch (ClassCastException | IllegalArgumentException bad) {
                throw new IOException("Unsupported download URL.", bad);
            }
            connections.add(connection);
            if (cancelled) {
                connection.disconnect();
                throw new InterruptedIOException();
            }
            return connection;
        }

        @Override public void release(HttpURLConnection connection) {
            connections.remove(connection);
            connection.disconnect();
        }

        void disconnectAll() {
            List<HttpURLConnection> open;
            synchronized (connections) { open = new ArrayList<>(connections); }
            for (HttpURLConnection connection : open) {
                try { connection.disconnect(); } catch (RuntimeException ignored) { }
            }
        }
    }

    private void deliver(Work work, long downloadId, Event failure) {
        states.started(work.getDownloadUrl(), downloadId);
        persist();
        report(downloadId >= 0 ? Event.STARTED : failure);
    }

    private void report(Event event) {
        if (listener != null) listener.onDownloadEvent(event);
    }

    /** Asks Download Manager how the known downloads are doing. */
    public void refresh() {
        Collection<Long> known = states.ids().values();
        if (manager == null || known.isEmpty()) return;
        long[] ids = known.stream().mapToLong(Long::longValue).toArray();
        Map<Long, DownloadState> reported = new HashMap<>();
        try (Cursor rows = manager.query(new DownloadManager.Query().setFilterById(ids))) {
            if (rows == null) return;
            int id = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
            int status = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS);
            while (rows.moveToNext()) reported.put(rows.getLong(id), state(rows.getInt(status)));
        } catch (RuntimeException unavailable) {
            return; // Keep the last known states; the next refresh asks again.
        }
        boolean failed = states.update(reported);
        persist();
        report(failed ? Event.FAILED : Event.CHANGED);
    }

    private static DownloadState state(int status) {
        switch (status) {
            case DownloadManager.STATUS_SUCCESSFUL: return DownloadState.DONE;
            case DownloadManager.STATUS_FAILED: return DownloadState.FAILED;
            default: return DownloadState.RUNNING;
        }
    }

    /** An intent that opens a finished download, or null when the file is gone. */
    public Intent openIntent(Work work) {
        long id = states.id(work.getDownloadUrl());
        Uri file = null;
        if (manager != null && id >= 0) {
            try (ParcelFileDescriptor present = manager.openDownloadedFile(id)) {
                file = manager.getUriForDownloadedFile(id);
            } catch (IOException | RuntimeException missing) {
                // Deleted or moved since it finished.
            }
        }
        if (file == null) {
            states.forget(work.getDownloadUrl());
            persist();
            report(Event.CHANGED);
            return null;
        }
        return new Intent(Intent.ACTION_VIEW)
                .setDataAndType(file, mimeType(work.getExtension()))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /** The downloads worth finding again if Android ends the app in the background. */
    public Bundle save() {
        Map<String, Long> ids = states.ids();
        Bundle saved = new Bundle();
        saved.putStringArray(KEY_URLS, ids.keySet().toArray(new String[0]));
        saved.putLongArray(KEY_IDS, ids.values().stream().mapToLong(Long::longValue).toArray());
        return saved;
    }

    public void restore(Bundle saved) {
        String[] urls = saved == null ? null : saved.getStringArray(KEY_URLS);
        long[] ids = saved == null ? null : saved.getLongArray(KEY_IDS);
        if (urls == null || ids == null || urls.length != ids.length) return;
        for (int i = 0; i < urls.length; i++) states.restore(urls[i], ids[i]);
        refresh();
        persist();
    }

    private static String mimeType(String extension) {
        return "epub".equals(extension) ? "application/epub+zip" : "application/pdf";
    }

    private long tryEnqueue(Work work, String url) {
        try {
            return enqueue(work, url);
        } catch (RuntimeException failure) {
            // Bad file/URL, missing download service, unavailable shared storage, or a provider refusal.
            return -1;
        }
    }

    private long enqueue(Work work, String url) {
        if (manager == null) throw new IllegalStateException("Android's download service is unavailable.");
        String extension = work.getExtension();
        String filename = DownloadNames.filename(work.getTitle(), extension);
        if (!CatalogUrls.isDownloadUrl(url, extension)) throw new IllegalArgumentException("Invalid download URL.");
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url))
                .setTitle(filename)
                .setDescription("Downloading with Minerva APK")
                .setMimeType(mimeType(extension))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
        // The unmodified Android network policy allows all network types.
        return manager.enqueue(request);
    }

    /** Stops reporting and cancels unfinished preparations; downloads already asked for still start. */
    public void close() {
        listener = null;
        context.unregisterReceiver(finished);
        List<PrepTask> running;
        synchronized (preparing) {
            running = new ArrayList<>(preparing.values());
            preparing.clear();
        }
        for (PrepTask task : running) {
            task.cancelled = true;
            main.removeCallbacks(task.timeout);
            task.disconnectAll();
            if (task.future != null) task.future.cancel(true);
            states.started(task.url, -1);
        }
        executor.shutdownNow();
    }
}
