package io.github.bsamsonov.audiobookcompanion;

import android.content.SharedPreferences;

import io.github.bsamsonov.listenreadheard.Position;
import io.github.bsamsonov.listenreadfolder.AloudPlace;
import io.github.bsamsonov.listenreadfolder.AloudText;

/** The place of one book without audio on this phone, and what a look at the file beside the book does to it. One thread. */
final class AloudProgress {
    private final SharedPreferences prefs;
    private final String key, phone;
    private final AloudText text;
    /** The place was changed here since the file was met or written last. */
    private boolean read;
    private Position place;

    AloudProgress(SharedPreferences prefs, String key, AloudText text, String phone) {
        this.prefs = prefs;
        this.key = key;
        this.text = text;
        this.phone = phone;
        place = placeOf(local());
    }

    /** Null only in a book without a text. */
    Position place() { return place; }

    AloudPlace local() { return AloudPlace.ofLine(prefs.getString(key + AloudShelf.PLACE, null)); }

    /** Null on a phone restored from a backup: it has not met the file, and must not take a missing one for deleted. */
    String met() { return met(prefs, key, phone); }

    static String met(SharedPreferences prefs, String key, String phone) {
        return phone.equals(prefs.getString(key + AloudShelf.MET_BY, null)) ? prefs.getString(key + AloudShelf.MET, null) : null;
    }

    boolean read() { return read; }

    /** False if it is there already. A place without a text moves to the next one that has it. */
    boolean move(Position to, long now) {
        Position at = text.position(text.place(to));
        if (at == null || at.equals(place)) return false;
        place = at;
        read = true;
        prefs.edit().putString(key + AloudShelf.PLACE, AloudPlace.of(phone, now, text, at).line()).apply();
        return true;
    }

    /**
     * Where the place goes when the voice begins its sentence {start, end}; -1: it stays. The sentences of the voice are not those of
     * the screen, and a place inside one of them must not go back to its start.
     */
    static int heard(int start, int end, int now) { return now >= start && now < end ? -1 : start; }

    /** Takes the place of the file or forgets the one of the phone, if that is the choice; to write is up to the caller. listed: see {@link AloudPlace#choose}. */
    AloudPlace.Choice look(AloudPlace.Found found, boolean listed) {
        AloudPlace.Choice choice = AloudPlace.choose(local(), met(), found, listed, read);
        if (choice == AloudPlace.Choice.TAKE) {
            prefs.edit().putString(key + AloudShelf.PLACE, found.copy().line()).putString(key + AloudShelf.MET, found.copy().stamp())
                    .putString(key + AloudShelf.MET_BY, phone).apply();
        } else if (choice == AloudPlace.Choice.FORGET) {
            prefs.edit().remove(key + AloudShelf.PLACE).remove(key + AloudShelf.MET).remove(key + AloudShelf.MET_BY).apply();
        } else return choice;
        read = false;
        place = placeOf(local());
        return choice;
    }

    /** The file has this place now. It may have moved on here meanwhile. */
    void written(AloudPlace written) {
        prefs.edit().putString(key + AloudShelf.MET, written.stamp()).putString(key + AloudShelf.MET_BY, phone).apply();
        AloudPlace local = local();
        if (local != null && local.stamp().equals(written.stamp())) read = false;
    }

    private Position placeOf(AloudPlace kept) { return kept == null ? text.position(0) : kept.in(text); }
}
