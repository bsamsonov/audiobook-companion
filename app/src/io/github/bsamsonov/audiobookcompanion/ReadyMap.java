package io.github.bsamsonov.audiobookcompanion;

import java.util.Collection;
import java.util.List;

/**
 * The map that has come with the book, as its {@code *.sync.tsv} is read once when the book opens. Deleted from the folder, it is
 * to go from the book on the screen too. ownOrder: the audio plays in the order of the map, which may differ without it.
 */
record ReadyMap(String name, boolean ownOrder) {
    /** {@code listed}: the names of the files in the folder. The audio is among them, or the folder was not read as a whole. */
    boolean gone(Collection<String> listed, List<String> audio, boolean playing) {
        return !listed.contains(name) && listed.containsAll(audio) && !(playing && ownOrder);
    }
}
