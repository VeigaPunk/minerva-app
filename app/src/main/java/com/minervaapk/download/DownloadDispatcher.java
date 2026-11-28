package com.minervaapk.download;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;

import com.minervaapk.data.CatalogUrls;
import com.minervaapk.data.LibgenResolver;
import com.minervaapk.data.Work;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class DownloadDispatcher {
    /** Receives the DownloadManager id, or -1 when the download could not be started. */
    public interface Callback { void onResult(long downloadId); }

    private final DownloadManager manager;
    private final LibgenResolver resolver = new LibgenResolver();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Minerva download");
        thread.setDaemon(true);
        return thread;
    });

    public DownloadDispatcher(Context context) {
        manager = context.getSystemService(DownloadManager.class);
    }

    /** LibGen links are resolved to their keyed file URL off the caller's thread; other works enqueue immediately. */
    public void enqueue(Work work, Callback callback) {
        if (!CatalogUrls.isLibgenDownload(work.getDownloadUrl())) {
            callback.onResult(tryEnqueue(work, work.getDownloadUrl()));
            return;
        }
        try {
            executor.execute(() -> {
                long id;
                try {
                    id = tryEnqueue(work, resolver.resolve(work.getDownloadUrl()));
                } catch (IOException | RuntimeException failure) {
                    id = -1;
                }
                callback.onResult(id);
            });
        } catch (RejectedExecutionException closed) {
            callback.onResult(-1);
        }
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
                .setMimeType("epub".equals(extension) ? "application/epub+zip" : "application/pdf")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
        // The unmodified Android network policy allows all network types.
        return manager.enqueue(request);
    }

    public void close() {
        executor.shutdownNow();
    }
}
