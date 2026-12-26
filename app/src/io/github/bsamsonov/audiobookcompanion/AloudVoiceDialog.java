package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.AlertDialog;

/** Asks before the voice is downloaded and shows how it goes. The download goes on without the window; Cancel ends it. */
final class AloudVoiceDialog {
    private final Activity activity;
    private final AloudVoice.Download download;
    private final AlertDialog dialog;
    private final int about;
    private final Runnable then, listener = this::refresh;

    /** @param about why the voice is needed
     *  @param then when the voice has come while the window was open */
    static AlertDialog show(Activity a, AloudVoice.Download download, int about, Runnable then) { return new AloudVoiceDialog(a, download, about, then).dialog; }

    private AloudVoiceDialog(Activity a, AloudVoice.Download download, int about, Runnable then) {
        activity = a;
        this.about = about;
        this.download = download;
        this.then = then;
        dialog = new AlertDialog.Builder(a).setTitle(R.string.aloud_voice).setMessage(about)
                .setPositiveButton(R.string.speech_download, null)
                .setNegativeButton(android.R.string.cancel, (d, which) -> download.cancel()).create();
        dialog.setOnDismissListener(d -> download.unlisten(listener));
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> download.start());
        download.listen(listener);
        refresh();
    }

    private void refresh() {
        if (!dialog.isShowing()) return;   // its listener goes a moment later
        if (download.ready()) {
            dialog.dismiss();
            if (!activity.isFinishing() && !activity.isDestroyed()) then.run();
            return;
        }
        boolean running = download.running(), failed = !running && !download.text().isEmpty();
        dialog.setMessage(running || failed ? download.text() : activity.getString(about));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!running);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(failed ? R.string.speech_retry : R.string.speech_download);
    }
}
