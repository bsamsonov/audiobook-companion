package io.github.bsamsonov.audiobookcompanion;

import android.app.AlertDialog;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import io.github.bsamsonov.listenreadkit.ui.ThemedActivity;
import io.github.bsamsonov.listenreadkit.ui.Ui;
import io.github.bsamsonov.listenreadspeech.english.PhononVoice;
import io.github.bsamsonov.listenreadspeech.english.PhononVoices;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Everything about reading aloud: off until the reader turns it on, then the voice too. */
public final class AloudSettingsActivity extends ThemedActivity {
    private final Runnable listener = this::refresh;
    private SpeechVoices voices;
    private AloudVoice.Download download;
    private View files, voice;
    private TextView filesValue, voiceValue;
    private AlertDialog window;
    private VoiceDialog picker;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setTitle(R.string.library_aloud);
        voices = SpeechVoices.get(this);
        download = voices.download();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, pad / 2, pad, pad);

        Switch on = new Switch(this);
        on.setClickable(false);   // the whole row is
        on.setFocusable(false);
        on.setThumbTintList(LibraryFilterButton.accent(this));
        on.setTrackTintList(LibraryFilterButton.accent(this));
        on.setChecked(AloudShelf.on(AloudShelf.prefs(this)));
        on.setContentDescription(getString(R.string.aloud_switch));
        LinearLayout row = row(R.string.aloud_switch, value(R.string.aloud_switch_about), on);
        row.setOnClickListener(v -> {
            on.toggle();
            turn(on.isChecked());
        });
        content.addView(row);

        voiceValue = value(R.string.aloud_choice);
        voice = row(R.string.aloud_choice, voiceValue, null);
        voice.setOnClickListener(v -> { 
            if (!free()) return;
            picker = new VoiceDialog(this, this::refresh);
            window = picker.dialog;
        });
        content.addView(voice);

        filesValue = value(R.string.aloud_files_missing);
        files = row(R.string.aloud_files, filesValue, null);
        files.setOnClickListener(v -> {
            if (free()) window = voices.shared() && !download.running() ? askToDelete() : AloudVoiceDialog.show(this, download, R.string.aloud_files_about, () -> {});
        });
        content.addView(files);

        ScrollView scroll = new ScrollView(this);
        Ui.scrollbar(scroll, getColor(R.color.kit_text));
        scroll.addView(content);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.kit_background));
        root.setFitsSystemWindows(true);
        root.addView(Ui.header(this, R.string.library_aloud, this::finish), MATCH_PARENT, WRAP_CONTENT);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        setContentView(root);
        Ui.systemBars(getWindow());
    }

    private boolean free() { return window == null || !window.isShowing(); }

    private AlertDialog askToDelete() {
        return new AlertDialog.Builder(this).setTitle(R.string.aloud_files).setMessage(R.string.aloud_files_delete)
                .setPositiveButton(R.string.speech_delete, (d, which) -> voices.delete(gone -> {
                    if (isDestroyed()) return;
                    refresh();
                    if (!gone) filesValue.setText(R.string.aloud_files_not_deleted);
                }))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void turn(boolean on) {
        AloudShelf.turn(AloudShelf.prefs(this), on);
        if (!on) {
            Aloud.only(this, null);
            voices.cancelAll();
        }
        refresh();
    }

    @Override protected void onStart() {
        super.onStart();
        download.listen(listener);
        refresh();
    }

    @Override protected void onStop() {
        download.unlisten(listener);
        if (picker != null) picker.silence();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (window != null) window.dismiss();   // the download goes on
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (themeOverrideChanged()) recreate();
    }

    private void refresh() {
        int shown = AloudShelf.showsVoices(AloudShelf.prefs(this)) ? View.VISIBLE : View.GONE;
        voice.setVisibility(shown);
        files.setVisibility(shown);
        PhononVoice wanted = PhononVoices.of(voices.choice().wanted());
        voiceValue.setText(wanted.name() + " · " + (voices.choice().coming(wanted.number()) ? voices.text(wanted.number()) : getString(VoiceDialog.about(wanted))));
        if (voices.shared() && !download.running()) filesValue.setText(R.string.aloud_files_ready);
        else if (download.text().isEmpty()) filesValue.setText(R.string.aloud_files_missing);
        else filesValue.setText(download.text());
    }

    private TextView value(int text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setTextColor(getColor(R.color.kit_muted));
        return t;
    }

    private LinearLayout row(int title, TextView value, View end) {
        TextView name = new TextView(this);
        name.setText(title);
        name.setTextSize(18);
        name.setTextColor(getColor(R.color.kit_text));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(name);
        words.addView(value);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(this, 72));
        row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        row.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        if (end != null) {
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            place.setMarginStart(Ui.dp(this, 16));
            row.addView(end, place);
        }
        TypedValue ripple = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setBackgroundResource(ripple.resourceId);
        row.setFocusable(true);
        return row;
    }
}
