package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.BookFiles;
import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.HeardText;
import io.github.bsamsonov.listenreadheard.Listened;
import io.github.bsamsonov.listenreadheard.LiveMap;

import android.content.ContentResolver;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.IntPredicate;

/** Access to the app from tests in the packages of its modules. */
public final class AppInsides {
    private AppInsides() {}

    public static final String TEXT = TextChangeTest.TEXT, OTHER = TextChangeTest.OTHER;

    public static LiveMap.Point next(Listened<?> live, int file, long ms, boolean playing, boolean visible, boolean working, IntPredicate broken) {
        return MapMaker.next(live, file, ms, playing, visible, working, broken);
    }

    public static void write(Listened<?> sound, File file, File noBackup) throws IOException {
        MapMaker.write(sound, file, noBackup);
    }

    public static LoadGeneration loadGeneration(String key) { return new LoadGeneration(key); }

    public static boolean isCurrent(LoadGeneration asked, LoadGeneration current, String selectedKey) {
        return asked.isCurrent(current, selectedKey);
    }

    public static FolderCopy.Folder documentFolder(ContentResolver cr, Uri tree, List<String> audio, BookFiles.Document text) {
        return new DocumentFolder(cr, tree, audio, text);
    }

    public static LiveMap map(String text) { return TextChangeTest.map(text); }
    public static HeardText heard(String text, int count) { return TextChangeTest.heard(text, count); }
    public static String text(String word, int count) { return TextChangeTest.text(word, count); }

    public static LiveMap addedMap(HeardText heard, BookWords words, File file) throws IOException {
        return AddedText.map(heard, words, file);
    }
}
