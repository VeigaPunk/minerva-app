package com.minervaapk.download;

import com.minervaapk.data.LibgenResolver;
import com.minervaapk.data.Mirrors;

import java.io.IOException;

/** LibGen get.php links must be resolved to their keyed file URL before Download Manager can fetch them. */
final class DownloadLinks {
    private final LibgenResolver resolver = new LibgenResolver();

    boolean needsResolving(String url) { return Mirrors.isLibgenDownload(url); }

    /** Blocks on the network; call it off the main thread. */
    String resolve(String url) throws IOException { return resolver.resolve(url); }
}
