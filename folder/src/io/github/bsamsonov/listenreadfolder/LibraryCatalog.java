package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadkit.core.BookList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static io.github.bsamsonov.listenreadfolder.SavedPlaces.*;

/** Identity, position keys and presentation order independent of Android's document provider. */
public final class LibraryCatalog {
    public record Identity(String authority, String documentId) {}

    public enum Kind { AUDIO, TEXT }

    /** parent: the access of the folder a book without audio lies in, its place is kept there; null for a book with audio. */
    public record Entry(Identity identity, String access, String key, String folder, String title,
                 String author, long discovered, long modified, Kind kind, String parent) {
        /** A folder with audio. */
        public Entry(Identity identity, String access, String key, String folder, String title, String author, long discovered, long modified) {
            this(identity, access, key, folder, title, author, discovered, modified, Kind.AUDIO, null);
        }
    }

    public record Progress(int file, long ms, boolean saved, long opened) {}

    /** Titles and folder names that more than one book has. */
    public record Repeated(Set<String> titles, Set<String> folders) {
        public static Repeated of(List<Entry> books) {
            return new Repeated(repeated(books, Entry::title), repeated(books, Entry::folder));
        }

        private static Set<String> repeated(List<Entry> books, Function<Entry, String> name) {
            Map<String, Identity> first = new HashMap<>();
            Set<String> repeated = new HashSet<>();
            for (Entry book : books) {
                Identity other = first.putIfAbsent(name.apply(book), book.identity);
                if (other != null && !other.equals(book.identity)) repeated.add(name.apply(book));
            }
            return repeated;
        }
    }

    private LibraryCatalog() {}

    /** Under the title: author and folder; the folder goes first where it tells books apart, as the end of the line may be cut. */
    public static String details(Entry book, Repeated repeated, BookList.Sort sort) {
        String folder = !repeated.folders.contains(book.folder) ? book.folder : path(book);
        if (folder.equals(book.title)) folder = "";
        boolean folderFirst = sort == BookList.Sort.FOLDER || repeated.titles.contains(book.title);
        String first = folderFirst ? folder : book.author, second = folderFirst ? book.author : folder;
        return first.isEmpty() ? second : second.isEmpty() ? first : first + " · " + second;
    }

    /** Where the book is, for one of several folders of one name. Only the ids of the phone's own files hold a path: "primary:Books/Emma". */
    private static String path(Entry book) {
        String id = book.identity.documentId;
        int volume = id.indexOf(':');
        if (!book.identity.authority.equals("com.android.externalstorage.documents") || volume < 0)
            return book.folder + " · " + book.identity.authority + "/" + id;
        String path = id.substring(volume + 1);
        return id.startsWith("primary:") ? path : id.substring(0, volume) + "/" + path;
    }

    /**
     * Keep the original preference key when a folder was previously opened through a different grant.
     * The canonical key is only a preference namespace; it never grants access to a document.
     */
    public static String positionKey(Identity id, String canonical, Map<String, ?> prefs,
                              Function<String, Identity> identityOf) {
        if (hasPosition(prefs, canonical)) return canonical;
        String legacy = null, visited = null;
        for (String name : prefs.keySet()) {
            if (!positionField(name)) continue;
            String key = name.substring(0, name.lastIndexOf('.'));
            if (!id.equals(identityOf.apply(key))) continue;
            if (name.endsWith(OPENED)) {
                if (visited == null || key.compareTo(visited) < 0) visited = key;
            } else if (legacy == null || key.compareTo(legacy) < 0) {
                legacy = key;
            }
        }
        if (legacy != null) return legacy;
        return visited == null || prefs.containsKey(canonical + OPENED) ? canonical : visited;
    }

    private static boolean positionField(String name) {
        return name.endsWith(FILE) || name.endsWith(MS) || name.endsWith(OPENED) || name.endsWith(NAME);
    }

    /** The keys of other folders with the same own name whose place a folder without one can take, unless they are still there. */
    public static List<String> movedCandidates(Identity id, String key, Map<String, ?> prefs, Function<String, Identity> identityOf) {
        if (ownName(id).isEmpty()) return new ArrayList<>();   // the root of a volume
        if (!movedAway(prefs, key) && (hasPosition(prefs, key) || prefs.containsKey(key + OPENED))) return new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> candidates = new ArrayList<>();
        long own = progress(prefs, key).opened;   // a folder that came back takes only a newer place
        for (String name : prefs.keySet()) {
            if (!positionField(name)) continue;
            String candidate = name.substring(0, name.lastIndexOf('.'));
            if (!seen.add(candidate) || movedAway(prefs, candidate)) continue;
            Identity other = identityOf.apply(candidate);
            if (id.equals(other)) return new ArrayList<>();
            if (other == null || !id.authority.equals(other.authority) || !ownName(id).equals(ownName(other))) continue;
            Progress p = progress(prefs, candidate);
            if (p.opened >= own && (p.opened > 0 || p.file != 0 || p.ms != 0)) candidates.add(candidate);
        }
        return candidates;
    }

    /** The place went to the new folder of the book, and the old folder has not been opened since. */
    private static boolean movedAway(Map<String, ?> prefs, String key) {
        return prefs.get(key + MOVED) instanceof Long moved && moved == progress(prefs, key).opened;
    }

    /** The candidate of the last visit, null if it is not clear or does not suit the book. */
    public static String movedPositionSource(List<String> candidates, Map<String, ?> prefs, List<String> audioNames) {
        String best = null;
        long newest = 0;
        boolean tied = false;
        for (String candidate : candidates) {
            Progress p = progress(prefs, candidate);
            if (best == null || p.opened > newest) {
                best = candidate;
                newest = p.opened;
                tied = false;
            } else if (p.opened == newest && !samePlace(prefs, candidate, best)) {   // a folder moved twice left two equal places
                tied = true;
            }
        }
        if (best == null || tied) return null;
        if (prefs.get(best + NAME) instanceof String name) return audioNames.contains(name) ? best : null;
        if (prefs.containsKey(best + FILE)) {
            Object file = prefs.get(best + FILE);
            if (!(file instanceof Integer index) || index < 0 || index >= audioNames.size()) return null;
        }
        return best;
    }

    /** The source and its equal copies: a folder that moved twice before the places were marked left them. */
    public static List<String> movedCopies(List<String> candidates, Map<String, ?> prefs, String source) {
        Progress p = progress(prefs, source);
        List<String> copies = new ArrayList<>(candidates);
        copies.removeIf(candidate -> progress(prefs, candidate).opened != p.opened || !samePlace(prefs, candidate, source));
        return copies;
    }

    private static boolean samePlace(Map<String, ?> prefs, String first, String second) {
        Progress a = progress(prefs, first), b = progress(prefs, second);
        Object firstName = prefs.get(first + NAME), secondName = prefs.get(second + NAME);
        boolean sameFile = firstName == null && secondName == null ? a.file == b.file
                : java.util.Objects.equals(firstName, secondName);
        return sameFile && a.ms == b.ms;
    }

    private static String ownName(Identity id) {
        String document = id.documentId;
        int slash = document.lastIndexOf('/');
        return document.substring((slash >= 0 ? slash : document.indexOf(':')) + 1);
    }

    static boolean inside(Identity folder, Identity root) {
        if (root == null || !folder.authority.equals(root.authority)) return false;
        String prefix = root.documentId;
        if (!prefix.endsWith(":") && !prefix.endsWith("/")) prefix += "/";
        return folder.documentId.startsWith(prefix) && !folder.equals(root);
    }

    static Progress progress(Map<String, ?> prefs, String key) {
        return SavedPlaces.progress(prefs, key);
    }

    static List<Entry> visible(List<Entry> books, Identity current, String query, Map<String, ?> prefs) {
        return visible(books, current, query, prefs, BookList.Sort.NEW);
    }

    public static List<Entry> visible(List<Entry> books, Identity current, String query, Map<String, ?> prefs,
                               BookList.Sort sort) {
        return BookList.visible(books, query, b -> b.title + " " + b.author + " " + b.folder,
                b -> b.identity.equals(current), order(sort, prefs));
    }

    private static Comparator<Entry> order(BookList.Sort sort, Map<String, ?> prefs) {
        Comparator<String> names = BookList.names();
        Comparator<Entry> title = Comparator.comparing(Entry::title, names);
        Comparator<Entry> modified = Comparator.comparingLong(Entry::modified).reversed();
        Comparator<Entry> order = switch (sort) {
            // Unread books newest first; previously opened books newest visit first.
            case NEW -> Comparator.comparing((Entry b) -> progress(prefs, b.key).saved || progress(prefs, b.key).opened != 0)
                    .thenComparing(Comparator.comparingLong((Entry b) -> {
                        Progress p = progress(prefs, b.key);
                        return p.opened == 0 ? b.discovered : p.opened;
                    }).reversed())
                    .thenComparing(modified)
                    .thenComparing(b -> b.title, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(b -> b.folder, String.CASE_INSENSITIVE_ORDER);
            case OPENED -> Comparator.comparingLong((Entry b) -> progress(prefs, b.key).opened).reversed()
                    .thenComparing(title);
            case TITLE -> title.thenComparing(Entry::author, names);
            case AUTHOR -> Comparator.comparing(Entry::author, names).thenComparing(title);
            case FOLDER -> Comparator.comparing(Entry::folder, names);
            // The first scan gives all books one date.
            case ADDED -> Comparator.comparingLong(Entry::discovered).reversed().thenComparing(modified)
                    .thenComparing(title);
        };
        return order.thenComparing(Entry::key);
    }
}
