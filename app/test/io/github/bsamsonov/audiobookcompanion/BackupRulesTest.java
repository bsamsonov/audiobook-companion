package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class BackupRulesTest {
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("backup-rules").toFile();
        File files = new File(root, "files"), noBackup = new File(root, "no-backup");
        try {
            File map = new File(files, "livemap/book.tsv");
            eq(true, map.getParentFile().mkdirs());
            Files.writeString(map.toPath(), "keep");
            File legacy = new File(map.getPath() + ".mark");
            Files.writeString(legacy.toPath(), "saved");
            File temp = new File(map.getPath() + ".tmp");
            Files.writeString(temp.toPath(), "unfinished");
            FolderCopy.migrateLocalFiles(files, noBackup);
            File privateMark = FolderCopy.privateFile(noBackup, map, ".mark");
            eq(false, legacy.exists());
            eq(false, temp.exists());
            eq("saved", Files.readString(privateMark.toPath()));
            eq("keep", Files.readString(map.toPath()));
            FolderCopy.clearMark(map, noBackup);
            eq(false, privateMark.exists());

            var parser = DocumentBuilderFactory.newInstance().newDocumentBuilder();
            for (String rule : List.of("backup_rules", "data_extraction_rules")) {
                var doc = parser.parse(new File("res/xml/" + rule + ".xml"));
                var excludes = doc.getElementsByTagName("exclude");
                int model = 0, temporary = 0, own = 0;
                for (int i = 0; i < excludes.getLength(); i++) {
                    var element = (org.w3c.dom.Element) excludes.item(i);
                    eq("external", element.getAttribute("domain"));
                    if (element.getAttribute("path").equals("speech-model")) model++;
                    if (element.getAttribute("path").equals("words.tsv.tmp")) temporary++;
                    if (element.getAttribute("path").equals("own_translations.tsv.tmp")) own++;
                }
                int count = rule.equals("backup_rules") ? 1 : 2;
                eq(count, model);
                eq(count, temporary);
                eq(count, own);
                eq(count * 3, excludes.getLength());
                eq(0, doc.getElementsByTagName("include").getLength());
            }
        } finally {
            try (var paths = Files.walk(root.toPath())) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("BackupRulesTest: OK");
    }
}
