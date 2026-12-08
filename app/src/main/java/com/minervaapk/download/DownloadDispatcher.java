package com.minervaapk.download;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;

import com.minervaapk.data.CatalogUrls;
import com.minervaapk.data.PdfProbe;
import com.minervaapk.data.Work;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class DownloadDispatcher {
    /** Receives the DownloadManager id, or -1 when the download could not be started. */
    public interface Callback { void onResult(long downloadId); }

    private final DownloadManager manager;
    private final DownloadLinks links = new DownloadLinks();
    private final PdfProbe pdfs = new PdfProbe();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Minerva download");
        thread.setDaemon(true);
        return thread;
    });

    public DownloadDispatcher(Context context) {
        manager = context.getSystemService(DownloadManager.class);
    }

    /**
     * Links that need resolving are resolved to their file URL, and PDF links are checked to serve a PDF,
     * off the caller's thread; other works enqueue immediately.
     */
    public void enqueue(Work work, Callback callback) {
        boolean pdf = "pdf".equals(work.getExtension());
        if (!pdf && !links.needsResolving(work.getDownloadUrl())) {
            callback.onResult(tryEnqueue(work, work.getDownloadUrl()));
            return;
        }
        try {
            executor.execute(() -> {
                long id;
                try {
                    String url = links.resolve(work.getDownloadUrl());
                    // A landing page saved as .pdf looks like a broken download; refuse it instead.
                    id = pdf && !pdfs.isPdf(url) ? -1 : tryEnqueue(work, url);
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
