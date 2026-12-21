package com.minervaapk;

import android.graphics.Insets;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;

import java.util.function.IntConsumer;

/** Draws a screen behind the system bars and reports the space they and the keyboard cover. */
final class EdgeToEdge {
    private EdgeToEdge() {}

    /**
     * Pads {@code root} on the left, top and right. The bottom inset goes to {@code onBottomInset}, so
     * scrolling content can pass beneath the navigation bar and keyboard instead of stopping short.
     */
    static void install(Window window, View root, IntConsumer onBottomInset) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // No-op on API 35+, where edge-to-edge is already enforced for targetSdk 35+.
            window.setDecorFitsSystemWindows(false);
        } else {
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets covered = covered(insets);
            view.setPadding(covered.left, covered.top, covered.right, 0);
            onBottomInset.accept(covered.bottom);
            return insets;
        });
    }

    private static Insets covered(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            return Insets.of(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
        }
        // API 29: with adjustResize, the system window inset already includes the keyboard.
        int left = insets.getSystemWindowInsetLeft();
        int top = insets.getSystemWindowInsetTop();
        int right = insets.getSystemWindowInsetRight();
        DisplayCutout cutout = insets.getDisplayCutout();
        if (cutout != null) {
            left = Math.max(left, cutout.getSafeInsetLeft());
            top = Math.max(top, cutout.getSafeInsetTop());
            right = Math.max(right, cutout.getSafeInsetRight());
        }
        return Insets.of(left, top, right, insets.getSystemWindowInsetBottom());
    }
}
