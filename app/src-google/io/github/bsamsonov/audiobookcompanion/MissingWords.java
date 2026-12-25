package io.github.bsamsonov.audiobookcompanion;

/** Who translates the words and phrases the dictionary lacks: the choice of the reader. */
enum MissingWords {
    OFF, MYMEMORY, GOOGLE;

    /**
     * MyMemory has its own switch, the only one in the build for Google Play. It is on until the reader turns it off, and while
     * it is on, it answers. So a reader who turned it off there or in an older version is never sent online again.
     */
    static MissingWords of(boolean myMemoryOn, boolean googleChosen) {
        if (myMemoryOn) return MYMEMORY;
        return googleChosen ? GOOGLE : OFF;
    }
}
