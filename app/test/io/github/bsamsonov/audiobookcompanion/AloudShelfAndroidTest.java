package io.github.bsamsonov.audiobookcompanion;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/**
 * ALOUD-14: reading aloud is turned off while a book without audio is asked for. The addresses of Android only throw in android.jar,
 * so the two classes that read them are replaced here, and the app is loaded again on top of them.
 */
final class AloudShelfAndroidTest {
    private static final String URI = """
            package android.net;
            public class Uri {
                private final java.net.URI uri;
                private Uri(String s) { uri = java.net.URI.create(s); }
                public static Uri parse(String s) { return new Uri(s); }
                public String getScheme() { return uri.getScheme(); }
                public String getAuthority() { return uri.getAuthority(); }
                public java.util.List<String> getPathSegments() { return java.util.List.of(uri.getPath().substring(1).split("/")); }
                @Override public String toString() { return uri.toString(); }
            }
            """;
    private static final String CONTRACT = """
            package android.provider;
            import android.net.Uri;
            public class DocumentsContract {
                public static boolean isTreeUri(Uri u) { return u.getPathSegments().get(0).equals("tree"); }
                public static String getTreeDocumentId(Uri u) { return u.getPathSegments().get(1); }
                public static String getDocumentId(Uri u) { return u.getPathSegments().get(3); }
                public static Uri buildTreeDocumentUri(String authority, String id) {
                    return Uri.parse("content://" + authority + "/tree/" + id);
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("shelf");
        List<String> javac = new ArrayList<>(List.of("-d", dir.toString()));
        for (String[] source : new String[][]{{"Uri.java", URI}, {"DocumentsContract.java", CONTRACT}}) {
            javac.add(Files.writeString(dir.resolve(source[0]), source[1]).toString());
        }
        eq(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, javac.toArray(new String[0])));
        List<URL> path = new ArrayList<>(List.of(dir.toUri().toURL()));
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) path.add(new File(entry).toURI().toURL());
        try (URLClassLoader loader = new URLClassLoader(path.toArray(new URL[0]), ClassLoader.getPlatformClassLoader())) {
            check(loader);
        } finally {
            try (var files = Files.walk(dir)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
        System.out.println("AloudShelfAndroidTest: OK");
    }

    private static void check(ClassLoader loader) throws Exception {
        String book = "content://files/tree/book", other = "content://files/tree/other";
        Map<String, String> values = Map.of(book + AloudShelf.PARENT, "content://files/tree/library");
        Class<?> type = loader.loadClass("android.content.SharedPreferences");
        Object prefs = Proxy.newProxyInstance(loader, new Class<?>[]{type}, (p, m, x) -> switch (m.getName()) {
            case "getString" -> values.getOrDefault((String) x[0], (String) x[1]);
            default -> throw new AssertionError(m.getName());
        });
        Method leaves = loader.loadClass(AloudShelfAndroidTest.class.getPackageName() + ".AloudShelf")
                .getDeclaredMethod("leaves", boolean.class, type, String.class);
        leaves.setAccessible(true);
        eq(true, leaves.invoke(null, false, prefs, book));   // a book without audio, and the voice is off
        eq(false, leaves.invoke(null, true, prefs, book));   // the voice is on
        eq(false, leaves.invoke(null, false, prefs, other));   // a book with audio
        eq(false, leaves.invoke(null, false, prefs, null));   // no book
    }
}
