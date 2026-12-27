package io.github.bsamsonov.audiobookcompanion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {TestPlayers.Player.class, TestPlayers.Storage.class})
public class FileOpeningTest {
    @Test public void theFirstAnswerIsDroppedWhenItArrivesLast() throws IOException {
        try (TestPlayers phone = new TestPlayers()) {
            Looper main = Looper.getMainLooper();
            FileOpening opening = new FileOpening(phone.app.context, new Handler(main));
            var first = phone.mp3("first.mp3", 400, 0);
            var second = phone.mp3("second.mp3", 400, 0);
            List<Uri> answers = new ArrayList<>();

            var late = phone.hold(first);
            opening.request("first", first.uri(), file -> answers.add(file.uri()));
            late.waiting();
            opening.request("second", second.uri(), file -> {
                assertSame(main, Looper.myLooper());
                answers.add(file.uri());
            });
            phone.until(() -> !answers.isEmpty());
            assertEquals(List.of(second.uri()), answers);

            late.release();
            phone.until(() -> !TestQueues.waiting(opening) && shadowOf(main).isIdle());
            assertEquals(List.of(second.uri()), answers);
            assertEquals(second.uri(), opening.indexed(second.uri()).uri());
        }
    }

    @Test public void aSecondRequestForTheSameFileUsesTheAnswerOnItsWay() throws IOException {
        try (TestPlayers phone = new TestPlayers()) {
            Looper main = Looper.getMainLooper();
            FileOpening opening = new FileOpening(phone.app.context, new Handler(main));
            var track = phone.plain("voice.wav", 60_000);
            List<Long> answers = new ArrayList<>();
            long[] place = {1_000};

            var reading = phone.hold(track);
            opening.request("book", track.uri(), file -> {
                assertEquals(track.uri(), file.uri());
                answers.add(place[0]);
            });
            reading.waiting();
            opening.request("book", track.uri(), file -> answers.add(-1L));
            place[0] = 5_000;
            phone.idle();
            assertTrue(answers.isEmpty());

            reading.release();
            phone.until(() -> !TestQueues.waiting(opening) && shadowOf(main).isIdle());
            assertEquals(List.of(5_000L), answers);
        }
    }
}
