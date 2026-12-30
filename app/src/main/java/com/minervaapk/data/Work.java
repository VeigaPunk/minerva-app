package com.minervaapk.data;

public final class Work {
    private final String id;
    private final String title;
    private final String creator;
    private final String detail;
    private final String downloadUrl;
    private final String extension;

    public Work(String id, String title, String creator, String detail,
                String downloadUrl, String extension) {
        this.id = cap(id, 4096);
        this.title = cap(title, 500);
        this.creator = cap(creator, 1000);
        this.detail = cap(detail, 64);
        this.downloadUrl = cap(downloadUrl, 4096);
        this.extension = cap(extension, 16);
    }

    /** Keeps result metadata small enough for saved instance state bundles. */
    private static String cap(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getCreator() { return creator; }
    public String getDetail() { return detail; }
    public String getDownloadUrl() { return downloadUrl; }
    public String getExtension() { return extension; }
}
