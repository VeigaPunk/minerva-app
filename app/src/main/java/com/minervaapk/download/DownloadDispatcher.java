package com.minervaapk.download;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;

import com.minervaapk.data.CatalogUrls;
import com.minervaapk.data.Work;

public final class DownloadDispatcher {
    private final DownloadManager manager;

    public DownloadDispatcher(Context context) {
        manager = context.getSystemService(DownloadManager.class);
    }

    public long enqueue(Work work) {
        if (manager == null) throw new IllegalStateException("Android's download service is unavailable.");
        String extension = work.getExtension();
        String filename = DownloadNames.filename(work.getTitle(), extension);
        if (!CatalogUrls.isDownloadUrl(work.getDownloadUrl(), extension)) throw new IllegalArgumentException("Invalid download URL.");
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(work.getDownloadUrl()))
                .setTitle(filename)
                .setDescription("Downloading with Minerva APK")
                .setMimeType("epub".equals(extension) ? "application/epub+zip" : "application/pdf")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
        // The unmodified Android network policy allows all network types.
        return manager.enqueue(request);
    }
}
