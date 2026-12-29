package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.OpenedBook;

import static org.robolectric.util.ReflectionHelpers.callInstanceMethod;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.getStaticField;

import java.util.concurrent.ExecutorService;

/** What the tests of the text touch inside the screen. When the code moves, only this class follows it: the tests stay as they are. */
final class FeedInsides {
    private final TestApp app;

    FeedInsides(TestApp app) { this.app = app; }

    OpenedBook loaded() { return getField(app.activity(), "loaded"); }

    /** The same notice as after a piece recognized. */
    void heardChanged() {
        Runnable listener = getField(app.activity(), "liveListener");
        listener.run();
    }

    /** One look at the voice, without the clock. */
    void tick() { callInstanceMethod(app.activity(), "tick"); }

    private TextFeed feed() { return getField(app.activity(), "list"); }

    boolean scrolling() { return getField(feed(), "scrolling"); }

    void afterLayoutForBook(Runnable then) { feed().afterLayoutForBook(then); }

    void postForBook(Runnable then) { feed().postForBook(then); }

    /** The thread that makes the text anew from the words heard. */
    static ExecutorService assembler() { return getStaticField(ReadAlongActivity.class, "ASSEMBLER"); }

    /** Runs after what is asked of this folder by now. */
    static void afterFolder(String name, Runnable then) {
        KeyedSerial folders = getStaticField(ReadAlongActivity.class, "WORKER");
        folders.execute(String.valueOf(BookDocuments.identity(TestFolders.tree(name).toString())), then);
    }
}
