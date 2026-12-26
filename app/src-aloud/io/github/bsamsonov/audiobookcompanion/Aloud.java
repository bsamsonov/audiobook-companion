package io.github.bsamsonov.audiobookcompanion;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import io.github.bsamsonov.listenreadspeech.service.Voice;

import java.util.List;

/** Reading aloud of a book without audio. The rest of the app knows only this class; src-silent has it for the build without the voice. */
final class Aloud {
    private Aloud() {}

    /** False on a processor too weak for the voice. */
    static boolean possible() { return Voice.supported(); }

    /** Also turned on by the reader; without it the app is as the build without the voice. */
    static boolean available(Context c) { return possible() && AloudShelf.on(AloudShelf.prefs(c)); }

    static void settings(Activity a) { a.startActivity(new Intent(a, AloudSettingsActivity.class)); }

    /** Off the main thread. Null in the build without the voice. */
    static AloudVoice voice(Context c, String key, String title, AloudBook book) { return new SpeechVoice(c, key, title, book); }

    /** The book on the screen is another one: what is read in another voice ends. Null for a book with audio. */
    static void only(Context c, AloudVoice voice) { SpeechVoice.only(c, voice); }

    /** Assets with the licenses of what the voice brings. */
    static List<String> notices() { return List.of("speech-license.txt", "speech-english.txt"); }
}
