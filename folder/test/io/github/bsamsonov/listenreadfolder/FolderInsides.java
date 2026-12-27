package io.github.bsamsonov.listenreadfolder;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Function;

/** Access to the folder and its files from tests in other packages. */
public final class FolderInsides {
    private FolderInsides() {}

    public static final String PLACE_NAME = FolderPlace.NAME, TEXT_TEMP = TextCopy.TEMP;
    public static final Enum<?> SAVED = FolderCopy.Result.SAVED, NOTHING = FolderCopy.Result.NOTHING, GONE = FolderCopy.Result.GONE;

    public static FolderCopy.Document document(String id, String name) { return new FolderCopy.Document(id, name); }
    public static Enum<?> save(FolderCopy copy) throws IOException { return copy.save(); }
    public static File privateFile(File noBackup, File file, String suffix) { return FolderCopy.privateFile(noBackup, file, suffix); }
    public static void forget(FolderCopy copy) throws IOException { copy.forget(); }
    public static FolderPlace.Found parse(String document, byte[] bytes) { return FolderPlace.parse(document, bytes); }
    public static FolderPlace.Found read(FolderCopy.Folder folder) throws IOException { return FolderPlace.read(folder); }
    public static byte[] bytes(FolderPlace.Copy copy) { return copy.bytes(); }

    public static BookFiles.FolderKind folderKind(List<BookFiles.Document> files, Function<BookFiles.Document, List<BookFiles.Document>> children) {
        return BookFiles.folderKind(files, children);
    }

    public static SavedPlaces.Place resolve(int file, long ms, int count) { return SavedPlaces.resolve(file, ms, count); }
    public static BookFiles.NoAudioException noAudio() { return new BookFiles.NoAudioException(); }
    public static FolderCalls.NoAnswerException noAnswer() { return new FolderCalls.NoAnswerException(); }
    public static File mark(File dir, File noBackup) { return TextCopy.mark(dir, noBackup); }
    public static Phone phone(File noBackup) { return new Phone(noBackup); }
}
