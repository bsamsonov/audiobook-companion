package io.github.bsamsonov.audiobookcompanion;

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

    /** The reason without the words of R.string.book_failed before it. */
    static String sentence(String why) { return why.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + why.substring(1); }
}
