package io.github.bsamsonov.audiobookcompanion;

import android.content.ContentResolver;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import static android.provider.DocumentsContract.Document.*;

/** The folder of a book, with the document IDs returned by the storage provider. */
final class DocumentFolder implements FolderCopy.Folder {
    private final ContentResolver cr;
    private final Uri tree;
    private final List<String> audio;
    /** The text file the book was read from, as it was then; null if there was none. */
    volatile BookDocuments.Document text;

    /** audio: the names of the audio files of the book. */
    DocumentFolder(ContentResolver cr, Uri tree, List<String> audio, BookDocuments.Document text) {
        this.cr = cr;
        this.tree = tree;
        this.audio = List.copyOf(audio);
        this.text = text;
    }

    private Uri uri(String id) { return BookDocuments.document(tree, id); }

    @Override public List<FolderCopy.Document> list() throws IOException {
        try {
            List<FolderCopy.Document> files = new ArrayList<>();
            for (var d : BookDocuments.children(cr, tree)) files.add(new FolderCopy.Document(d.id(), d.name(), d.mime(), d.modified(), d.size()));
            // The audio is there at least; some providers answer with nothing when they cannot read the folder.
            if (files.isEmpty()) throw new IOException("The folder of the book is empty");
            return files;
        } catch (RuntimeException e) { throw new IOException(e); }
    }

    @Override public boolean whole(List<FolderCopy.Document> files) {
        return TextChange.whole(text, files, audio);
    }

    @Override public boolean sameText(List<FolderCopy.Document> files) { return !TextChange.changed(text, files, audio); }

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
