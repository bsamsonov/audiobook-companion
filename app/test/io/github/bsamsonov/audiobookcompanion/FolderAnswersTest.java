package io.github.bsamsonov.audiobookcompanion;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** PLACE-05, LIB-05: only a folder known to be gone gives its place away or is left out of the library in silence. */
final class FolderAnswersTest {
    private static final String PROVIDER = "com.android.externalstorage.documents";
    private static final LibraryCatalog.Identity LIBRARY = id("primary:Books"), BOOK = id("primary:Books/Emma"), OTHER = id("primary:Music");

    private static final Exception GONE = new BookDocuments.MissingFolderException(null);
    /** As it comes from another process: the class of the cause is lost. */
    private static final Exception GONE_TEXT = new IllegalArgumentException("Failed to determine if it is a child: java.io.FileNotFoundException: Missing file");
    private static final Exception REFUSED = new SecurityException("not a descendant");
    private static final List<Exception> TROUBLES = List.of(new IOException("network"), new IllegalStateException("provider died"),
            new BookDocuments.FolderLoadingException(), new FolderCalls.NoAnswerException(), new NullPointerException());

    private static LibraryCatalog.Identity id(String document) { return new LibraryCatalog.Identity(PROVIDER, document); }

    /** answers: what the provider says through each of the grants, null: the folder is there. */
    private static boolean exists(List<LibraryCatalog.Identity> grants, Exception... answers) {
        List<Integer> asked = new ArrayList<>();
        boolean there = FolderAnswers.exists(BOOK, grants, i -> {
            asked.add(i);
            if (answers[i] instanceof IOException e) throw e;
            if (answers[i] instanceof RuntimeException e) throw e;
        });
        for (int i : asked) eq(true, Set.of(BOOK, LIBRARY).contains(grants.get(i)));   // no other grant can show it
        return there;
    }

    public static void main(String[] args) {
        missing();
        for (LibraryCatalog.Identity grant : List.of(BOOK, LIBRARY)) {
            eq(true, exists(List.of(grant), (Exception) null));
            eq(false, exists(List.of(grant), GONE));
            eq(false, exists(List.of(grant), GONE_TEXT));
            for (Exception e : TROUBLES) eq(true, exists(List.of(grant), e));
        }
        // The provider refuses a missing folder inside the granted one; the granted one itself is refused for another reason
        eq(false, exists(List.of(LIBRARY), REFUSED));
        eq(true, exists(List.of(BOOK), REFUSED));
        severalGrants();
        library();
        System.out.println("FolderAnswersTest: OK");
    }

    private static void missing() {
        eq(true, FolderAnswers.missing(GONE));
        eq(true, FolderAnswers.missing(GONE_TEXT));
        eq(true, FolderAnswers.missing(new IOException("query", new RuntimeException(new FileNotFoundException()))));
        eq(false, FolderAnswers.missing(REFUSED));
        for (Exception e : TROUBLES) eq(false, FolderAnswers.missing(e));
    }

    private static void severalGrants() {
        List<LibraryCatalog.Identity> both = List.of(LIBRARY, BOOK);
        eq(false, exists(both, REFUSED, GONE));
        eq(true, exists(both, GONE, null));
        eq(true, exists(both, REFUSED, TROUBLES.get(0)));
        // Nothing shows the folder: the app cannot open it either
        eq(false, exists(List.of()));
        eq(false, exists(List.of(OTHER), (Exception) null));
        eq(false, exists(Arrays.asList(null, OTHER), null, null));
        eq(true, exists(Arrays.asList(null, BOOK), null, null));
    }

    private static void library() {
        eq(true, FolderAnswers.outlived(GONE, BOOK, OTHER, Set.of()));
        eq(true, FolderAnswers.outlived(GONE, BOOK, null, Set.of()));
        // The open book, or one the library has just listed, is to be told about
        eq(false, FolderAnswers.outlived(GONE, BOOK, BOOK, Set.of()));
        eq(false, FolderAnswers.outlived(GONE, BOOK, OTHER, Set.of(BOOK)));
        eq(false, FolderAnswers.outlived(REFUSED, BOOK, OTHER, Set.of()));
        for (Exception e : TROUBLES) eq(false, FolderAnswers.outlived(e, BOOK, OTHER, Set.of()));
    }
}
