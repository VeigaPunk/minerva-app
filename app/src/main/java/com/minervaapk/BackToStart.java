package com.minervaapk;

import android.app.Activity;
import android.os.Build;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * Sends Back to {@code action} while enabled. Android 13+ learns about it ahead of the gesture, so the
 * system's own back-to-home animation still plays when it is disabled.
 */
final class BackToStart {
    private final Activity activity;
    private final Runnable action;
    private boolean enabled;
    /** An OnBackInvokedCallback; typed loosely because the class does not exist before Android 13. */
    private Object registered;

    BackToStart(Activity activity, Runnable action) {
        this.activity = activity;
        this.action = action;
    }

    void setEnabled(boolean enabled) {
        if (this.enabled == enabled) return;
        this.enabled = enabled;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher();
        if (enabled) {
            OnBackInvokedCallback callback = action::run;
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            registered = callback;
        } else {
            dispatcher.unregisterOnBackInvokedCallback((OnBackInvokedCallback) registered);
            registered = null;
        }
    }

    /** For {@link Activity#onBackPressed} on Android 12 and older; false when Back should leave the app. */
    boolean handleBackPressed() {
        if (!enabled) return false;
        action.run();
        return true;
    }
}
