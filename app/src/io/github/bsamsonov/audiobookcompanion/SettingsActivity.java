package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadai.AiSettings;
import io.github.bsamsonov.listenreadfolder.SavedPlaces;
import io.github.bsamsonov.listenreadkit.core.SettingsSections;
import io.github.bsamsonov.listenreadkit.ui.TranslationSettings;
import io.github.bsamsonov.listenreadkit.ui.Ui;
import io.github.bsamsonov.listenreadkit.ui.WordCard;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The Audiobook Companion configuration of the shared settings screen. */
public final class SettingsActivity extends io.github.bsamsonov.listenreadkit.ui.SettingsActivity {
    static final WordCard.Config WORD_CARD_CONFIG = WordCard.Config.builder()
            .defaultDeck("English::Audiobooks")
            .modelName("English Audiobooks (audiobook_companion)")
            .tags("english audiobooks")
            .ownExportName("audiobook_companion_own_translations.tsv")
            .closeLabel(R.string.close)
            .build();
    private static final String PREF_FONT = "font_sp";
    private static final String PREF_CONTINUE_FROM_SENTENCE = "continue_from_sentence";
    private final Runnable speechListener = this::updateSpeech;
    private TextView speechValue, aloudValue;   // the last one is null where nothing can be read aloud

    @Override protected SettingsSections sections() {
        return SettingsSections.of(SettingsSections.Section.APPEARANCE, SettingsSections.Section.CUSTOM,
                SettingsSections.Section.TRANSLATOR, SettingsSections.Section.ANKI);
    }

    @Override protected TranslationSettings translationSettings() { return new AiSettings(Translators.settings()); }

    @Override protected void addCustomSection(LinearLayout content) {
        sectionHeading(content, R.string.settings_playback);
        TextView value = new TextView(this);
        value.setTextSize(16);
        value.setTextColor(getColor(R.color.kit_muted));
        value.setText(continueLabel(continueFromSentence(this)));
        content.addView(settingRow(R.string.settings_continue, value, () -> chooseContinue(value)));

        sectionHeading(content, R.string.speech_section);
        speechValue = new TextView(this);
        speechValue.setTextSize(16);
        speechValue.setTextColor(getColor(R.color.kit_muted));
        LinearLayout speechRow = settingRow(R.string.speech_model, speechValue, () -> SpeechModelDialog.show(this));
        speechRow.setEnabled(SpeechModel.supported(this));
        content.addView(speechRow);
        updateSpeech();

        if (!Aloud.possible()) return;
        sectionHeading(content, R.string.settings_extras);
        aloudValue = new TextView(this);
        aloudValue.setTextSize(16);
        aloudValue.setTextColor(getColor(R.color.kit_muted));
        content.addView(settingRow(R.string.library_aloud, aloudValue, () -> Aloud.settings(this)));
    }

    @Override protected void addFooter(LinearLayout content) {
        sectionHeading(content, R.string.app_name);
        TextView aboutValue = new TextView(this);
        aboutValue.setVisibility(android.view.View.GONE);
        content.addView(settingRow(R.string.about, aboutValue,
                () -> startActivity(new Intent(this, AboutActivity.class))));
    }

    private void updateSpeech() {
        SpeechModel model = SpeechModel.get(this);
        if (!SpeechModel.supported(this)) speechValue.setText(R.string.speech_unsupported);
        else if (model.downloading()) speechValue.setText(getString(R.string.speech_downloading, model.percent()));
        else speechValue.setText(model.installed() ? R.string.speech_installed : R.string.speech_missing);
    }

    @Override protected void onStart() {
        super.onStart();
        SpeechModel.get(this).addListener(speechListener);
        updateSpeech();
        if (aloudValue != null) aloudValue.setText(Aloud.available(this) ? R.string.aloud_on : R.string.aloud_off);
    }

    @Override protected void onStop() {
        SpeechModel.get(this).removeListener(speechListener);
        super.onStop();
    }

    private void chooseContinue(TextView value) {
        CharSequence[] options = {getText(continueLabel(true)), getText(continueLabel(false))};
        new AlertDialog.Builder(this).setTitle(R.string.settings_continue)
                .setSingleChoiceItems(options, continueFromSentence(this) ? 0 : 1, (dialog, which) -> {
                    dialog.dismiss();
                    boolean sentence = which == 0;
                    getSharedPreferences(SavedPlaces.PREFS, MODE_PRIVATE).edit()
                            .putBoolean(PREF_CONTINUE_FROM_SENTENCE, sentence).apply();
                    value.setText(continueLabel(sentence));
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private static int continueLabel(boolean sentence) {
        return sentence ? R.string.continue_from_sentence : R.string.continue_from_word;
    }

    /** Continue after a word card: from the start of the sentence (the default) or from the word where the voice stopped. */
    static boolean continueFromSentence(Context context) {
        return context.getSharedPreferences(SavedPlaces.PREFS, MODE_PRIVATE).getBoolean(PREF_CONTINUE_FROM_SENTENCE, true);
    }

    @Override protected WordCard.Config wordCardConfig() { return WORD_CARD_CONFIG; }

    @Override protected float textSizeSp() { return readTextSize(this); }

    @Override protected void setTextSizeSp(float sp) {
        getSharedPreferences(SavedPlaces.PREFS, MODE_PRIVATE).edit().putFloat(PREF_FONT, sp).apply();
    }

    /** The first reading saves the size: 22 sp, or once converted what an earlier version saved in pixels. */
    static float readTextSize(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(SavedPlaces.PREFS, MODE_PRIVATE);
        if (prefs.contains(PREF_FONT)) return prefs.getFloat(PREF_FONT, 20f);
        Integer pixels = prefs.contains("font_px") ? prefs.getInt("font_px", 0) : null;
        float sp = FontSize.first(pixels, px -> Ui.pixelsToSp(context, px));
        prefs.edit().remove("font_px").putFloat(PREF_FONT, sp).apply();
        return sp;
    }
}
