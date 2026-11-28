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
        this.id = id;
        this.title = title;
        this.creator = creator;
        this.detail = detail;
        this.downloadUrl = downloadUrl;
        this.extension = extension;
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getCreator() { return creator; }
    public String getDetail() { return detail; }
    public String getDownloadUrl() { return downloadUrl; }
    public String getExtension() { return extension; }
}
