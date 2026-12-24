package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;

import io.github.bsamsonov.listenreadkit.ui.MyMemorySource;
import io.github.bsamsonov.listenreadkit.ui.TranslationSettings;
import io.github.bsamsonov.listenreadkit.ui.TranslationSource;

/** This class can be replaced by an extension with a translation source of your own. */
final class Translators {
    private Translators() {}

    static TranslationSource source(Activity activity) { return new MyMemorySource(activity); }

    static TranslationSettings settings() { return MyMemorySource.settings(); }
}
