package io.github.bsamsonov.listenreadsound;

import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** Decodes an audio file to mono, faster than it plays. The extractor is set to the file by the caller and released here. */
public final class SoundReader implements AutoCloseable {
    public interface Sink { void sound(float[] mono, int count, int rate); }

    private static final long WAIT_US = 10_000;
    /** The decoder answers nothing for so long: a broken file. */
    private static final int WAITS = 500;

    private final MediaExtractor extractor;
    private final MediaCodec codec;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private int rate, channels, encoding = AudioFormat.ENCODING_PCM_16BIT;
    private boolean inputEnd, end;
    private float[] mono = new float[8192];
    private final long fromUs;
    private long startUs = -1;

    public SoundReader(MediaExtractor extractor, long fromMs) throws IOException {
        this.extractor = extractor;
        fromUs = fromMs * 1000;
        MediaCodec codec = null;
        try {
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount() && format == null; i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                extractor.selectTrack(i);
                format = f;
            }
            if (format == null) throw new IOException("No sound in the file");
            if (fromMs > 0) extractor.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
        } catch (IOException | RuntimeException e) {
            if (codec != null) codec.release();
            extractor.release();
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        }
        this.codec = codec;
    }

    /** What to open of the file for the time, for the player as well: see {@link Mp3Index#startFrame(long, java.util.function.IntPredicate)}. */
    static Mp3Part part(AssetFileDescriptor file, Mp3Index ix, long ms) {
        return Mp3Part.of(ix, ix.startFrame(ms, frame -> {
            Mp3Part part = Mp3Part.of(ix, frame);
            MediaExtractor x = new MediaExtractor();
            try {
                x.setDataSource(file.getFileDescriptor(), file.getStartOffset() + part.offset(), part.length());
                for (int i = 0; i < x.getTrackCount(); i++) {
                    if (MediaFormat.MIMETYPE_AUDIO_MPEG.equals(x.getTrackFormat(i).getString(MediaFormat.KEY_MIME))) return true;
                }
            } catch (IOException | RuntimeException e) {
                // not from here
            } finally {
                x.release();
            }
            return false;
        }));
    }

    /** Where the sound starts in the file, known after the first read; -1 before it. */
    public long startMs() { return startUs < 0 ? -1 : startUs / 1000; }

    /** Decodes some more into the sink; false at the end of the file. */
    public boolean read(Sink sink) throws IOException {
        try {
            for (int waits = 0; !end; waits++) {
                if (waits > WAITS) throw new IOException("The decoder does not answer");
                // All free buffers at once: the decoder works while the ones it has filled are read
                for (int i; !inputEnd && (i = codec.dequeueInputBuffer(0)) >= 0;) feed(i);
                boolean any = false;
                for (int o; (o = codec.dequeueOutputBuffer(info, any ? 0 : WAIT_US)) != MediaCodec.INFO_TRY_AGAIN_LATER;) {
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat f = codec.getOutputFormat();
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING);
                    }
                    if (o < 0) continue;
                    if (info.size > 0) {
                        ByteBuffer out = codec.getOutputBuffer(o);
                        out.position(info.offset).limit(info.offset + info.size);
                        int count = mix(out.order(ByteOrder.nativeOrder()));   // may replace mono
                        if (startUs < 0) count = skip(count, Math.max(0, info.presentationTimeUs));
                        if (count > 0) sink.sound(mono, count, rate);
                        any = true;
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        end = true;
                        break;
                    }
                }
                if (any) return true;
            }
            return false;
        } catch (IllegalStateException e) {   // includes CodecException
            throw new IOException(e);
        }
    }

    /** The extractor may have gone back further than asked for: the sound before the place is dropped. */
    private int skip(int count, long us) {
        long drop = (Math.max(0, fromUs - us) * rate + 999_999) / 1_000_000;   // rounded up: nothing before the place
        if (drop >= count) return 0;
        startUs = us + drop * 1_000_000 / rate;
        System.arraycopy(mono, (int) drop, mono, 0, count - (int) drop);
        return count - (int) drop;
    }

    private void feed(int i) {
        int size = extractor.readSampleData(codec.getInputBuffer(i), 0);
        inputEnd = size < 0;
        codec.queueInputBuffer(i, 0, Math.max(size, 0), inputEnd ? 0 : extractor.getSampleTime(),
                inputEnd ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
        if (!inputEnd) extractor.advance();
    }

    private int mix(ByteBuffer out) {
        boolean floats = encoding == AudioFormat.ENCODING_PCM_FLOAT;
        int frames = out.remaining() / (floats ? 4 : 2) / channels;
        if (mono.length < frames) mono = new float[frames];
        ShortBuffer s = floats ? null : out.asShortBuffer();
        FloatBuffer f = floats ? out.asFloatBuffer() : null;
        for (int i = 0; i < frames; i++) {
            float sum = 0;
            for (int c = 0; c < channels; c++) sum += floats ? f.get() : s.get() / 32768f;
            mono[i] = sum / channels;
        }
        return frames;
    }

    @Override public void close() {
        codec.release();
        extractor.release();
    }
}
