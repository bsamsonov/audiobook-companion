package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.audiobookcompanion.AppInsides;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.function.Function;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class LibraryCatalogTest {
    public static void main(String[] args) {
        var a = new LibraryCatalog.Identity("provider", "books/a");
        var b = new LibraryCatalog.Identity("provider", "books/b");
        var foreign = new LibraryCatalog.Identity("other-provider", "books/a");
        // SAF exposes the same folder through different tree grants.
        Map<String, LibraryCatalog.Identity> identities = Map.of(
                "direct-a", a, "parent-a", a, "old-escaped-a", a,
                "direct-b", b, "parent-b", b, "foreign-a", foreign);
        Function<String, LibraryCatalog.Identity> identityOf = identities::get;
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("old-escaped-a.file", 2);
        prefs.put("old-escaped-a.ms", 12345L);
        prefs.put("direct-b.file", 0);
        prefs.put("direct-b.ms", 6789L);
        prefs.put("foreign-a.file", 5);
        prefs.put("foreign-a.ms", 42L);
        String keyA = LibraryCatalog.positionKey(a, "direct-a", prefs, identityOf);
        String keyB = LibraryCatalog.positionKey(b, "direct-b", prefs, identityOf);
        eq("old-escaped-a", keyA);
        eq("direct-b", keyB);
        eq("foreign-a", LibraryCatalog.positionKey(foreign, "foreign-a", prefs, identityOf));
        eq(new LibraryCatalog.Progress(2, 12345, true, 0), LibraryCatalog.progress(prefs, keyA));
        eq(new LibraryCatalog.Progress(0, 6789, true, 0), LibraryCatalog.progress(prefs, keyB));
        // Reopening through another grant keeps writing to the same key.
        prefs.put(keyA + ".ms", 13579L);
        eq(keyA, LibraryCatalog.positionKey(a, "direct-a", prefs, identityOf));
        eq(13579L, LibraryCatalog.progress(prefs, keyA).ms());
        eq(6789L, LibraryCatalog.progress(prefs, keyB).ms());
        // New books use the canonical position namespace regardless of access URI.
        Map<String, Object> fresh = new HashMap<>();
        eq("direct-a", LibraryCatalog.positionKey(a, "direct-a", fresh, identityOf));
        fresh.put("direct-a.file", 0);
        fresh.put("direct-a.ms", 500L);
        eq("direct-a", LibraryCatalog.positionKey(a, "direct-a", fresh, identityOf));

        var bookA = new LibraryCatalog.Entry(a, "parent-a", keyA, "voice-alpha", "Same title",
                "Alice North", 1, 10);
        var bookB = new LibraryCatalog.Entry(b, "parent-b", keyB, "voice-beta", "Same title",
                "Bob South", 1, 20);
        var bookC = new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", "c"), "c", "c",
                "new-old-file", "Другой роман", "Анна", 20, 1);
        var bookD = new LibraryCatalog.Entry(new LibraryCatalog.Identity("provider", "d"), "d", "d",
                "older-new-file", "New", "", 10, 100);
        var all = List.of(bookA, bookB, bookC, bookD);
        prefs.put(keyA + ".opened", 2L);
        prefs.put(keyB + ".opened", 4L);
        eq(List.of(bookC, bookD, bookB, bookA), LibraryCatalog.visible(all, null, "", prefs));
        eq(List.of(bookA, bookC, bookD, bookB), LibraryCatalog.visible(all, a, "", prefs));
        eq(List.of(bookB, bookA), LibraryCatalog.visible(all, null, " same  TITLE ", prefs));
        eq(List.of(bookA), LibraryCatalog.visible(all, null, "north ALPHA", prefs));
        eq(List.of(bookB), LibraryCatalog.visible(all, null, "voice-beta", prefs));
        eq(List.of(bookC), LibraryCatalog.visible(all, null, "АННА роман", prefs));
        eq(List.of(), LibraryCatalog.visible(all, null, "missing", prefs));
        eq(new LibraryCatalog.Progress(0, 0, false, 0), LibraryCatalog.progress(prefs, "c"));

        var first = AppInsides.loadGeneration("parent-a");
        var second = AppInsides.loadGeneration("parent-b");
        var third = AppInsides.loadGeneration("direct-a");
        eq(false, AppInsides.isCurrent(first, second, "parent-b"));
        eq(false, AppInsides.isCurrent(first, third, "direct-a"));
        eq(false, AppInsides.isCurrent(second, third, "direct-a"));
        eq(true, AppInsides.isCurrent(third, third, "direct-a"));
        movedPositions();
        System.out.println("LibraryCatalogTest: ok");
    }

    private static void movedPositions() {
        String prefix = "content://provider/tree/";
        String current = prefix + "primary%3ABooks_English%2F%D0%9A%D0%BD%D0%B8%D0%B3%D0%B0%20%2B%20A%2520";
        String nested = prefix + "primary%3ABooks%2FSeries%20(1)%2FКнига%20+%20A%2520";
        String single = prefix + "primary%3AКнига%20+%20A%2520";
        String foreign = nested.replace("://provider/", "://other-provider/");
        String different = nested.replace("Книга", "книга");
        String similar = nested.replace("A%2520", "A%20");
        Map<String, Object> prefs = new HashMap<>();
        prefs.put(nested + ".file", 1);
        prefs.put(nested + ".ms", 123L);
        prefs.put(nested + ".opened", 10L);
        eq(nested, moved(current, prefs, 2));
        eq(null, moved(current, prefs, 1));  // the saved index equals the number of files
        prefs.put(nested + ".file", -1);
        eq(null, moved(current, prefs, 2));
        prefs.put(nested + ".file", 0);
        prefs.put(nested + ".ms", 0L);
        prefs.remove(nested + ".opened");
        eq(null, moved(current, prefs, 2));  // no visit and no progress
        prefs.put(nested + ".file", 1);
        eq(nested, moved(current, prefs, 2));  // a place in a later file, even at its beginning
        prefs.remove(nested + ".file");
        prefs.put(nested + ".ms", 123L);
        eq(nested, moved(current, prefs, 2));  // only milliseconds were saved

        prefs.put(single + ".opened", 20L);
        prefs.put(foreign + ".opened", 100L);
        prefs.put(different + ".opened", 100L);
        prefs.put(similar + ".opened", 100L);
        eq(single, moved(current, prefs, 2));  // a more recent visit to a one-component document ID
        prefs.put(nested + ".opened", 20L);
        eq(null, moved(current, prefs, 2));  // same last visit
        prefs.put(nested + ".opened", 30L);
        eq(nested, moved(current, prefs, 2));
        prefs.remove(nested + ".opened");
        prefs.remove(single + ".opened");
        prefs.put(single + ".ms", 1L);
        eq(null, moved(current, prefs, 2));  // two positions without visit dates
        prefs.put(single + ".opened", 40L);
        prefs.put(single + ".file", 2);
        eq(null, moved(current, prefs, 2));  // the latest source is incompatible
        prefs.remove(single + ".file");
        eq(single, moved(current, prefs, 2));

        prefs.put(current + ".file", 0);
        eq(null, moved(current, prefs, 2));
        prefs.remove(current + ".file");
        prefs.put(current + ".opened", 1L);
        eq(null, moved(current, prefs, 2));
        prefs.remove(current + ".opened");
        String legacy = current.replace("%D0%9A%D0%BD%D0%B8%D0%B3%D0%B0", "Книга");
        prefs.put(legacy + ".ms", 0L);
        eq(legacy, LibraryCatalog.positionKey(treeIdentity(current), current, prefs, LibraryCatalogTest::treeIdentity));
        eq(null, moved(current, prefs, 2));
        prefs.remove(legacy + ".ms");
        prefs.put(legacy + ".opened", 5L);
        eq(legacy, LibraryCatalog.positionKey(treeIdentity(current), current, prefs, LibraryCatalogTest::treeIdentity));
        eq(null, moved(current, prefs, 2));
        eq(null, moved(current, Map.of(foreign + ".ms", 1L, different + ".ms", 1L, similar + ".ms", 1L), 2));

        // Moved twice and not opened in between: two equal places are one
        String first = prefix + "primary%3AOne%2FTale", second = prefix + "primary%3ATwo%2FTale", third = prefix + "primary%3AThree%2FTale";
        Map<String, Object> twice = new HashMap<>(Map.of(first + ".file", 1, first + ".ms", 900L, first + ".opened", 7L,
                second + ".file", 1, second + ".ms", 900L, second + ".opened", 7L));
        eq(true, moved(third, twice, 2) != null);
        eq(Set.of(first, second), Set.copyOf(LibraryCatalog.movedCopies(List.of(first, second), twice, first)));
        twice.put(second + ".ms", 901L);
        eq(null, moved(third, twice, 2));
        // A folder that is still there has not moved
        twice.put(second + ".opened", 8L);
        eq(second, moved(third, twice, 2));
        eq(first, moved(third, twice, 2, second));
        twice.put(second + ".file", 5);
        eq(null, moved(third, twice, 2));
        eq(first, moved(third, twice, 2, second));   // whatever its place is
        // A place that went to the new folder is not given again, until the old folder is opened
        twice.put(first + ".moved", 7L);
        eq(null, moved(third, twice, 2, second));
        twice.put(first + ".opened", 9L);
        eq(first, moved(third, twice, 2, second));
        // The folder came back and was not opened yet: the place comes back with it
        twice.put(first + ".opened", 7L);
        twice.put(second + ".file", 0);
        eq(second, moved(first, twice, 2));
        eq(List.of(second), LibraryCatalog.movedCopies(List.of(first, second), twice, second));
        eq(null, moved(first, twice, 2, second));
        twice.put(second + ".opened", 6L);
        eq(null, moved(first, twice, 2));   // its own place is newer
        twice.put(second + ".opened", 7L);
        eq(second, moved(first, twice, 2));
        twice.put(first + ".opened", 9L);
        eq(null, moved(first, twice, 2));
        // The roots of two volumes have no name in common
        eq(null, moved(prefix + "1234-5678%3A", Map.of(prefix + "9ABC-DEF0%3A.ms", 5L), 2));

        var root = treeIdentity(prefix + "primary%3ABooks");
        eq(true, LibraryCatalog.inside(treeIdentity(nested), root));
        eq(false, LibraryCatalog.inside(treeIdentity(current), root));
        eq(false, LibraryCatalog.inside(treeIdentity(foreign), root));
        eq(true, LibraryCatalog.inside(treeIdentity(single), treeIdentity(prefix + "primary%3A")));
    }

    private static String moved(String key, Map<String, ?> prefs, int audioCount, String... present) {
        List<String> candidates = LibraryCatalog.movedCandidates(treeIdentity(key), key, prefs, LibraryCatalogTest::treeIdentity);
        candidates.removeAll(List.of(present));
        List<String> names = java.util.stream.IntStream.range(0, audioCount).mapToObj(i -> i + ".mp3").toList();
        return LibraryCatalog.movedPositionSource(candidates, prefs, names);
    }

    // The provider supplies decoded document IDs, including escaped slashes, spaces and Unicode.
    private static LibraryCatalog.Identity treeIdentity(String key) {
        URI uri = URI.create(key);
        return new LibraryCatalog.Identity(uri.getAuthority(), uri.getPath().substring("/tree/".length()));
    }
}
