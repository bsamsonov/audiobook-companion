package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import java.util.function.Consumer;

import io.github.bsamsonov.listenreadkit.core.OnlineAnswers;
import io.github.bsamsonov.listenreadkit.ui.MyMemorySource;
import io.github.bsamsonov.listenreadkit.ui.TranslationSettings;
import io.github.bsamsonov.listenreadkit.ui.TranslationSource;
import io.github.bsamsonov.listenreadkit.ui.WordCard;

/**
 * MyMemory from the start, Google Translate if the reader chooses it. The bundle for Google Play has the class of
 * {@code src-public} instead: the unofficial address of Google is against the rules there.
 */
final class Translators {
    private static final String CHOICE = "missing_words", GOOGLE = "google";
    /** The switch of {@link MyMemorySource}. */
    private static final String MYMEMORY = "mymemory";

    private Translators() {}

    private static MissingWords choice(SharedPreferences prefs) {
        return MissingWords.of(prefs.getBoolean(MYMEMORY, true), GOOGLE.equals(prefs.getString(CHOICE, null)));
    }

    static TranslationSource source(Activity activity) {
        MyMemorySource myMemory = new MyMemorySource(activity);
        GoogleSource google = new GoogleSource(activity);
        SharedPreferences prefs = activity.getSharedPreferences(WordCard.PREFS, Context.MODE_PRIVATE);
        return new TranslationSource() {
            @Override public Lookup lookup(Request request, Consumer<Result> done) {
                return switch (choice(prefs)) {
                    case OFF -> null;
                    case MYMEMORY -> myMemory.lookup(request, done);
                    case GOOGLE -> {
                        // Google gets no more than MyMemory: no sentence, no name inside a sentence.
                        String text = switch (request.kind()) {
                            case WORD -> OnlineAnswers.question(request.text(), request.sentence());
                            case PHRASE -> OnlineAnswers.phrase(request.text());
                            case SENTENCE -> null;
                        };
                        yield text == null ? null : google.lookup(text, request.lang(), done);
                    }
                };
            }

            @Override public boolean translate(Request request, Runnable openExternal, Consumer<Result> supplement,
                                               Consumer<String> sentenceHint) {
                return false;
            }
        };
    }

    static TranslationSettings settings() {
        return new TranslationSettings() {
            private SharedPreferences prefs;
            private TextView value;

            @Override public View create(Activity activity, SharedPreferences settings, RowFactory rows) {
                prefs = settings;
                value = new TextView(activity);
                value.setTextSize(16);
                value.setTextColor(activity.getColor(io.github.bsamsonov.listenreadkit.ui.R.color.kit_muted));
                return rows.create(io.github.bsamsonov.listenreadkit.ui.R.string.kit_mymemory_title, value, () -> choose(activity));
            }

            private void choose(Activity activity) {
                MissingWords[] choices = MissingWords.values();
                CharSequence[] options = new CharSequence[choices.length];
                for (int i = 0; i < choices.length; i++) options[i] = activity.getText(label(choices[i]));
                new AlertDialog.Builder(activity).setTitle(io.github.bsamsonov.listenreadkit.ui.R.string.kit_mymemory_title)
                        .setSingleChoiceItems(options, choice(prefs).ordinal(), (dialog, which) -> {
                            dialog.dismiss();
                            prefs.edit().putBoolean(MYMEMORY, choices[which] == MissingWords.MYMEMORY)
                                    .putString(CHOICE, choices[which] == MissingWords.GOOGLE ? GOOGLE : null).apply();
                            refresh(null);
                        }).setNegativeButton(android.R.string.cancel, null).show();
            }

            @Override public void refresh(String lang) { value.setText(label(choice(prefs))); }
        };
    }

    private static int label(MissingWords choice) {
        return switch (choice) {
            case OFF -> io.github.bsamsonov.listenreadkit.ui.R.string.kit_mymemory_off;
            case MYMEMORY -> io.github.bsamsonov.listenreadkit.ui.R.string.kit_mymemory_on;
            case GOOGLE -> R.string.google_choice;
        };
    }
}
