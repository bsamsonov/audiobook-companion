package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.content.Context;

import io.github.bsamsonov.listenreadkit.ui.MyMemorySource;
import io.github.bsamsonov.listenreadkit.ui.TranslationSettings;
import io.github.bsamsonov.listenreadkit.ui.TranslationSource;
import io.github.bsamsonov.listenreadkit.ui.WordCard;

/** This class can be replaced by an extension with a translation source of your own. */
final class Translators {
    private Translators() {}

    static TranslationSource source(Activity activity) {
        // Chosen in the build with Google: turned off here, it must not come back there.
        activity.getSharedPreferences(WordCard.PREFS, Context.MODE_PRIVATE).edit().remove("missing_words").apply();
        return new MyMemorySource(activity);
    }

    static TranslationSettings settings() { return MyMemorySource.settings(); }
}
