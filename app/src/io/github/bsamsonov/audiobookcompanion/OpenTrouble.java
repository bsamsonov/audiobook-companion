package io.github.bsamsonov.audiobookcompanion;

import java.util.Locale;

/** What the reader is told when a book does not open. The message of an exception is for programmers and can be in any language. */
final class OpenTrouble {
    private OpenTrouble() {}

    /** The string that goes into R.string.book_failed. */
    static int why(Throwable e) {
        if (e instanceof BookDocuments.FolderLoadingException) return R.string.library_folder_loading;
        if (e instanceof BookDocuments.MissingFolderException) return R.string.book_folder_missing;
        if (e instanceof BookDocuments.NoAudioException) return R.string.no_audio;
        // After a new installation Android brings the settings back, but not the access to the folders
        if (e instanceof SecurityException || e.getCause() instanceof SecurityException) return R.string.book_no_access;
        return R.string.book_unread;
    }

    /** The same about a book without audio, which is a file. */
    static int whyFile(Throwable e) {
        if (e instanceof AloudBook.UnreadException unread && unread.broken) return R.string.book_file_broken;
        Throwable cause = e instanceof AloudBook.UnreadException ? e.getCause() : e;
        if (cause instanceof BookDocuments.MissingFolderException || cause instanceof java.io.FileNotFoundException) return R.string.book_file_missing;
        int why = cause == null ? R.string.book_unread : why(cause);
        return why == R.string.book_no_access || why == R.string.library_folder_loading ? why : R.string.book_file_unread;
    }

    /** The same about a folder just chosen, which may be no book: a sentence of its own. */
    static int whyChosen(Throwable e) {
        int why = why(e);
        return why == R.string.no_audio ? R.string.folder_no_audio_hint
                : why == R.string.library_folder_loading ? why
                : R.string.folder_unread;
    }

    /** A reason of {@link #why} on its own, in a window: there it does not go on after "Cannot open the book:". The text may be English on a Turkish phone. */
    static String alone(String why) {
        if (why.isEmpty()) return why;
        int first = why.offsetByCodePoints(0, 1);
        return why.substring(0, first).toUpperCase(Locale.ROOT) + why.substring(first);
    }
}
