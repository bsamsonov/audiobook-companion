package io.github.bsamsonov.listenreadai;

import io.github.bsamsonov.listenreadkit.ui.TranslationSettings;
import io.github.bsamsonov.listenreadkit.ui.WordCard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The setting for the translation copied in ChatGPT, under the other controls of the Translation section. */
public final class AiSettings implements TranslationSettings {
    private static final String INSERTS_COPIED = "chatgpt_copy_to_card";

    private final TranslationSettings others;
    private SharedPreferences prefs;
    private TextView value;

    /** Create one instance per settings activity on the main thread. The preceding controls may be null. */
    public AiSettings(TranslationSettings others) { this.others = others; }

    /** Whether the translation copied in ChatGPT comes to the card by itself: it does until the reader turns it off. */
    static boolean insertsCopied(Context context) {
        return insertsCopied(context.getSharedPreferences(WordCard.PREFS, Context.MODE_PRIVATE));
    }

    private static boolean insertsCopied(SharedPreferences prefs) { return prefs.getBoolean(INSERTS_COPIED, true); }

    /** On the main thread, create the Translation controls once, appending the clipboard setting to the preceding controls. */
    @Override public View create(Activity activity, SharedPreferences settings, RowFactory rows) {
        prefs = settings;
        value = new TextView(activity);
        value.setTextSize(16);
        value.setTextColor(activity.getColor(io.github.bsamsonov.listenreadkit.ui.R.color.kit_muted));
        LinearLayout controls = new LinearLayout(activity);
        controls.setOrientation(LinearLayout.VERTICAL);
        View first = others == null ? null : others.create(activity, settings, rows);
        if (first != null) controls.addView(first);
        controls.addView(rows.create(R.string.settings_chatgpt_copy, value, () -> choose(activity)));
        return controls;
    }

    private void choose(Activity activity) {
        CharSequence[] options = {activity.getText(label(true)), activity.getText(label(false))};
        new AlertDialog.Builder(activity).setTitle(R.string.settings_chatgpt_copy)
                .setSingleChoiceItems(options, insertsCopied(prefs) ? 0 : 1, (dialog, which) -> {
                    dialog.dismiss();
                    prefs.edit().putBoolean(INSERTS_COPIED, which == 0).apply();
                    showValue();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    /** After creation, refresh the preceding controls and show the current clipboard setting on the main thread. */
    @Override public void refresh(String lang) {
        if (others != null) others.refresh(lang);
        showValue();
    }

    private void showValue() { value.setText(label(insertsCopied(prefs))); }

    private static int label(boolean inserts) { return inserts ? R.string.chatgpt_copy_on : R.string.chatgpt_copy_off; }
}
