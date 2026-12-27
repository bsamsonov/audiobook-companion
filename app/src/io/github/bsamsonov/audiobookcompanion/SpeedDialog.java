package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.ui.Ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * A slider with the speed in its label; the speed changes while the thumb moves, so it is heard at once. Cancel (and Back,
 * and a tap outside) puts the old one back, OK keeps the new one. A paused book stays paused: the voice applies the speed
 * only while it plays and starts with it later.
 */
final class SpeedDialog {
    interface Voice {
        float speed();
        /** The last step of {@link PlaybackSpeed} it can do. */
        int speedSteps();
        /** Heard at once, not kept. */
        void previewSpeed(float speed);
        void setSpeed(float speed);
    }

    private final Activity activity;
    private AlertDialog speedDialog;
    /** The one it was opened for, also if another book comes meanwhile. */
    private Voice openedVoice;
    private Float speedBeforePreview;

    SpeedDialog(Activity activity) { this.activity = activity; }

    boolean isOpen() { return speedDialog != null; }

    /** Nothing if it is open already. */
    void show(Voice voice) {
        if (isOpen()) return;
        float old = voice.speed();
        speedBeforePreview = old;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));
        TextView label = new TextView(activity);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        SeekBar bar = new SeekBar(activity);
        bar.setMax(voice.speedSteps());
        bar.setProgress(PlaybackSpeed.stepOf(old));
        bar.setContentDescription(activity.getString(R.string.speed));
        label.setText(activity.getString(R.string.speed_value, PlaybackSpeed.text(PlaybackSpeed.speedOf(bar.getProgress()))));
        box.addView(label);
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));   // the whole row takes the touch
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int step, boolean fromUser) {
                float s = PlaybackSpeed.speedOf(step);
                label.setText(activity.getString(R.string.speed_value, PlaybackSpeed.text(s)));
                voice.previewSpeed(s);
            }

            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        Button minus = Ui.bigButton(activity, false);
        minus.setText("−");
        minus.setContentDescription(activity.getString(R.string.speed_slower));
        minus.setOnClickListener(v -> bar.setProgress(bar.getProgress() - 1));
        Button reset = Ui.bigButton(activity, false);
        reset.setText(activity.getString(R.string.speed_multiplier, PlaybackSpeed.text(1f)));
        reset.setContentDescription(activity.getString(R.string.speed_reset));
        reset.setOnClickListener(v -> {
            int normal = PlaybackSpeed.stepOf(1f);
            if (bar.getProgress() == normal) voice.previewSpeed(1f);
            else bar.setProgress(normal);
        });
        Button plus = Ui.bigButton(activity, false);
        plus.setText("+");
        plus.setContentDescription(activity.getString(R.string.speed_faster));
        plus.setOnClickListener(v -> bar.setProgress(bar.getProgress() + 1));
        buttons.addView(minus, new LinearLayout.LayoutParams(0, dp(56), 1));
        LinearLayout.LayoutParams resetWidth = new LinearLayout.LayoutParams(0, dp(56), 1);
        resetWidth.setMargins(dp(8), 0, dp(8), 0);
        buttons.addView(reset, resetWidth);
        buttons.addView(plus, new LinearLayout.LayoutParams(0, dp(56), 1));
        box.addView(buttons);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.speed).setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    float chosen = PlaybackSpeed.speedOf(bar.getProgress());   // also snaps an old value that is not on the grid
                    voice.setSpeed(chosen);
                    speedBeforePreview = null;
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(d -> {
                    speedDialog = null;
                    restoreSpeed(voice);
                })
                .create();
        dialog.setOnShowListener(d -> {
            for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE}) {
                Button b = dialog.getButton(which);
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                b.setMinHeight(dp(56));
                b.setMinWidth(dp(110));
            }
        });
        openedVoice = voice;
        speedDialog = dialog;
        dialog.show();
    }

    /** For the end of the screen: the old speed is back at once, not when the dismissal is told. */
    void close() {
        if (!isOpen()) return;
        restoreSpeed(openedVoice);
        speedDialog.dismiss();
    }

    private void restoreSpeed(Voice voice) {
        if (speedBeforePreview == null) return;
        voice.previewSpeed(speedBeforePreview);
        speedBeforePreview = null;
    }

    private int dp(int n) { return Ui.dp(activity, n); }
}
