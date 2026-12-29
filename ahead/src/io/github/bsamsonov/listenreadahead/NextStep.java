package io.github.bsamsonov.listenreadahead;

import io.github.bsamsonov.listenreadahead.ListenPlan.Now;
import io.github.bsamsonov.listenreadahead.ListenPlan.Task;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** What the worker does next. */
public record NextStep(What what, Task task, int file, long ms) {
    /** The pause before HeardKeeper tries to save again. */
    private static final long KEEP_RETRY_MS = 1000;

    /** WAIT with 0 ms is until woken. */
    public enum What { KEEP, SEARCH, LISTEN, LENGTH, NOT_THIS_TEXT, RELEASE, WAIT }
    public interface Keeping { boolean leftBehind(); boolean due(); boolean owing(); }

    /**
     * plan and lengths: null without a book; searchDiscarded: null without a search.
     * modelMs: how long to keep the model without work, null if it is not in memory.
     */
    public static NextStep choose(ListenPlan plan, FileLengths lengths, Now now, BooleanSupplier searchDiscarded,
            Keeping keeping, LongSupplier modelMs) {
        if (keeping.leftBehind()) return new NextStep(What.KEEP, null, -1, 0);
        if (searchDiscarded != null && !searchDiscarded.getAsBoolean()) return new NextStep(What.SEARCH, null, -1, 0);
        Task task = plan == null ? null : plan.atVoice(now);
        if (task != null) return new NextStep(What.LISTEN, task, -1, 0);
        int file = lengths == null ? -1 : lengths.unmeasured(now.open() && now.model());
        if (file >= 0) return new NextStep(What.LENGTH, null, file, 0);
        task = plan == null ? null : plan.inAdvance(now);
        if (task != null) return new NextStep(What.LISTEN, task, -1, 0);
        long unheard = plan == null ? -1 : plan.noTextHeard(now);
        if (unheard >= 0) return new NextStep(What.NOT_THIS_TEXT, null, -1, unheard);
        if (keeping.due()) return new NextStep(What.KEEP, null, -1, 0);
        long left = modelMs == null ? 0 : now.model() ? modelMs.getAsLong() : -1;
        if (modelMs != null && left <= 0) return new NextStep(What.RELEASE, null, -1, 0);
        if (keeping.owing()) left = left == 0 ? KEEP_RETRY_MS : Math.min(left, KEEP_RETRY_MS);
        return new NextStep(What.WAIT, null, -1, left);
    }
}
