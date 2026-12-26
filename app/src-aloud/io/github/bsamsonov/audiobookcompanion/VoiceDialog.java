package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;

import io.github.bsamsonov.listenreadkit.ui.Ui;
import io.github.bsamsonov.listenreadspeech.english.PhononVoice;
import io.github.bsamsonov.listenreadspeech.english.PhononVoices;

import java.util.ArrayList;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The voices to choose from, each with a phrase to hear. A choice is taken at once, the window stays: the next one may be better. */
final class VoiceDialog {
    private record Row(PhononVoice voice, ImageButton sample, RadioButton name) {}

    private final Activity activity;
    private final SpeechVoices voices;
    private final VoiceSample sample;
    private final List<Row> rows = new ArrayList<>();
    private final Runnable chose;
    /** Shown from the start. */
    final AlertDialog dialog;

    /** @param chose for the screen under it: a voice that is here already makes no download to listen to */
    VoiceDialog(Activity a, Runnable chose) {
        activity = a;
        this.chose = chose;
        voices = SpeechVoices.get(a);
        voices.choice().forget();
        sample = new VoiceSample(a, this::refresh);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(a, 12);
        list.setPadding(side, Ui.dp(a, 8), side, 0);
        for (PhononVoice v : PhononVoices.ALL) list.addView(row(v));
        ScrollView scroll = new ScrollView(a);
        Ui.scrollbar(scroll, a.getColor(R.color.kit_text));
        scroll.addView(list);
        dialog = new AlertDialog.Builder(a).setTitle(R.string.aloud_choice).setView(scroll)
                .setPositiveButton(R.string.aloud_close, null).create();
        Runnable listener = this::refresh;
        voices.listen(listener);
        dialog.setOnDismissListener(d -> {
            voices.unlisten(listener);
            sample.stop();
        });
        refresh();
        dialog.show();
    }

    /** The screen is left. */
    void silence() { sample.stop(); }

    private LinearLayout row(PhononVoice v) {
        ImageButton play = Ui.iconButton(activity, R.drawable.play, R.string.aloud_choice);
        play.setOnClickListener(b -> {
            if (sample.playing(v.sample())) sample.stop();
            else sample.play(v.sample());
        });
        RadioButton name = new RadioButton(activity);
        name.setTextSize(18);
        name.setTextColor(activity.getColor(R.color.kit_text));
        name.setButtonTintList(ColorStateList.valueOf(activity.getColor(R.color.kit_accent)));
        name.setMinHeight(Ui.dp(activity, 64));
        name.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 6), 0, Ui.dp(activity, 6));
        name.setOnClickListener(b -> {
            voices.choice().choose(v.number());
            refresh();
            chose.run();
        });
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(play, Ui.dp(activity, 56), Ui.dp(activity, 56));
        row.addView(name, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        rows.add(new Row(v, play, name));
        return row;
    }

    private void refresh() {
        for (Row r : rows) {
            PhononVoice v = r.voice;
            r.name.setChecked(voices.choice().wanted() == v.number());
            r.name.setText(twoLines(v.name(), note(v)));
            boolean plays = sample.playing(v.sample());
            r.sample.setImageResource(plays ? R.drawable.pause : R.drawable.play);
            String what = activity.getString(plays ? R.string.aloud_sample_stop : R.string.aloud_sample, v.name());
            r.sample.setContentDescription(what);
            r.sample.setTooltipText(what);
        }
    }

    /** Whose voice it is, or what has just happened to it. */
    private String note(PhononVoice v) {
        VoiceChoice choice = voices.choice();
        if (choice.coming(v.number()) || choice.failed(v.number())) return voices.text(v.number());
        return activity.getString(sample.failed(v.sample()) ? R.string.aloud_sample_failed : about(v));
    }

    static int about(PhononVoice v) {
        if (v.british()) return v.female() ? R.string.aloud_uk_female : R.string.aloud_uk_male;
        return v.female() ? R.string.aloud_us_female : R.string.aloud_us_male;
    }

    private CharSequence twoLines(String name, String note) {
        SpannableStringBuilder text = new SpannableStringBuilder(name).append('\n').append(note);
        int from = name.length() + 1, to = text.length();
        text.setSpan(new RelativeSizeSpan(15f / 18), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(activity.getColor(R.color.kit_muted)), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }
}
