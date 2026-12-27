package io.github.bsamsonov.listenreadfolder;

import java.util.concurrent.Executor;

/**
 * The order of "Remove the added book". The folder may not answer or keep its file, so the open book, its search and its
 * recognition are left alone until the text is gone.
 */
public final class TextRemoval {
    private TextRemoval() {}

    /** The book whose text is removed, and the screen as it is at the time of the call. */
    public interface Book {
        /** Queue of the book: see {@link TextCopy#remove}. */
        boolean remove();
        /** Queue of the book, once the text is gone: what was made of it goes too, also if nobody looks at the book any more. */
        void forget();
        /** Main thread, as all below. False if a removal is under way; from here to {@link #end} the list of the folder is not looked at. */
        boolean begin();
        void end();
        /** The book is to be read again wherever it is shown next. */
        void outdate();
        /** Whether this book is the one on the screen. */
        boolean open();
        /** Stops its search and recognition. */
        void stop();
        /** Whether it is on the screen and no other book is being opened. */
        boolean shown();
        void reopen();
        void failed();
    }

    /** Called on the main thread; queue: of the book, main: the main thread. */
    public static void start(Book book, Executor queue, Executor main) {
        if (!book.begin()) return;
        queue.execute(() -> {
            boolean removed = book.remove();
            main.execute(() -> {
                if (!removed) {
                    book.end();
                    book.failed();
                    return;
                }
                book.outdate();
                if (book.open()) book.stop();   // before forget: nothing of the earlier text is written after it
                queue.execute(() -> {
                    try {
                        book.forget();
                    } finally {
                        main.execute(() -> {
                            if (book.shown()) book.reopen();
                            book.end();
                        });
                    }
                });
            });
        });
    }
}
