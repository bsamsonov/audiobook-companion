package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderInsides;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** APP-13: a book that does not open is told about in the words of the app. */
final class OpenTroubleTest {
    public static void main(String[] args) {
        eq(R.string.library_folder_loading, OpenTrouble.why(new BookDocuments.FolderLoadingException()));
        eq(R.string.book_folder_missing, OpenTrouble.why(new BookDocuments.MissingFolderException(null)));
        // The provider refuses a folder inside the library that is not there any more
        eq(R.string.book_folder_missing, OpenTrouble.why(new BookDocuments.MissingFolderException(new SecurityException("no"))));
        eq(R.string.no_audio, OpenTrouble.why(FolderInsides.noAudio()));
        eq(R.string.book_no_access, OpenTrouble.why(new SecurityException("Permission Denial")));
        eq(R.string.book_no_access, OpenTrouble.why(new IOException(new SecurityException("Permission Denial"))));
        for (Throwable e : List.of(new IOException("EIO (I/O error)"), new IOException("Incomplete folder listing"), new IOException(),
                new IllegalStateException("Unknown URI content://provider/tree"), new NullPointerException())) {
            eq(R.string.book_unread, OpenTrouble.why(e));
        }
        // LIB-20: a folder just chosen is not called a book, and one without audio is named
        eq("Books", new BookDocuments.NoAudioException("Books").folder);
        eq(R.string.folder_no_audio_hint, OpenTrouble.whyChosen(new BookDocuments.NoAudioException("Books")));
        eq(R.string.library_folder_loading, OpenTrouble.whyChosen(new BookDocuments.FolderLoadingException()));
        eq(R.string.folder_unread, OpenTrouble.whyChosen(new SecurityException("Permission Denial")));
        eq(R.string.folder_unread, OpenTrouble.whyChosen(new BookDocuments.MissingFolderException(null)));
        eq(R.string.folder_unread, OpenTrouble.whyChosen(new IOException("EIO (I/O error)")));
        // LIB-18: in the window about a book of the list the reason is a sentence of its own
        eq("Its folder was moved. Choose it again.", OpenTrouble.alone("its folder was moved. Choose it again."));
        eq("\u0415\u0451", OpenTrouble.alone("\u0435\u0451"));
        eq("The folder is still loading.", OpenTrouble.alone("The folder is still loading."));
        eq("", OpenTrouble.alone(""));
        Locale own = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr"));   // the app has no Turkish text and shows the English one
        eq("Its folder was moved.", OpenTrouble.alone("its folder was moved."));
        Locale.setDefault(own);
        file();
        System.out.println("OpenTroubleTest: OK");
    }

    /** LIB-18: a book without audio is a file, and the reason speaks of a file. */
    private static void file() {
        eq(R.string.book_file_broken, OpenTrouble.whyFile(new AloudBook.UnreadException(true, new IOException())));
        eq(R.string.book_file_missing, OpenTrouble.whyFile(new AloudBook.UnreadException(false, new java.io.FileNotFoundException())));
        eq(R.string.book_file_missing, OpenTrouble.whyFile(new java.io.FileNotFoundException()));
        eq(R.string.book_file_missing, OpenTrouble.whyFile(new BookDocuments.MissingFolderException(null)));
        eq(R.string.book_no_access, OpenTrouble.whyFile(new SecurityException("Permission Denial")));
        eq(R.string.book_no_access, OpenTrouble.whyFile(new AloudBook.UnreadException(false, new SecurityException("no"))));
        eq(R.string.library_folder_loading, OpenTrouble.whyFile(new BookDocuments.FolderLoadingException()));
        eq(R.string.book_file_unread, OpenTrouble.whyFile(new IOException("EIO (I/O error)")));
        eq(R.string.book_file_unread, OpenTrouble.whyFile(new AloudBook.UnreadException(false, null)));
        eq(R.string.book_file_unread, OpenTrouble.whyFile(FolderInsides.noAudio()));
    }
}
