package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import io.github.bsamsonov.listenreadkit.ui.Ui;

final class SpeechModelDialog implements Application.ActivityLifecycleCallbacks {
    private final Activity activity;
    private final SpeechModel model;
    private final AlertDialog dialog;
    private final LinearLayout box;
    private final ProgressBar progress;
    private final Runnable listener = this::refresh;
    private boolean showingInstalled;

    static void show(Activity a) {
        if (a.isFinishing() || a.isDestroyed() || !SpeechModel.supported(a)) return;
        new SpeechModelDialog(a).show();
    }

    private SpeechModelDialog(Activity a) {
        activity = a;
        model = SpeechModel.get(a);
        showingInstalled = model.installed();
        box = new LinearLayout(a);
        box.setPadding(Ui.dp(a, 24), 0, Ui.dp(a, 24), 0);
        progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        box.addView(progress, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dialog = new AlertDialog.Builder(a).setTitle(R.string.speech_model)
                .setMessage(R.string.speech_about).setView(box)
                .setPositiveButton(R.string.speech_download, null)
                .setNegativeButton(android.R.string.cancel, (d, which) -> {
                    if (model.downloading()) model.cancel();
                }).create();
    }

    private void show() {
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> detach());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (model.installed()) {
                model.delete();
                dialog.dismiss();
            } else {
                model.download();
            }
        });
        activity.registerActivityLifecycleCallbacks(this);
        model.addListener(listener);
        refresh();
    }

    private void refresh() {
        if (activity.isFinishing() || activity.isDestroyed() || (model.installed() && !showingInstalled)) {
            dialog.dismiss();
            return;
        }
        showingInstalled = model.installed();
        boolean downloading = model.downloading();
        box.setVisibility(downloading ? View.VISIBLE : View.GONE);
        progress.setProgress(model.percent());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(downloading ? View.GONE : View.VISIBLE);
        if (showingInstalled) {
            dialog.setMessage(activity.getText(R.string.speech_delete_question));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(R.string.speech_delete);
        } else if (downloading) {
            dialog.setMessage(activity.getString(R.string.speech_downloading, model.percent()));
        } else {
            boolean failed = !model.error().isEmpty();
            dialog.setMessage(failed ? model.error() : activity.getText(R.string.speech_about));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(failed ? R.string.speech_retry : R.string.speech_download);
        }
    }

    private void detach() {
        model.removeListener(listener);
        activity.unregisterActivityLifecycleCallbacks(this);
    }

    @Override public void onActivityDestroyed(Activity a) {
        if (a != activity) return;
        detach();
        dialog.dismiss();
    }

    @Override public void onActivityCreated(Activity a, Bundle state) {}
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivityResumed(Activity a) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivityStopped(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
}
