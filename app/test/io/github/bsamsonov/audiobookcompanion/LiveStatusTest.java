package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.audiobookcompanion.LiveStatus.Says;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

/** The status line while the book is matched with its sound (SYNC-01). */
final class LiveStatusTest {
    public static void main(String[] args) {
        matching();
        order();
        withoutModel();
        anotherBook();
        shared();
        loading();
        System.out.println("LiveStatusTest: ok");
    }

    private static void matching() {
        LiveStatus s = new LiveStatus();
        FakeRecognition r = new FakeRecognition();
        eq(null, s.next(r, true, 1000));   // nothing to tell, and the line is not touched
        eq(null, s.next(r, false, 2000));
        eq(null, s.next(r, false, 3500));   // not yet
        eq(Says.MATCHING, s.next(r, false, 3501));
        eq(null, s.next(r, false, 4000));   // it is there already
        eq(Says.NOTHING, s.next(r, true, 5000));
        // Counted anew at the next place
        eq(null, s.next(r, false, 6000));
        eq(null, s.next(r, true, 7000));
        eq(null, s.next(r, false, 7400));
        eq(null, s.next(r, false, 8900));
        eq(Says.MATCHING, s.next(r, false, 8901));
    }

    private static void order() {
        LiveStatus s = new LiveStatus();
        FakeRecognition r = new FakeRecognition();
        r.mismatch = true;
        eq(Says.MISMATCH, s.next(r, true, 1));   // at once, also where the sound is known
        r.failed = true;
        eq(Says.FAILED, s.next(r, true, 2));
        r.finding = true;
        eq(Says.FINDING, s.next(r, true, 3));
        r.installed = false;
        eq(Says.NOTHING, s.next(r, true, 4));
    }

    private static void withoutModel() {
        LiveStatus s = new LiveStatus();
        FakeRecognition r = new FakeRecognition();
        r.installed = false;
        eq(null, s.next(r, false, 1));
        eq(null, s.next(r, false, 1501));
        eq(Says.OFFER, s.next(r, false, 1502));
        s = new LiveStatus();
        r.supported = false;   // a phone that cannot do it is offered nothing
        eq(null, s.next(r, false, 1));
        eq(null, s.next(r, false, 9000));
    }

    private static void anotherBook() {
        LiveStatus s = new LiveStatus();
        FakeRecognition r = new FakeRecognition();
        eq(null, s.next(r, false, 1000));
        s.forget();
        eq(null, s.next(r, false, 9000));   // its own time is counted
        eq(null, s.next(r, false, 10_500));
        eq(Says.MATCHING, s.next(r, false, 10_501));
    }

    /** An error or a note takes the line. */
    private static void shared() {
        LiveStatus s = new LiveStatus();
        FakeRecognition r = new FakeRecognition();
        r.mismatch = true;
        eq(Says.MISMATCH, s.next(r, true, 1000));
        s.taken();
        eq(Says.MISMATCH, s.next(r, true, 1001));   // told again
        s.trouble(2000);
        eq(null, s.next(r, true, 9999));
        eq(Says.MISMATCH, s.next(r, true, 10_000));
        s.trouble(20_000);
        s.taken();   // another text came: the error is not waited for
        eq(Says.MISMATCH, s.next(r, true, 20_001));
    }

    private static void loading() {
        LiveStatus s = new LiveStatus();
        eq(false, s.tellsOfLoading());
        s.loading();
        eq(true, s.tellsOfLoading());
        FakeRecognition r = new FakeRecognition();
        r.installed = false;
        r.downloading = true;
        eq(null, s.next(r, false, 1));
        eq(null, s.next(r, false, 5000));   // the offer does not take the place of the percents
        eq(true, s.tellsOfLoading());
        eq(Says.NOTHING, s.next(new FakeRecognition(), true, 5001));   // they go away with the download
        eq(false, s.tellsOfLoading());
        s.loading();
        s.taken();
        eq(false, s.tellsOfLoading());
    }
}
