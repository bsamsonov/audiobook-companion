package io.github.bsamsonov.listenreadfolder;

import io.github.bsamsonov.listenreadheard.Position;

import java.nio.charset.StandardCharsets;

import static io.github.bsamsonov.listenreadfolder.AloudPlace.Choice.*;
import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

final class AloudPlaceTest {
    private static final String A = "00000000000000a1", B = "00000000000000b2";
    private static final String FIRST = "It was a dark night, and the rain fell.", SECOND = "He said: “Don’t open the old door before the morning comes!”";

    private static AloudText text(String... blocks) { return new AloudText(AloudTextTest.book("en", blocks)); }

    private static AloudPlace at(String phone, long time) { return new AloudPlace(phone + ":" + time, 1, 0, 40, 100, "he said"); }

    private static AloudPlace.Found file(AloudPlace copy) { return new AloudPlace.Found(copy, false); }

    private static void format() {
        AloudPlace place = AloudPlace.of(A, 1000, text(FIRST, SECOND), new Position(1, 9));
        // Released versions will read it: the format is not changed without a new number
        String file = "#aloud\t1\n00000000000000a1:1000\t1\t9\t49\t101\tdon't open the old door before the morning\n#end\n";
        eq(file, new String(place.bytes(), StandardCharsets.UTF_8));
        eq(place, AloudPlace.parse(place.bytes()).copy());
        eq(place, AloudPlace.ofLine(place.line()));
        eq(48, place.percent());

        for (int cut = "#aloud\t1\n".length(); cut < file.length(); cut++) {
            eq(new AloudPlace.Found(null, false), AloudPlace.parse(file.substring(0, cut).getBytes(StandardCharsets.UTF_8)));
        }
        eq(new AloudPlace.Found(null, false), AloudPlace.parse(new byte[0]));
        eq(new AloudPlace.Found(null, true), AloudPlace.parse(file.replace("\t1\n", "\t2\n").getBytes(StandardCharsets.UTF_8)));
        eq(new AloudPlace.Found(null, true), AloudPlace.parse("notes\n".getBytes(StandardCharsets.UTF_8)));
        eq(new AloudPlace.Found(null, true), AloudPlace.parse("one line of notes".getBytes(StandardCharsets.UTF_8)));
        eq(new AloudPlace.Found(null, false), AloudPlace.parse("#alo".getBytes(StandardCharsets.UTF_8)));
        eq(new AloudPlace.Found(null, false), AloudPlace.parse(new byte[100]));
        for (String bad : new String[]{null, "", "x:1\t0\t0\t0\t1\t", A + ":1\t0\t0\t2\t1\t", A + ":1\t-1\t0\t0\t1\t", A + ":1\t0\t0\t0\tx\t", A + ":1\t0\t0\t0\t1"}) {
            eq(null, AloudPlace.ofLine(bad));
        }
    }

    private static void names() {
        eq("Emma.place.tsv", AloudPlace.fileName("Emma.epub"));
        eq("Emma.place.tsv", AloudPlace.fileName("Emma.FB2.ZIP"));
        eq("Emma.place.tsv", AloudPlace.fileName("Emma.zip"));
        eq("Vol. 2.place.tsv", AloudPlace.fileName("Vol. 2.epub"));
    }

    private static void found() {
        AloudText book = text(FIRST, SECOND);
        AloudPlace place = AloudPlace.of(A, 1, book, new Position(1, 9));
        eq(new Position(1, 9), place.in(book));
        // Another edition: a preface, other quotes, another division; the first word is found, not the quote before it
        eq(new Position(2, 10), place.in(text("A long preface of the editor.", FIRST, SECOND.replace('’', '\'').replace('“', '"'))));
        eq(new Position(0, FIRST.length() + 11), place.in(text(FIRST + " " + SECOND)));
        // The end of the quote is another one
        eq(new Position(1, 10), place.in(text(FIRST, SECOND.replace("before", "until"))));
        // Of the same words the nearest ones
        String again = "Don't open the old door before the morning.", other = "Nothing of note happened there for many days.";
        eq(new Position(2, 0), AloudPlace.of(A, 1, text(again, other, again, other), new Position(2, 0)).in(text(again, other, again, other, other)));
        eq(new Position(0, 0), AloudPlace.of(A, 1, text(again, other, again, other), new Position(0, 0)).in(text(again, other, again, other, other)));
        // Two paragraphs of one length have changed places
        String one = "The first of them is about a very old house.", two = "The other one tells of nobody in particular.";
        eq(one.length(), two.length());
        eq(new Position(1, 0), AloudPlace.of(A, 1, text(one, two), new Position(0, 0)).in(text(two, one)));
        // Not there: about as far as it was
        eq(0, place.in(text(other, other.replace("Nothing", "Little"))).block);
        eq(new Position(0, 0), new AloudPlace(A + ":1", 0, 0, 0, 0, "").in(book));
        eq(null, place.in(text("")));
        // Few words before the end
        AloudPlace end = AloudPlace.of(A, 1, book, new Position(1, SECOND.indexOf("comes")));
        eq("comes", end.words());
        eq(new Position(2, SECOND.indexOf("comes")), end.in(text(FIRST, FIRST, SECOND)));
        // A place after the last word
        AloudPlace after = AloudPlace.of(A, 1, book, new Position(1, SECOND.length()));
        eq("", after.words());
        eq(new Position(1, SECOND.length()), after.in(book));
    }

    private static void choices() {
        String mine = A + ":10", other = B + ":5";
        AloudPlace here = at(A, 10), moved = at(A, 20), there = at(B, 5), later = at(B, 7);
        // Nothing beside the book yet
        eq(NOTHING, AloudPlace.choose(null, null, null, true, false));
        eq(WRITE, AloudPlace.choose(here, null, null, true, false));
        // The file of another phone, met for the first time
        eq(TAKE, AloudPlace.choose(null, null, file(there), true, false));
        eq(TAKE, AloudPlace.choose(here, null, file(there), true, false));
        eq(WRITE, AloudPlace.choose(here, null, file(there), true, true));
        // The file as it was left
        eq(NOTHING, AloudPlace.choose(here, mine, file(here), true, false));
        eq(WRITE, AloudPlace.choose(moved, mine, file(here), true, false));
        eq(NOTHING, AloudPlace.choose(there, other, file(there), true, true));
        // Another phone went on
        eq(TAKE, AloudPlace.choose(here, mine, file(there), true, false));
        eq(TAKE, AloudPlace.choose(there, other, file(later), true, false));
        eq(WRITE, AloudPlace.choose(moved, mine, file(there), true, false));
        // The app ended before it noted its own writing
        eq(TAKE, AloudPlace.choose(moved, null, file(moved), true, false));
        eq(WRITE, AloudPlace.choose(moved, null, file(here), true, false));   // and has read on since
        // Deleted by the reader
        eq(FORGET, AloudPlace.choose(here, mine, null, true, false));
        eq(FORGET, AloudPlace.choose(there, other, null, true, false));
        eq(FORGET, AloudPlace.choose(null, mine, null, true, false));
        eq(WRITE, AloudPlace.choose(moved, mine, null, true, false));
        eq(NOTHING, AloudPlace.choose(here, mine, null, false, false));
        eq(NOTHING, AloudPlace.choose(moved, null, null, false, true));
        // Damaged, and not ours
        eq(WRITE, AloudPlace.choose(here, mine, new AloudPlace.Found(null, false), true, false));
        eq(NOTHING, AloudPlace.choose(null, null, new AloudPlace.Found(null, false), true, false));
        eq(NOTHING, AloudPlace.choose(moved, mine, new AloudPlace.Found(null, true), true, true));
    }

    public static void main(String[] args) {
        format();
        names();
        found();
        choices();
        System.out.println("AloudPlaceTest: OK");
    }
}
