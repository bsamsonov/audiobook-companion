package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadahead.StretchListener;
import io.github.bsamsonov.listenreadsound.Mp3Part;
import io.github.bsamsonov.listenreadsound.SoundFile;
import io.github.bsamsonov.listenreadsound.SoundReader;

import android.content.Context;
import android.media.MediaExtractor;
import android.net.Uri;

import java.io.IOException;
import java.util.List;

/** The files of a book as given to the decoder. */
final class BookSounds implements StretchListener.Sounds {
    private final Context app;
    private final List<Uri> uris;

    BookSounds(Context app, List<Uri> uris) {
        this.app = app;
        this.uris = uris;
    }

    @Override public StretchListener.Sound open(int file) throws IOException {
        return new Sound(SoundFile.read(app, uris.get(file), false));
    }

    private record Sound(SoundFile audio) implements StretchListener.Sound {
        @Override public boolean indexed() { return audio.indexed(); }
        @Override public long durationMs() { return audio.durationMs(); }
        @Override public long from(long ms, long need) { return audio.from(ms, need); }

        @Override public StretchListener.Reading read(long ms) throws IOException {
            MediaExtractor extractor = new MediaExtractor();
            try {
                Mp3Part part = audio.open(ms, extractor);
                return new Reading(extractor, part, part == null ? ms : 0);
            } catch (IOException | RuntimeException e) {
                extractor.release();
                throw e;
            }
        }
    }

    private static final class Reading implements StretchListener.Reading {
        private final Mp3Part part;
        private final long ms;
        private MediaExtractor extractor;
        private SoundReader reader;

        Reading(MediaExtractor extractor, Mp3Part part, long ms) {
            this.extractor = extractor;
            this.part = part;
            this.ms = ms;
        }

        @Override public Mp3Part part() { return part; }

        @Override public void prepare() throws IOException {
            MediaExtractor input = extractor;
            extractor = null;   // the reader releases it, also if it cannot start
            reader = new SoundReader(input, ms);
        }

        @Override public long startMs() { return reader.startMs(); }
        @Override public boolean read(SoundReader.Sink sink) throws IOException { return reader.read(sink); }

        @Override public void close() {
            if (reader != null) reader.close();
            else if (extractor != null) extractor.release();
        }
    }
}
