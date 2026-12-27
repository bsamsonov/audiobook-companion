package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The list of the last visit comes back from the disk whole or not at all. */
final class KeptListTest {
    private static final LibraryCatalog.Entry
            HOLMES = new LibraryCatalog.Entry(new LibraryCatalog.Identity("docs", "primary:Books/holmes"), "content://docs/tree/holmes",
                    "content://key", "holmes", "The Adventures", "Arthur Conan Doyle", 12, 34),
            ODD = new LibraryCatalog.Entry(new LibraryCatalog.Identity("docs", "primary:Books/a\tb\\n.epub"), "content://docs/odd",
                    "key\\", "a\tb", "Two\nlines\r", "", Long.MAX_VALUE, 0, LibraryCatalog.Kind.TEXT, "content://docs/parent");

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("keptlist");
        File file = new File(dir.toFile(), "inside/books.tsv");
        String folder = "content://tree\ntrue";
        eq(null, KeptList.read(file, folder));

        KeptList.write(file, folder, "My\tbooks", List.of(HOLMES, ODD));
        eq(new KeptList("My\tbooks", List.of(HOLMES, ODD)), KeptList.read(file, folder));
        eq(null, KeptList.read(file, "content://tree\nfalse"));
        eq(1, file.getParentFile().list().length);   // nothing is left of the writing

        // Cut at any place, it is as if there were none
        byte[] whole = Files.readAllBytes(file.toPath());
        for (int n = 0; n < whole.length; n++) {
            Files.write(file.toPath(), java.util.Arrays.copyOf(whole, n));
            eq(null, KeptList.read(file, folder));
        }
        String text = new String(whole, StandardCharsets.UTF_8);
        for (String bad : List.of(text.replace("#books\t1", "#books\t2"), text.replace("AUDIO", "VIDEO"), text.replace("\t12\t", "\tx\t"),
                text.replace("\t12\t", "\t"), text.replace("#end", "#end\n#end"), text + "more")) {
            eq(false, bad.equals(text));
            Files.write(file.toPath(), bad.getBytes(StandardCharsets.UTF_8));
            eq(null, KeptList.read(file, folder));
        }

        // The next list takes its place, an empty one too
        KeptList.write(file, "other", "", List.of());
        eq(null, KeptList.read(file, folder));
        eq(new KeptList("", List.of()), KeptList.read(file, "other"));

        Files.delete(file.toPath());
        Files.delete(file.getParentFile().toPath());
        Files.delete(dir);
        System.out.println("KeptListTest: OK");
    }
}
