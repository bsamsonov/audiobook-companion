package io.github.bsamsonov.listenreadkit.ui;

import io.github.bsamsonov.listenreadkit.core.AnkiFormat;
import io.github.bsamsonov.listenreadkit.core.TargetLang;

import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** AnkiDroid's content provider for tests: adds, gives the notes it has, refuses, and holds an answer until it is told. */
public final class TestAnki extends ContentProvider {
    static final String AUTHORITY = "com.ichi2.anki.flashcards";

    enum Outcome { ADD, REFUSE }

    record Note(String word, String ipa, String translation, String example, String source, String tags) {}

    static final class Pending {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private volatile Outcome outcome = Outcome.ADD;

        void awaitEntered() { TestCard.await(entered, "AnkiDroid save was not started"); }

        void add() { finish(Outcome.ADD); }

        void refuse() { finish(Outcome.REFUSE); }

        private void finish(Outcome chosen) {
            outcome = chosen;
            release.countDown();
        }
    }

    private String deckName = TestCard.DECK;
    private String modelName = TestCard.MODEL;
    private volatile Outcome defaultOutcome = Outcome.ADD;
    private volatile Outcome currentOutcome = Outcome.ADD;
    private final Queue<Pending> holds = new ConcurrentLinkedQueue<>();
    private final List<Pending> allHolds = Collections.synchronizedList(new ArrayList<>());
    private final List<String> existingFields = Collections.synchronizedList(new ArrayList<>());
    private final List<Note> added = Collections.synchronizedList(new ArrayList<>());

    static TestAnki install(String deck, String model) {
        ProviderInfo info = new ProviderInfo();
        info.name = TestAnki.class.getName();
        info.packageName = "com.ichi2.anki";
        info.authority = AUTHORITY;
        info.exported = true;
        shadowOf(RuntimeEnvironment.getApplication().getPackageManager()).addOrUpdateProvider(info);
        TestAnki anki = Robolectric.buildContentProvider(TestAnki.class).create(info).get();
        anki.deckName = deck;
        anki.modelName = model;
        return anki;
    }

    void refuseFromNowOn() { defaultOutcome = Outcome.REFUSE; }

    Pending hold() {
        Pending pending = new Pending();
        allHolds.add(pending);
        holds.add(pending);
        return pending;
    }

    void releaseAll() {
        synchronized (allHolds) {
            for (Pending p : allHolds) p.release.countDown();
            allHolds.clear();
        }
        holds.clear();
    }

    List<Note> notes() {
        synchronized (added) { return new ArrayList<>(added); }
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String path = uri.getPath();
        if ("/models".equals(path)) {
            Pending held = holds.poll();
            if (held != null) {
                held.entered.countDown();
                try {
                    if (!held.release.await(10, TimeUnit.SECONDS)) throw new AssertionError("TestAnki hold was not released");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("interrupted waiting for TestAnki hold", e);
                }
                currentOutcome = held.outcome;
            } else {
                currentOutcome = defaultOutcome;
            }
            MatrixCursor cursor = new MatrixCursor(new String[]{"_id", "name", "field_names"});
            cursor.addRow(new Object[]{1L, modelName, AnkiFormat.FIELD_NAMES});
            return cursor;
        }
        if ("/notes_v2".equals(path)) {
            MatrixCursor cursor = new MatrixCursor(new String[]{"flds"});
            if (currentOutcome == Outcome.REFUSE) return cursor;
            synchronized (existingFields) {
                for (String fields : existingFields) cursor.addRow(new Object[]{fields});
            }
            return cursor;
        }
        if ("/models/1/templates".equals(path)) {
            MatrixCursor cursor = new MatrixCursor(new String[]{"card_template_name"});
            for (String name : TargetLang.templates(TargetLang.BUILT_IN)) cursor.addRow(new Object[]{name});
            return cursor;
        }
        if ("/decks".equals(path)) {
            MatrixCursor cursor = new MatrixCursor(new String[]{"deck_id", "deck_name", "deck_dyn"});
            // Filtered deck causes AnkiDroid to return FAILED immediately without Retry sleeping.
            String dyn = currentOutcome == Outcome.REFUSE ? "true" : "false";
            cursor.addRow(new Object[]{1L, deckName, dyn});
            return cursor;
        }
        throw new UnsupportedOperationException("Unexpected Anki query: " + uri);
    }

    @Override public int bulkInsert(Uri uri, ContentValues[] values) {
        for (ContentValues cv : values) {
            String flds = cv.getAsString("flds");
            String tags = cv.getAsString("tags");
            existingFields.add(flds);
            String[] parts = flds.split(AnkiFormat.SEPARATOR, -1);
            added.add(new Note(parts[0], parts[1], parts[2], parts[3], parts[4], tags));
        }
        return values.length;
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("Unexpected insert: " + uri); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
}
