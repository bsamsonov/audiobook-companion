package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The list of "Books" as the last visit left it, in a file of the app: the first visit after a restart begins with it. The folder
 * is read all the same, so a file that is missing, damaged or of another version is only a longer wait.
 */
record KeptList(String name, List<LibraryCatalog.Entry> books) {
    private static final String HEAD = "#books\t1", END = "#end";
    private static final int FIELDS = 11;

    /** @param folder what the list is of, as {@link LibraryList#start} has it; null if there is no list of it */
    static KeptList read(File file, String folder) {
        try {
            String[] lines = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n", -1);
            String[] head = lines[0].split("\t", -1);
            if (head.length != 4 || !HEAD.equals(head[0] + "\t" + head[1]) || !folder.equals(HeardText.unescape(head[2]))) return null;
            int end = lines.length - 2;
            if (end < 1 || !lines[end].equals(END) || !lines[end + 1].isEmpty()) return null;
            List<LibraryCatalog.Entry> books = new ArrayList<>();
            for (int i = 1; i < end; i++) books.add(book(lines[i]));
            return new KeptList(HeardText.unescape(head[3]), List.copyOf(books));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static void write(File file, String folder, String name, List<LibraryCatalog.Entry> books) throws IOException {
        StringBuilder text = new StringBuilder(HEAD);
        line(text, folder, name);
        for (LibraryCatalog.Entry b : books) {
            text.append(b.kind().name());
            line(text, b.identity().authority(), b.identity().documentId(), b.access(), b.key(), b.folder(), b.title(), b.author(),
                    Long.toString(b.discovered()), Long.toString(b.modified()), b.parent() == null ? "" : b.parent());
        }
        text.append(END).append('\n');
        FolderCopy.writeFile(file, new File(file.getPath() + ".tmp"), text.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** The rest of a line. */
    private static void line(StringBuilder text, String... fields) {
        for (String field : fields) text.append('\t').append(HeardText.escape(field));
        text.append('\n');
    }

    private static LibraryCatalog.Entry book(String line) {
        String[] f = line.split("\t", -1);
        if (f.length != FIELDS) throw new IllegalArgumentException("Bad line");
        for (int i = 1; i < f.length; i++) f[i] = HeardText.unescape(f[i]);
        return new LibraryCatalog.Entry(new LibraryCatalog.Identity(f[1], f[2]), f[3], f[4], f[5], f[6], f[7],
                Long.parseLong(f[8]), Long.parseLong(f[9]), LibraryCatalog.Kind.valueOf(f[0]), f[10].isEmpty() ? null : f[10]);
    }
}
