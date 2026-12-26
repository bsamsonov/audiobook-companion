package io.github.bsamsonov.audiobookcompanion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Voice 1 comes with the files of all voices, the others need one more file each. */
final class VoiceChoiceTest {
    private static final class Phone implements VoiceChoice.Files {
        final Set<Integer> here = new HashSet<>();
        final List<String> done = new ArrayList<>();
        final VoiceChoice choice = new VoiceChoice(1, this, v -> done.add("read " + v));
        int running;

        @Override public boolean shared() { return here.contains(1); }
        @Override public boolean ready(int voice) { return shared() && here.contains(voice); }
        @Override public boolean running(int voice) { return running == voice; }
        @Override public void start(int voice) {
            done.add("start " + voice);
            running = voice;
            choice.changed();
        }
        @Override public void cancel(int voice) {
            done.add("cancel " + voice);
            running = 0;
            choice.changed();
        }
        void end(int... came) {
            for (int v : came) here.add(v);
            running = 0;
            choice.changed();
        }
        String done() {
            String all = String.join(", ", done);
            done.clear();
            return all;
        }
    }

    public static void main(String[] args) {
        nothingDownloaded();
        largeDownloadRuns();
        comes();
        fails();
        changesMind();
        filesGone();
        ownFilesDidNotCome();
        System.out.println("VoiceChoiceTest: OK");
    }

    /** Only kept: nothing is downloaded before the reader agrees to the large files. */
    private static void nothingDownloaded() {
        Phone p = new Phone();
        p.choice.choose(3);
        eq("read 3", p.done());
        eq(3, p.choice.chosen());
        p.choice.choose(3);
        eq("", p.done());
    }

    private static void largeDownloadRuns() {
        Phone p = new Phone();
        p.running = 1;
        p.choice.choose(2);
        eq("read 2, cancel 1, start 2", p.done());
        eq(2, p.choice.chosen());
        p.end(1, 2);
        eq("", p.done());
    }

    /** The old voice reads until the new one is here. */
    private static void comes() {
        Phone p = new Phone();
        p.here.add(1);
        p.choice.choose(2);
        eq("start 2", p.done());
        eq(1, p.choice.chosen());
        eq(2, p.choice.wanted());
        eq(true, p.choice.coming(2));
        p.choice.changed();   // it goes on
        p.choice.choose(2);
        eq("", p.done());
        p.end(2);
        eq("read 2", p.done());
        eq(2, p.choice.chosen());
        eq(false, p.choice.coming(2));
        p.choice.choose(1);
        p.choice.choose(2);
        eq("read 1, read 2", p.done());   // both are here
    }

    private static void fails() {
        Phone p = new Phone();
        p.here.add(1);
        p.choice.choose(4);
        p.end();
        eq("start 4", p.done());
        eq(1, p.choice.chosen());
        eq(1, p.choice.wanted());
        eq(true, p.choice.failed(4));
        p.choice.choose(4);   // once more
        eq(false, p.choice.failed(4));
        eq("start 4", p.done());
        p.end();
        p.choice.choose(1);
        eq(false, p.choice.failed(4));
        p.choice.choose(4);
        p.end();
        p.choice.forget();
        eq(false, p.choice.failed(4));
    }

    private static void changesMind() {
        Phone p = new Phone();
        p.here.add(1);
        p.choice.choose(2);
        p.choice.choose(3);
        eq("start 2, cancel 2, start 3", p.done());
        eq(false, p.choice.failed(2));
        p.choice.choose(1);   // back to the one that reads
        eq("cancel 3", p.done());
        eq(1, p.choice.wanted());
        p.choice.choose(3);
        p.choice.cancel();
        eq("start 3, cancel 3", p.done());
        eq(false, p.choice.failed(3));
        p.choice.cancel();
        eq("", p.done());
    }

    /** All files were deleted: the choice stays for the next download. */
    private static void filesGone() {
        Phone p = new Phone();
        p.here.add(1);
        p.here.add(2);
        p.choice.choose(2);
        p.here.clear();
        eq(2, p.choice.chosen());
        p.choice.choose(4);
        eq("read 2, read 4", p.done());
    }

    /** The large files are here, those of the chosen voice are not: it cannot read, so there is nothing to wait with. */
    private static void ownFilesDidNotCome() {
        Phone p = new Phone();
        p.choice.choose(2);
        p.running = 2;
        p.here.add(1);
        p.choice.choose(3);
        eq("read 2, read 3, cancel 2, start 3", p.done());
        eq(3, p.choice.chosen());
        p.end();   // it failed
        p.choice.choose(4);
        eq("read 4, start 4", p.done());
        p.choice.choose(1);
        eq("read 1, cancel 4", p.done());
    }

    private static void eq(Object want, Object is) {
        if (!want.equals(is)) throw new AssertionError("wanted " + want + ", is " + is);
    }
}
