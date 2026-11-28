package com.minervaapk.download;

import java.text.Normalizer;

final class DownloadNames {
    // FAT and common Android filesystems limit a component to 255 bytes. Leave
    // headroom for system-added collision suffixes; count UTF-8, not Java chars.
    private static final int MAX_BYTES = 200;
    private DownloadNames() {}

    static String filename(String title, String extension) {
        if (!("epub".equals(extension) || "pdf".equals(extension))) throw new IllegalArgumentException("Unsupported file type.");
        if (title == null) throw new IllegalArgumentException("Missing title.");
        String source = Normalizer.normalize(title, Normalizer.Form.NFKC);
        int limit = MAX_BYTES - extension.length() - 1;
        StringBuilder stem = new StringBuilder(Math.min(source.length(), limit));
        int bytes = 0;
        boolean space = false;
        for (int i = 0; i < source.length();) {
            int cp = source.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.isISOControl(cp)
                    || Character.getType(cp) == Character.FORMAT || Character.getType(cp) == Character.SURROGATE
                    || "/\\:*?\"<>|%#".indexOf(cp) >= 0) {
                space = stem.length() != 0;
                continue;
            }
            if (cp == '.' && (stem.length() == 0 || stem.charAt(stem.length() - 1) == '.')) continue;
            int width = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytes + (space ? 1 : 0) + width > limit) break;
            if (space) { stem.append(' '); bytes++; }
            stem.appendCodePoint(cp);
            bytes += width;
            space = false;
        }
        int end = stem.length();
        while (end > 0 && (stem.charAt(end - 1) == '.' || stem.charAt(end - 1) == ' ')) end--;
        stem.setLength(end);
        if (stem.length() == 0) throw new IllegalArgumentException("This title cannot be used as a filename.");
        return stem.append('.').append(extension).toString();
    }
}
