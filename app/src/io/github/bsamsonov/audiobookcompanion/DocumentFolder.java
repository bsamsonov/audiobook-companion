package io.github.bsamsonov.audiobookcompanion;

import android.content.ContentResolver;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadfolder.OpenedBook;
import io.github.bsamsonov.listenreadfolder.OwnCopy;
import io.github.bsamsonov.listenreadfolder.TextChange;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static android.provider.DocumentsContract.Document.*;

/** The folder of a book, with the document IDs returned by the storage provider. */
final class DocumentFolder implements OpenedBook.Folder {
    private final ContentResolver cr;
    private final Uri tree;
    private final List<String> audio;
    /** The text file the book was read from, and whether it is our copy of the added text, or one is being made. */
    private final OwnCopy own;

    /** audio: the names of the audio files of the book. */
    DocumentFolder(ContentResolver cr, Uri tree, List<String> audio, BookDocuments.Document text) {
        this.cr = cr;
        this.tree = tree;
        this.audio = List.copyOf(audio);
        own = new OwnCopy(text);
    }

    @Override public void own(FolderCopy.Document copy) { own.own(copy); }

    /** The text file the book was read from, as it was then; null if there was none. */
    BookDocuments.Document text() { return own.text(); }

    /** The same file, told in another way, see {@link TextChange#settled}. */
    void text(BookDocuments.Document text) { own.text(text); }

    /** A copy of the added text is going to be made; {@link #own} or {@link #copyEnded} follows. */
    void copying() { own.copying(); }

    void copyEnded() { own.ended(); }

    /** The added text is going to be removed; false if it is being removed already. {@link #removed} follows. */
    boolean removing() { return own.removing(); }

    void removed() { own.removed(); }

    /** What tells whether the book is to be read again, for a list of the folder that has come to the screen; null: nothing. asked: see {@link OwnCopy}. */
    OwnCopy.View listedView(List<FolderCopy.Document> files, long asked) { return own.listed(files, asked); }

    private Uri uri(String id) { return BookDocuments.document(tree, id); }

    static List<FolderCopy.Document> listed(List<BookDocuments.Document> documents) {
        return documents.stream().map(d -> new FolderCopy.Document(d.id(), d.name(), d.mime(), d.modified(), d.size())).collect(Collectors.toList());
    }

    @Override public List<FolderCopy.Document> list() throws IOException {
        try {
            List<FolderCopy.Document> files = new ArrayList<>();
            files.addAll(listed(BookDocuments.children(cr, tree)));
            // The audio is there at least; some providers answer with nothing when they cannot read the folder.
            if (files.isEmpty()) throw new IOException("The folder of the book is empty");
            return files;
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public boolean whole(List<FolderCopy.Document> files) {
        OwnCopy.View view = own.check(files);
        return TextChange.whole(view.opened(), view.files(), audio);
    }

    @Override public boolean sameText(List<FolderCopy.Document> files) {
        OwnCopy.View view = own.check(files);
        return !TextChange.changed(view.opened(), view.files(), audio);
    }

    @Override public boolean allAudio(List<FolderCopy.Document> files) { return TextChange.allAudio(files, audio); }

    @Override public InputStream open(String id) throws IOException {
        try {
            InputStream in = cr.openInputStream(uri(id));
            if (in == null) throw new IOException("Cannot read the document");
            return in;
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public void fill(String id, InputStream from) throws IOException {
        try (OutputStream out = cr.openOutputStream(uri(id), "wt")) {
            if (out == null) throw new IOException("Cannot write the document");
            byte[] piece = new byte[1 << 16];
            for (int n; (n = from.read(piece)) != -1;) out.write(piece, 0, n);
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public byte[] read(String id) throws IOException {
        try (InputStream in = cr.openInputStream(uri(id))) {
            if (in == null) throw new IOException("Cannot read the document");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
            return out.toByteArray();
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public String create(String name, String mime) throws IOException {
        try {
            Uri created = DocumentsContract.createDocument(cr, uri(BookDocuments.documentId(tree)), mime, name);
            if (created == null) throw new IOException("Cannot create the document");
            return DocumentsContract.getDocumentId(created);
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public void write(String id, byte[] bytes) throws IOException {
        try (OutputStream out = cr.openOutputStream(uri(id), "wt")) {
            if (out == null) throw new IOException("Cannot write the document");
            out.write(bytes);
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public String rename(String id, String name) throws IOException {
        try {
            Uri renamed = DocumentsContract.renameDocument(cr, uri(id), name);
            if (renamed == null) throw new IOException("Cannot rename the document");
            return DocumentsContract.getDocumentId(renamed);
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public void delete(String id) throws IOException {
        try {
            if (!DocumentsContract.deleteDocument(cr, uri(id))) throw new IOException("Cannot delete the document");
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    static boolean writeGrant(ContentResolver cr, Uri tree) {
        try {
            for (UriPermission grant : cr.getPersistedUriPermissions()) {
                Uri access = grant.getUri();
                if (grant.isWritePermission() && DocumentsContract.isTreeUri(access) && access.getAuthority().equals(tree.getAuthority())
                        && DocumentsContract.getTreeDocumentId(access).equals(DocumentsContract.getTreeDocumentId(tree))) return true;
            }
        } catch (RuntimeException ignored) {}
        return false;
    }

    @Override public boolean writable() throws IOException {
        try {
            if (!writeGrant(cr, tree)) return false;
            try (Cursor c = cr.query(uri(BookDocuments.documentId(tree)), new String[]{COLUMN_FLAGS}, null, null, null)) {
                if (c == null || !c.moveToFirst()) throw new IOException("Cannot read folder permissions");
                return (c.getInt(0) & FLAG_DIR_SUPPORTS_CREATE) != 0;
            }
        } catch (RuntimeException e) { throw new IOException(e); }
    }
}
