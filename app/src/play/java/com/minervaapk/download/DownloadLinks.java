package com.minervaapk.download;

import java.io.IOException;

/** Every Play catalog result already carries a direct file URL. */
final class DownloadLinks {
    boolean needsResolving(String url) { return false; }

    String resolve(String url) throws IOException { return url; }
}
