package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The copy of the added text appears in the folder of the open book: it is read again at most once, and not for a second text. */
final class OwnTextChangeTest {
    private static final List<String> AUDIO = List.of("1.mp3");
    private static final FolderCopy.Document SOUND = new FolderCopy.Document("a", "1.mp3", "audio/mpeg", 1, 10),
            COPY = new FolderCopy.Document("c", "book.fb2", null, 5000, 100),
            SECOND = new FolderCopy.Document("s", "mine.epub", null, 7, 7);

    public static void main(String[] args) {
        // A check of the folder that comes before the screen has heard of the copy reads the book again; the sound plays on
        eq(true, TextChange.readAgain(null, true, null, List.of(SOUND, COPY), AUDIO));
        // With the copy known nothing is read again
        eq(false, TextChange.readAgain(null, true, COPY.file(), List.of(SOUND, COPY), AUDIO));

        // Another text beside our copy, also one that would be taken before it, is no change
        List<FolderCopy.Document> two = new ArrayList<>(List.of(SOUND, COPY, SECOND));
        eq(true, TextChange.changed(COPY.file(), two, AUDIO));
        eq(false, TextChange.changed(COPY.file(), TextChange.withoutOtherTexts(COPY.file(), two), AUDIO));
        // Our copy gone or replaced is one
        two.remove(COPY);
        eq(true, TextChange.changed(COPY.file(), TextChange.withoutOtherTexts(COPY.file(), two), AUDIO));
        two.add(new FolderCopy.Document("c", "book.fb2", null, 6000, 120));
        eq(true, TextChange.changed(COPY.file(), TextChange.withoutOtherTexts(COPY.file(), two), AUDIO));

        eq(true, TextChange.allAudio(two, AUDIO));
        eq(false, TextChange.allAudio(List.of(COPY), AUDIO));
        System.out.println("OwnTextChangeTest: OK");
    }
}
