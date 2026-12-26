package io.github.bsamsonov.audiobookcompanion;

/**
 * The voice while a place is looked for in the sound: it is stopped for that, and this is what it does when the search ends.
 * Whether a search goes on is known to {@link MapMaker#finding}. Main thread only.
 */
final class VoiceSearch {
    /** The player, as far as a search needs it. */
    interface Voice {
        boolean wanted();
        int pauses();
        int moves();
        void play();
        void pause();
    }

    private final Voice voice;
    private final PlayWhenFound wish = new PlayWhenFound();
    /** It played when the search began: it plays on where it was if the search comes to nothing. */
    private boolean playedBefore;
    /** {@link Voice#moves} when it was stopped. */
    private int moves;

    VoiceSearch(Voice voice) { this.voice = voice; }

    /**
     * Stops the voice for a search the reader has asked for.
     *
     * @param play  it is to play from the place found, also if it is silent now
     * @param going another search goes on and gives way to this one: the voice is silent only because of it
     */
    void begin(boolean play, boolean going) {
        if (!going) playedBefore = voice.wanted();
        stop(play || (going ? plays() : playedBefore));
    }

    /** One more search for the same choice of the reader, right after the one before has ended with {@code play}. */
    void beginNext(boolean play) { stop(play); }

    private void stop(boolean play) {
        wish.set(play, voice.pauses());
        voice.pause();
        moves = voice.moves();
    }

    /** Whether it is to play when the search ends; until then the screen shows it as playing. */
    boolean plays() { return wish.get(voice.pauses()); }

    /** Play or Pause pressed during the search. */
    void toggle() { wish.set(!plays(), voice.pauses()); }

    /** A card that stopped the voice has closed during the search. */
    void cardClosed(boolean resume) { wish.set(resume || plays(), voice.pauses()); }

    /** The search has taken the place of a voice that played: it goes on in any case. */
    void playInAnyCase() {
        playedBefore = true;
        wish.set(true, voice.pauses());
    }

    /** {@link #plays}, for once: the search is over, or somebody else decides from now on. */
    boolean take() { return wish.take(voice.pauses()); }

    /** The voice was moved after it had been stopped, by a headset or the notification: the search has nothing to say any more. */
    boolean moved() { return voice.moves() != moves; }

    /**
     * Nothing was found: the voice stays where it was, and plays on only if it played before the search.
     *
     * @param resume what {@link #take} told
     * @return whether it played before
     */
    boolean inVain(boolean resume) {
        if (resume && playedBefore) voice.play();
        return playedBefore;
    }

    /** The search was given up. resume: the voice plays on where it was, unless it was moved or stopped meanwhile. */
    void givenUp(boolean resume) {
        if (take() && resume && playedBefore && !moved()) voice.play();
    }
}
