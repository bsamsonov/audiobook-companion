package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** What the voice does while a chapter or a sentence is looked for in the sound, and after (SYNC-08, SEEK-05, WORD-05). */
final class VoiceSearchTest {
    /** As the player: a pause from the screen is not counted, one from outside is, and it may come when nothing plays. */
    private static final class Voice implements VoiceSearch.Voice {
        boolean plays;
        int pauses, moves, started;

        Voice(boolean plays) { this.plays = plays; }

        @Override public boolean wanted() { return plays; }
        @Override public int pauses() { return pauses; }
        @Override public int moves() { return moves; }
        @Override public void play() { plays = true; started++; }
        @Override public void pause() { plays = false; }
        void pauseFromOutside() { pauses++; pause(); }
    }

    public static void main(String[] args) {
        found();
        inVain();
        givenUp();
        another();
        next();
        pressed();
        card();
        System.out.println("VoiceSearchTest: OK");
    }

    private static void found() {
        for (boolean played : new boolean[]{true, false}) {
            for (boolean asked : new boolean[]{true, false}) {
                Voice v = new Voice(played);
                VoiceSearch s = new VoiceSearch(v);
                s.begin(asked, false);
                eq(false, v.plays);   // silent while it is looked for
                eq(played || asked, s.plays());   // but the button shows what comes
                eq(played || asked, s.take());
                eq(false, s.take());   // once
                eq(0, v.started);   // the caller moves it first
            }
        }
        Voice v = new Voice(true);
        VoiceSearch s = new VoiceSearch(v);
        s.begin(false, false);
        v.pauseFromOutside();   // headphones unplugged
        eq(false, s.plays());
        eq(false, s.take());
    }

    private static void inVain() {
        Voice v = new Voice(true);
        VoiceSearch s = new VoiceSearch(v);
        s.begin(true, false);
        eq(true, s.inVain(s.take()));
        eq(true, v.plays);   // plays on where it was

        v = new Voice(false);
        s = new VoiceSearch(v);
        s.begin(true, false);   // "Play from here" of a silent book
        eq(false, s.inVain(s.take()));
        eq(false, v.plays);   // not from the place it was at

        v = new Voice(true);
        s = new VoiceSearch(v);
        s.begin(true, false);
        v.pauseFromOutside();
        eq(true, s.inVain(s.take()));
        eq(false, v.plays);
    }

    private static void givenUp() {
        Voice v = new Voice(true);
        VoiceSearch s = new VoiceSearch(v);
        s.begin(false, false);
        eq(false, s.moved());
        s.givenUp(true);
        eq(true, v.plays);
        s.givenUp(true);
        eq(1, v.started);

        v = new Voice(true);
        s = new VoiceSearch(v);
        s.begin(false, false);
        s.givenUp(false);   // the reader went elsewhere: who moves the voice starts it
        eq(false, v.plays);
        eq(false, s.plays());   // and the wish is gone

        v = new Voice(true);
        s = new VoiceSearch(v);
        s.begin(false, false);
        v.moves++;   // by the notification
        eq(true, s.moved());
        s.givenUp(true);
        eq(false, v.plays);

        v = new Voice(false);
        s = new VoiceSearch(v);
        s.begin(true, false);
        s.givenUp(true);
        eq(false, v.plays);
    }

    /** Another place chosen while the first is looked for: the voice is silent because of the search, not of the reader. */
    private static void another() {
        Voice v = new Voice(true);
        VoiceSearch s = new VoiceSearch(v);
        s.begin(false, false);
        s.begin(false, true);
        eq(true, s.plays());
        eq(true, s.inVain(s.take()));
        eq(true, v.plays);

        v = new Voice(true);
        s = new VoiceSearch(v);
        s.begin(false, false);
        v.pauseFromOutside();
        s.begin(false, true);
        eq(false, s.take());

        v = new Voice(true);
        s = new VoiceSearch(v);
        s.begin(false, false);
        v.moves++;
        s.begin(false, true);
        eq(false, s.moved());   // counted from the last search
    }

    /** The second chapter is looked for when the first was not found. */
    private static void next() {
        Voice v = new Voice(true);
        VoiceSearch s = new VoiceSearch(v);
        s.begin(false, false);
        s.beginNext(s.take());
        eq(true, s.plays());
        eq(true, s.inVain(s.take()));   // it is remembered from the first one
        eq(true, v.plays);

        v = new Voice(true);
        s = new VoiceSearch(v);
        s.begin(false, false);
        v.pauseFromOutside();
        s.beginNext(s.take());
        eq(false, s.plays());
        eq(true, s.inVain(s.take()));
        eq(false, v.plays);
    }

    private static void pressed() {
        Voice v = new Voice(true);
        VoiceSearch s = new VoiceSearch(v);
        s.begin(false, false);
        s.toggle();
        eq(false, s.plays());
        s.toggle();
        eq(true, s.plays());
        v.pauseFromOutside();
        s.toggle();
        eq(true, s.plays());   // Play on the screen after the headphones were unplugged
        eq(false, v.plays);   // but not before the search ends
    }

    private static void card() {
        Voice v = new Voice(true);
        VoiceSearch s = new VoiceSearch(v);
        s.begin(false, false);
        boolean resume = s.take();   // a card opens over the search
        eq(false, s.plays());
        s.cardClosed(resume);
        eq(true, s.plays());

        s.take();
        s.cardClosed(false);
        eq(false, s.plays());

        v = new Voice(true);   // chosen while the card is open: the search began after it and has its own wish
        s = new VoiceSearch(v);
        s.begin(false, false);
        s.cardClosed(false);
        eq(true, s.plays());

        v = new Voice(false);   // the card has stopped it, then a chapter was chosen
        s = new VoiceSearch(v);
        s.begin(false, false);
        s.playInAnyCase();
        eq(true, s.inVain(s.take()));
        eq(true, v.plays);
    }
}
