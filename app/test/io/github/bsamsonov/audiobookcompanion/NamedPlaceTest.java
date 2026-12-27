package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.LibraryCatalog;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class NamedPlaceTest {
    public static void main(String[] args) {
        List<String> names = List.of("c.mp3", "a.mp3", "b.mp3");
        eq(new BookPlaces.Place(2, 120), BookPlaces.resolve(1, 120, "b.mp3", 3, names));
        eq(new BookPlaces.Place(0, 120), BookPlaces.resolve(8, 120, "c.mp3", 3, names));
        eq(new BookPlaces.Place(1, 0), BookPlaces.resolve(1, 120, "deleted.mp3", 4, names));
        eq(new BookPlaces.Place(1, 120), BookPlaces.resolve(1, 120, "renamed.mp3", 3, names));
        eq(new BookPlaces.Place(0, 0), BookPlaces.resolve(8, 120, "deleted.mp3", 9, names));
        eq(new BookPlaces.Place(1, 120), BookPlaces.resolve(1, 120, null, 0, names));
        Map<String, Object> saved = new HashMap<>(Map.of("old.file", 8, "old.ms", 120L, "old.name", "c.mp3"));
        eq("old", LibraryCatalog.movedPositionSource(List.of("old"), saved, names));
        saved.put("copy.file", 0);
        saved.put("copy.ms", 120L);
        saved.put("copy.name", "c.mp3");
        eq(List.of("old", "copy"), LibraryCatalog.movedCopies(List.of("old", "copy"), saved, "old"));
        saved.put("old.file", 1);
        saved.put("old.name", "other.mp3");
        eq(null, LibraryCatalog.movedPositionSource(List.of("old"), saved, names));
        saved.remove("old.name");
        eq("old", LibraryCatalog.movedPositionSource(List.of("old"), saved, names));
        var id = new LibraryCatalog.Identity("provider", "folder");
        eq("old", LibraryCatalog.positionKey(id, "new", Map.of("old.name", "a.mp3"),
                key -> id));
        System.out.println("NamedPlaceTest: OK");
    }
}
