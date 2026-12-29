package io.github.bsamsonov.listenreadkit.ui;

import io.github.bsamsonov.listenreadkit.core.WordDict;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A translation source controlled by the test: keeps every call and delivers answers on demand, even after cancel. */
final class TestSource implements TranslationSource {
    static final String ATTRIBUTION = "TestSource";

    static final class LookupCall {
        final Request request;
        private final Consumer<Result> done;
        int cancels;

        LookupCall(Request request, Consumer<Result> done) {
            this.request = request;
            this.done = done;
        }

        void answer(Result result) { done.accept(result); }
    }

    static final class TranslateCall {
        final Request request;
        private final Runnable openExternal;
        private final Consumer<Result> supplement;
        private final Consumer<String> sentenceHint;

        TranslateCall(Request request, Runnable openExternal, Consumer<Result> supplement, Consumer<String> sentenceHint) {
            this.request = request;
            this.openExternal = openExternal;
            this.supplement = supplement;
            this.sentenceHint = sentenceHint;
        }

        void supplement(Result result) { supplement.accept(result); }
        void sentenceHint(String translation) { sentenceHint.accept(translation); }
        void openExternal() { openExternal.run(); }
    }

    final List<LookupCall> lookups = new ArrayList<>();
    final List<TranslateCall> translates = new ArrayList<>();
    int cancels, closes;
    boolean returnNullLookup;
    private boolean syncAnswer;
    private Result syncResult;

    void answerNextLookupSync(Result result) {
        syncAnswer = true;
        syncResult = result;
    }

    LookupCall lastLookup() { return lookups.get(lookups.size() - 1); }

    TranslateCall lastTranslate() { return translates.get(translates.size() - 1); }

    static Result result(String headword, String... translations) { return make(headword, false, translations); }

    static Result doubtful(String headword, String... translations) { return make(headword, true, translations); }

    static Result empty(String headword) { return new Result(new WordDict.Entry(headword, List.of()), ATTRIBUTION, false); }

    private static Result make(String headword, boolean doubtful, String... translations) {
        List<WordDict.Sense> senses = new ArrayList<>();
        for (String t : translations) senses.add(new WordDict.Sense("", "", t));
        return new Result(new WordDict.Entry(headword, senses), ATTRIBUTION, doubtful);
    }

    @Override public Lookup lookup(Request request, Consumer<Result> done) {
        LookupCall call = new LookupCall(request, done);
        lookups.add(call);
        if (returnNullLookup) return null;
        if (syncAnswer) {
            syncAnswer = false;
            Result immediate = syncResult;
            syncResult = null;
            done.accept(immediate);
        }
        return new Lookup(() -> {
            call.cancels++;
            cancels++;
        }, "Looking online…");
    }

    @Override public boolean translate(Request request, Runnable openExternal, Consumer<Result> supplement,
            Consumer<String> sentenceHint) {
        translates.add(new TranslateCall(request, openExternal, supplement, sentenceHint));
        return true;
    }

    @Override public void close() { closes++; }
}
