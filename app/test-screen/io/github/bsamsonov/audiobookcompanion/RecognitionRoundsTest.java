package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderCopy;
import io.github.bsamsonov.listenreadheard.LiveMap;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RecognitionRoundsTest extends TestRecognition {
    @Test public void playRoundStartsBelowThreeMinutesAndReachesFifteen() throws Exception {
        round(true, 180_000, 900_000);
    }

    @Test public void visiblePauseRoundStartsBelowThirtySecondsAndReachesSixty() throws Exception {
        round(false, 30_000, 60_000);
    }

    private void round(boolean playing, long low, long goal) throws Exception {
        Track audio = track("round.wav", 1_200_000);
        var disk = kept("round");
        var sound = seed(disk, map("round", text(0, 1000), audio), beginning(low));
        open("round", sound, disk, audio);
        if (!playing) wake(() -> maker.show(screen));
        move("round", 0, 0, playing);
        quiet();
        equal(List.of(), pieces);

        move("round", 0, 1000, playing);
        equal(low, piece().from());
        finish();
        reaches(1000 + goal);
    }

    @Test public void aPausedRoundStopsWhenTheScreenGoesDark() throws Exception {
        Track audio = track("dark.wav", 120_000);
        var disk = kept("dark");
        open("dark", seed(disk, map("dark", text(0, 1000), audio), beginning(1000)), disk, audio);
        move("dark", 0, 0, false);
        quiet();
        equal(List.of(), pieces);
        wake(() -> maker.show(screen));
        equal(1000L, piece().from());
        release();
        piece();

        wake(() -> maker.hide(screen));
        release();
        finish();
        equal(2, pieces.size());
        pass(60_000);
        quiet();
        equal(2, pieces.size());
    }

    @Test public void theModelIsReleasedSixtySecondsAfterWork() throws Exception {
        Track audio = track("model.wav", 8000).say(500, 200, "the words");
        open("model", heard("model", audio), kept("model"), audio);
        move("model", 0, 0, true);
        finish();

        equal(List.of("open"), modelEvents);
        pass(59_999);
        quiet();
        equal(List.of("open"), modelEvents);
        pass(1);
        quiet();
        equal(List.of("open", "close"), modelEvents);
    }

    @Test public void withoutTextTheVoiceThenTheFileEndsThenTheRest() throws Exception {
        Track one = track("first.wav", 90_000);
        Track two = track("second.wav", 360_000);
        open("edges", heard("edges", one, two), kept("edges"), one, two);
        move("edges", 1, 0, false);
        quiet();   // a screen shown while the worker is choosing may get the start of a file first
        wake(() -> maker.show(screen));
        equal("second.wav", piece().file());
        equal(0L, piece().from());
        finish();

        List<Piece> starts = pieces.stream().filter(p -> p.file().equals("first.wav") && p.from() == 0).toList();
        equal(1, starts.size());
        int start = pieces.indexOf(starts.get(0));
        int end = indexOf("first.wav", 80_000);
        int secondEnd = indexOf("second.wav", 350_000);
        check(true, pieces.get(start - 1).to() >= 300_000, "enough ahead of the voice before the file starts");
        check(true, start < end && end < secondEnd, "the ends in file order");
        check(true, pieces.subList(secondEnd + 1, pieces.size()).stream()
                .anyMatch(p -> p.file().equals("first.wav") && p.from() >= 15_000 && p.to() <= 80_000), "the middle after the ends");
    }

    @Test public void aChapterProbeGivesWayToTheVoice() throws Exception {
        Track audio = track("chapters.wav", 1_200_000);
        var disk = kept("chapters");
        var sound = seed(disk, map("chapters", text(0, 1200), audio), beginning(180_000));
        open("chapters", sound, disk, new int[]{700}, audio);
        move("chapters", 0, 0, true);
        check(true, piece().from() >= 180_000, "a chapter probe beyond the voice");

        move("chapters", 0, 180_000, true);
        release();
        equal(180_000L, piece().from());
    }

    @Test public void theClosedBookIsSavedBeforeStartingTheNextBook() throws Exception {
        String paper = text(0, 1200);
        Track old = track("old.wav", 1_200_000).say(571_000, 200, text(570, 585));
        Track next = track("next.wav", 10_000);
        var disk = kept("old");
        String emptyVoice = "#part\t0\t0\t180000\t0\n";
        open("old", seed(disk, map("old", paper, old), emptyVoice), disk, old);
        move("old", 0, 0, true);
        check(true, piece().from() > 180_000, "a probe of the old book");

        synchronized (FolderCopy.lock(disk)) {
            open("next", heard("next", next), kept("next"), next);
            move("next", 0, 0, true);
            release();
            equal("next.wav", piece().file());
            check(true, saved(disk, map("old", paper, old)).covered() > 180_000, "the old probe already on disk");
        }
    }

    @Test public void aMissingWordGetsSevenProbes() throws Exception {
        Track audio = track("search.wav", 1_200_000);
        open("search", map("search", text(0, 1200), audio), kept("search"), audio);
        List<LiveMap.Point> answers = new ArrayList<>();
        wake(() -> check(true, maker.find(700, answers::add), "the search accepted"));
        finish();
        deliver();

        equal(Collections.singletonList(null), answers);
        equal(7L, reads.stream().filter(s -> s.equals("open search.wav")).count());
        for (int i = 1; i < pieces.size(); i++) {
            check(true, pieces.get(i - 1).to() <= pieces.get(i).from(), "the probes do not reread tried sound");
        }
    }

    @Test public void threeMinutesWithoutMatchingWordsAndPlayTriesAgain() throws Exception {
        Track audio = track("other.wav", 1_200_000).say(1000, 200, "an entirely different recording");
        open("other", map("other", text(0, 1200), audio), kept("other"), audio);
        move("other", 0, 0, true);
        finish();

        check(true, maker.mismatch(), "a mismatch after the voice and the rest of the book were tried");
        int i = 1;
        while (i < pieces.size() && pieces.get(i - 1).to() == pieces.get(i).from()) i++;
        long tried = pieces.get(i - 1).to();
        check(true, tried >= 180_000 && tried < 205_000 && i < pieces.size(), "about three minutes at the voice before the probes");

        move("other", 0, 1_100_000, true);
        equal(1_100_000L, piece().from());
        check(false, maker.mismatch(), "a new Play starts a new try");
    }

    @Test public void speechThatIsNotEnglishIsAMismatch() throws Exception {
        String foreign = String.join(" ", Collections.nCopies(330, "bonjour"));
        Track audio = track("foreign.wav", 90_000).say(1000, 100, foreign);
        open("foreign", heard("foreign", audio), kept("foreign"), audio);
        move("foreign", 0, 0, true);
        finish();
        check(true, maker.mismatch(), "non-English speech reported");
        check(true, pieces.get(pieces.size() - 1).to() < 90_000, "listening stopped on the mismatch");
    }

    @Test public void aLongIntroductionDoesNotHideTheBook() throws Exception {
        String paper = text(0, 1200);
        Track audio = track("intro.wav", 1_200_000).say(1000, 200, "the reader introduces this recording")
                .say(571_000, 200, text(570, 590));
        var disk = kept("intro");
        open("intro", map("intro", paper, audio), disk, audio);
        move("intro", 0, 0, true);
        finish();

        check(false, maker.mismatch(), "the book recognised beyond its introduction");
        pass(1000);
        quiet();
        check(true, saved(disk, map("intro", paper, audio)).timeOf(575) != null, "a word after the introduction saved in the map");
    }

    @Test public void aModelThatDidNotLoadIsTriedAgainByPlay() throws Exception {
        Track audio = track("load.wav", 8000).say(500, 200, "the words");
        var disk = kept("load");
        refuseModel = true;
        open("load", heard("load", audio), disk, audio);
        move("load", 0, 0, true);
        quiet();

        check(true, maker.failed(), "the model load failure reported");
        equal(List.of("open"), modelEvents);
        equal(List.of(), pieces);
        refuseModel = false;
        move("load", 0, 0, true);
        finish();
        check(false, maker.failed(), "the next Play loaded the model");
        equal(List.of("open", "open"), modelEvents);
        equal(List.of("the", "words"), words(saved(disk, heard("load", audio))));
    }

    @Test public void aSearchIsAnsweredWhenTheModelDoesNotLoad() throws Exception {
        Track audio = track("search.wav", 600_000);
        refuseModel = true;
        open("search", map("search", text(0, 1000), audio), kept("search"), audio);
        List<LiveMap.Point> answers = new ArrayList<>();
        wake(() -> check(true, maker.find(700, answers::add), "the search accepted"));
        quiet();
        equal(List.of("open"), modelEvents);
        deliver();

        equal(Collections.singletonList(null), answers);
        check(false, maker.finding(), "the search has ended");
        equal(List.of(), pieces);
    }

    private void reaches(long goal) {
        long end = pieces.get(pieces.size() - 1).to();
        check(true, end >= goal && end < goal + 25_000, "the round reaching its goal within one piece");
        for (int i = 1; i < pieces.size(); i++) equal(pieces.get(i - 1).to(), pieces.get(i).from());
    }

    private int indexOf(String file, long from) {
        for (int i = 0; i < pieces.size(); i++) {
            if (pieces.get(i).file().equals(file) && pieces.get(i).from() == from) return i;
        }
        throw new AssertionError(state(file + " at " + from));
    }

    private static String beginning(long to) {
        StringBuilder part = new StringBuilder("#part\t0\t0\t").append(to).append("\t0\n");
        for (int i = 0; i < 60; i++) part.append(to * i / 60).append('\t').append(i).append('\n');
        return part.toString();
    }
}
