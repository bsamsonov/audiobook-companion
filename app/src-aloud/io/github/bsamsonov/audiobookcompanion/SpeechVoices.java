package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.util.Log;

import io.github.bsamsonov.listenreadspeech.core.Language;
import io.github.bsamsonov.listenreadspeech.english.PhononEngine;
import io.github.bsamsonov.listenreadspeech.english.PhononModel;
import io.github.bsamsonov.listenreadspeech.english.PhononVoice;
import io.github.bsamsonov.listenreadspeech.english.PhononVoices;
import io.github.bsamsonov.listenreadspeech.service.SpeechService;
import io.github.bsamsonov.listenreadspeech.service.Voice;
import io.github.bsamsonov.listenreadspeech.service.VoiceState;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** The voices on offer, their files and the one the reader chose. Main thread only. */
final class SpeechVoices implements VoiceChoice.Files {
    private static final String VOICE = "voice";
    private static SpeechVoices only;

    private final Context app;
    private final Map<Integer, Voice> voices = new LinkedHashMap<>();
    private final VoiceChoice choice;
    private boolean deleting;

    static SpeechVoices get(Context c) {
        if (only == null) only = new SpeechVoices(c.getApplicationContext());
        return only;
    }

    private SpeechVoices(Context app) {
        this.app = app;
        for (PhononVoice v : PhononVoices.ALL) voices.put(v.number(), voice(v));
        int kept = AloudShelf.prefs(app).getInt(VOICE, PhononVoices.ALL.get(0).number());
        choice = new VoiceChoice(PhononVoices.of(kept).number(), this, this::chose);
        listen(choice::changed);   // before any screen: it sees the choice already made
    }

    private static Voice voice(PhononVoice v) {
        return new Voice(Language.ENGLISH, PhononModel.MODEL, v.model(), 24000,
                (model, own) -> new PhononEngine(model, new File(own, v.file()), 1));
    }

    private void chose(int voice) {
        AloudShelf.prefs(app).edit().putInt(VOICE, voice).apply();
        SpeechService.voice(app, voices.get(voice));   // what is read now goes on with it
    }

    VoiceChoice choice() { return choice; }
    /** The one that reads. */
    Voice chosen() { return voices.get(choice.chosen()); }

    @Override public boolean shared() { return ready(PhononVoices.ALL.get(0).number()); }
    @Override public boolean ready(int voice) { return voices.get(voice).ready(app); }
    @Override public boolean running(int voice) { return state(voice).kind() == VoiceState.Kind.RUNNING; }
    @Override public void start(int voice) { voices.get(voice).download().start(app); }
    @Override public void cancel(int voice) { voices.get(voice).download().cancel(); }

    /** How the download goes or why it failed; empty when there is nothing to tell. */
    String text(int voice) { return state(voice).text(app::getString); }
    private VoiceState state(int voice) { return voices.get(voice).download().state(); }

    void listen(Runnable changed) { for (Voice v : voices.values()) v.download().listen(changed); }
    void unlisten(Runnable changed) { for (Voice v : voices.values()) v.download().unlisten(changed); }

    void cancelAll() {
        choice.cancel();
        for (int voice : voices.keySet()) cancel(voice);
    }

    /** All files of all voices; what is read ends first, its place is kept. The choice stays. @param then whether they are gone */
    void delete(Consumer<Boolean> then) {
        if (deleting) return;
        SpeechVoice.only(app, null);
        if (SpeechService.state() == SpeechService.State.IDLE) {
            then.accept(deleteNow());
            return;
        }
        deleting = true;
        SpeechService.listen(new Runnable() {
            @Override public void run() {
                if (SpeechService.state() != SpeechService.State.IDLE) return;
                SpeechService.unlisten(this);
                deleting = false;
                then.accept(deleteNow());
            }
        });
    }

    /** False also when a reading was asked for meanwhile: the library keeps what is needed. */
    private boolean deleteNow() {
        cancelAll();   // one begun while the reading was ending
        try {
            boolean gone = true;
            for (PhononVoice v : PhononVoices.ALL) if (v.model() != PhononModel.MODEL) gone &= Voice.delete(app, v.model());
            return Voice.delete(app, PhononModel.MODEL) && gone;
        } catch (IOException e) {
            Log.w("AudiobookCompanion", "files of the voice: " + Trace.of(e));
            return false;
        }
    }

    /** The voice that reads; another one may be chosen while this is listened to. */
    AloudVoice.Download download() {
        return new AloudVoice.Download() {
            @Override public boolean ready() { return SpeechVoices.this.ready(choice.chosen()); }
            @Override public boolean running() { return SpeechVoices.this.running(choice.chosen()); }
            @Override public String text() { return SpeechVoices.this.text(choice.chosen()); }
            @Override public void start() { SpeechVoices.this.start(choice.chosen()); }
            @Override public void cancel() { SpeechVoices.this.cancel(choice.chosen()); }
            @Override public void listen(Runnable changed) { SpeechVoices.this.listen(changed); }
            @Override public void unlisten(Runnable changed) { SpeechVoices.this.unlisten(changed); }
        };
    }
}
