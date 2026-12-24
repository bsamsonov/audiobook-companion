package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The text file of an open book may be added to its folder, deleted or replaced by another one. The book is read again then, and
 * its sound plays on: the place of the voice does not depend on the text. What was made of the words of the earlier text is left
 * ({@link FolderCopy#leaveOtherText}), what was heard goes over to the new one.
 */
final class TextChange {
    private TextChange() {}

    /**
     * Whether the book is to be read again. opened: the text file it was read from, null if there was none; listed: the files in
     * the folder now; audio: the names of the audio of the book. If some of it is missing, the folder is still being filled or was
     * not read as a whole, and nothing is known.
     */
    static boolean changed(BookDocuments.Document opened, List<FolderCopy.Document> listed, List<String> audio) {
        Set<String> names = new HashSet<>();
        for (var d : listed) names.add(d.name());
        if (!names.containsAll(audio)) return false;
        boolean there = opened == null;
        int rank = opened == null ? 99 : BookDocuments.textRank(opened);
        for (var d : listed) {
            BookDocuments.Document file = d.file();
            if (BookDocuments.textRank(file) < rank) return true;
            // Not the first text in the list: with two of them the order may be another one each time
            there |= opened != null && same(opened, file);
        }
        return !there;
    }

    static boolean allAudio(List<FolderCopy.Document> listed, List<String> audio) {
        Set<String> names = new HashSet<>();
        for (var d : listed) names.add(d.name());
        return names.containsAll(audio);
    }

    /**
     * For a book read with the added text, which has its copy in the folder (opened): another text put beside the copy does not
     * take its place, so it is no change.
     */
    static List<FolderCopy.Document> withoutOtherTexts(BookDocuments.Document opened, List<FolderCopy.Document> listed) {
        return listed.stream().filter(d -> BookDocuments.textRank(d.file()) == 99 || opened != null && d.name().equals(opened.name())).collect(Collectors.toList());
    }

    /**
     * Whether the open book is to be read again: its text or the map that has come with it (ready; null if it has none) is another
     * one now, or gone. The order of the audio may change with that, and that would stop the voice: not while it plays.
     */
    static boolean readAgain(ReadyMap ready, boolean playing, BookDocuments.Document opened, List<FolderCopy.Document> listed, List<String> audio) {
        Set<String> names = new HashSet<>();
        for (var d : listed) names.add(d.name());
        // A map that is in the folder but not in use may be good for the book read again, and what order it has is not known yet
        boolean unknown = listed.stream().anyMatch(d -> BookDocuments.sync(d.file()) && (ready == null || !d.name().equals(ready.name())));
        if (playing && (unknown || ready != null && ready.ownOrder())) return false;
        return ready != null && ready.gone(names, audio, playing) || changed(opened, listed, audio);
    }

    /**
     * Whether a file missing in this list of the folder is one the reader has deleted. Not if some audio is missing too, nor if the
     * text is another one now: another phone with this folder has read the book again and taken the map of the earlier text away.
     */
    static boolean whole(BookDocuments.Document opened, List<FolderCopy.Document> listed, List<String> audio) {
        Set<String> names = new HashSet<>();
        for (var d : listed) names.add(d.name());
        return names.containsAll(audio) && !changed(opened, listed, audio);
    }

    /** What the provider does not tell, a size below 0 or a date of 0, is not a difference. */
    private static boolean same(BookDocuments.Document a, BookDocuments.Document b) {
        return a.name().equals(b.name()) && (a.size() < 0 || b.size() < 0 || a.size() == b.size())
                && (a.modified() <= 0 || b.modified() <= 0 || a.modified() == b.modified());
    }

    /** Tells one text from another: a number made of all of it; 0 if the book has none, or it cannot be read. */
    static long print(Book book) {
        long print = 0;
        if (book != null) for (var block : book.blocks) print = print * 1_000_003 + Objects.hashCode(block.text);
        return print;
    }

    /**
     * The text file of a book just read again, to be compared later. same: it is the text that was there before, only the date or
     * the size is another one. The date is not looked at any more then: a provider that tells a new one each time would have the
     * book read again without end.
     */
    static BookDocuments.Document settled(BookDocuments.Document before, BookDocuments.Document now, boolean same) {
        if (before == null || now == null || !same || !before.name().equals(now.name()) || before.modified() == now.modified()) return now;
        return new BookDocuments.Document(now.id(), now.name(), now.mime(), 0, now.size());
    }

    /**
     * The map for a text that has just come to the book: the one kept for it, with the words heard without a text where it knows
     * nothing; or only the one kept if those words do not belong to the text. empty: a map of the same text with nothing in it.
     */
    static LiveMap withHeard(LiveMap kept, HeardText heard, LiveMap empty) throws IOException {
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        kept.write(copy);
        empty.read(new ByteArrayInputStream(copy.toByteArray()));
        for (int f = 0; f < heard.files(); f++) if (empty.duration(f) == 0) empty.setDuration(f, heard.duration(f));
        int before = empty.snapshot().size(), taken = heard.fill(empty), found = empty.snapshot().size() - before;
        return found > 0 && AddedText.belong(taken, found) ? empty : kept;
    }
}
