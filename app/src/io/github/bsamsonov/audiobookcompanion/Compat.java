package io.github.bsamsonov.audiobookcompanion;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;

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
}
