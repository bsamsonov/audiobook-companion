package io.github.bsamsonov.audiobookcompanion;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * Everything that is newer than Android 10 (minSdk), each behind its version check. {@code ./build.sh api29} lets only this
 * class refer to newer APIs.
 */
final class Compat {
    private Compat() {}

    /** True where notifications need a permission (Android 13) and it is not there. */
    static boolean notificationsMissing(Context c) {
        return Build.VERSION.SDK_INT >= 33
                && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
    }

    static void requestNotifications(Activity a, int request) {
        if (Build.VERSION.SDK_INT >= 33) a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, request);
    }

    /** A receiver of system broadcasts; other apps must not reach it. */
    static void registerOwnReceiver(Context c, BroadcastReceiver receiver, IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else c.registerReceiver(receiver, filter);
    }

    /**
     * Takes the back gesture from the system until {@link #releaseBack}; the result goes there. Before Android 13 there is
     * nothing to take: {@code onBackPressed} is called.
     */
    static Object catchBack(Activity a, Runnable action) {
        if (Build.VERSION.SDK_INT < 33) return null;
        OnBackInvokedCallback callback = action::run;
        a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        return callback;
    }

    static void releaseBack(Activity a, Object caught) {
        if (Build.VERSION.SDK_INT >= 33 && caught != null) {
            a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) caught);
        }
    }
}
