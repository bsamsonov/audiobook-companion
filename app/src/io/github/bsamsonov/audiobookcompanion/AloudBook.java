package io.github.bsamsonov.audiobookcompanion;

import android.content.ContentResolver;
import android.net.Uri;
import android.util.Log;

import io.github.bsamsonov.listenreadfolder.AloudPlace;
import io.github.bsamsonov.listenreadfolder.AloudText;
import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.FolderText;
import io.github.bsamsonov.listenreadheard.Sentences;
import io.github.bsamsonov.listenreadkit.text.Book;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * A book without audio as it was read from its file.
 *
 * @param file   as its folder tells of it, null if the folder was not read
 * @param folder where the file of the place is kept, null for a book chosen as a file: Android gives nothing around it
 * @param look   the place in the folder, null if the folder was not read
 */
record AloudBook(Book book, Sentences sentences, AloudText text, String name, BookDocuments.Document file, FolderCopy.Folder folder, Look look) {
    /** document: the ID of the file of the place, null if there is none. */
    record Look(String document, AloudPlace.Found found) {}

    static final class UnreadException extends IOException {
        final boolean broken;

        UnreadException(boolean broken, Throwable cause) {
            super("Cannot read the book", cause);
            this.broken = broken;
        }
    }

    /** Off the main thread. */
    static AloudBook read(ContentResolver cr, Uri access, Uri parent) throws IOException {
        String name = BookDocuments.name(cr, access);
        FolderText.Result read = FolderText.read(() -> cr.openInputStream(access), name);
        if (read.book() == null) throw new UnreadException(read.state() == FolderText.State.BROKEN, read.error());
        FolderCopy.Folder folder = parent == null ? null : new DocumentFolder(cr, parent, List.of(), null);
        BookDocuments.Document file = null;
        Look look = null;
        if (folder != null) {
            try {
                List<FolderCopy.Document> files = folder.list();
                file = file(files, BookDocuments.documentId(access));
                look = look(folder, files, name);
            } catch (IOException e) {   // the book opens at the place of the phone
                Log.w("AudiobookCompanion", "folder of a book without audio: " + Trace.of(e));
            }
        }
        return new AloudBook(read.book(), read.sentences(), new AloudText(read.book()), name, file, folder, look);
    }

    static BookDocuments.Document file(List<FolderCopy.Document> files, String id) {
        for (FolderCopy.Document d : files) if (d.id().equals(id)) return d.file();
        return null;
    }

    static Look look(FolderCopy.Folder folder, List<FolderCopy.Document> files, String name) throws IOException {
        String place = AloudPlace.fileName(name);
        for (FolderCopy.Document d : files) if (d.name().equals(place)) return new Look(d.id(), AloudPlace.parse(folder.read(d.id())));
        return new Look(null, null);
    }

    /** Beside the book, in the place of the file that was found. */
    static void write(FolderCopy.Folder folder, Look look, String name, AloudPlace place) throws IOException {
        String document = look.document, file = AloudPlace.fileName(name);
        if (document == null) {
            document = folder.create(file, "application/octet-stream");
            Look made = look(folder, folder.list(), name);
            if (!document.equals(made.document)) {
                folder.delete(document);
                throw new IOException("Unexpected name of the place");
            }
        }
        folder.write(document, place.bytes());
        if (!new String(folder.read(document), StandardCharsets.UTF_8).equals(new String(place.bytes(), StandardCharsets.UTF_8))) throw new IOException("Incomplete place");
    }
}
