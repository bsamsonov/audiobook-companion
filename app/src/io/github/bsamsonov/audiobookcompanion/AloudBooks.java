package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Which files of a folder are books without audio. */
final class AloudBooks {
    private AloudBooks() {}

    /**
     * The texts of a folder without audio; of the same book in several formats the best one, as a book with audio has it. A text
     * beside audio is the text of that audio. The files that lie in the folder of books itself are asked with {@code library}:
     * audio beside them is not their sound.
     */
    static List<BookDocuments.Document> of(List<BookDocuments.Document> files, boolean library) {
        if (!library && files.stream().anyMatch(BookDocuments::audio)) return List.of();
        Map<String, BookDocuments.Document> books = new LinkedHashMap<>();
        for (BookDocuments.Document d : files) {
            if (BookDocuments.textRank(d) == 99 || d.size() == 0) continue;
            books.merge(AloudPlace.baseName(d.name()).toLowerCase(Locale.ROOT), d,
                    (a, b) -> BookDocuments.textRank(b) < BookDocuments.textRank(a) ? b : a);
        }
        return new ArrayList<>(books.values());
    }
}
