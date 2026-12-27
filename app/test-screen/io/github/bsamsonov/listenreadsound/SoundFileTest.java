package io.github.bsamsonov.listenreadsound;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.util.DataSource;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {SoundFileTest.Extractor.class, SoundFileTest.Player.class, SoundFileTest.Metadata.class})
public class SoundFileTest {
    // MPEG-2 layer III, 64 kbit/s, 576 samples per frame at 22050 Hz.
    private static final int FRAME = 208, FRAMES = 100, GARBAGE = 130_000;
    private static final long SECOND_RUN = FRAMES * 576_000L / 22050;
    private static final long DURATION = 2 * FRAMES * 576_000L / 22050;
    private static final int TITLE = MediaMetadataRetriever.METADATA_KEY_TITLE;

    @Rule public final TemporaryFolder files = new TemporaryFolder();
    private Context context;

    @Before public void phone() {
        context = RuntimeEnvironment.getApplication();
        PcmCodec.silent = 0;
        PcmCodec.decoded = null;
        Extractor.released = 0;
        DataSource.setFileDescriptorTransform((file, offset) -> "offset " + offset);
    }

    @Test public void mp3IndexOpensTheSamePartForPlayerAndExtractor() throws Exception {
        Uri uri = file("tracks.mp3", mp3());
        SoundFile sound = SoundFile.read(context, uri, false);
        assertEquals(uri, sound.uri());
        assertTrue(sound.indexed());
        assertFalse(sound.pieced());
        assertEquals(DURATION, sound.durationMs());
        assertEquals(SECOND_RUN, sound.from(500, SECOND_RUN + 100));
        assertEquals(500, sound.from(500, SECOND_RUN - 1));

        long offset = FRAMES * FRAME + GARBAGE;
        long length = FRAMES * FRAME;
        DataSource expected = DataSource.toDataSource("offset " + offset);
        ShadowMediaExtractor.addTrack(expected, MediaFormat.createAudioFormat("audio/mpeg", 22050, 1), new byte[0]);
        ShadowMediaPlayer.addMediaInfo(expected, new ShadowMediaPlayer.MediaInfo(2612, 0));
        Mp3Part part = new Mp3Part(SECOND_RUN, offset, length, DURATION, -1);

        MediaPlayer player = new MediaPlayer();
        MediaExtractor extractor = new MediaExtractor();
        try {
            assertEquals(part, sound.open(SECOND_RUN, player));
            assertEquals(expected, shadowOf(player).getDataSource());
            assertEquals(length, ((Player) shadowOf(player)).length);
            assertFalse(shadowOf(player).isPrepared());
            assertEquals(part, sound.open(SECOND_RUN, extractor));
            assertEquals(length, Shadow.<Extractor>extract(extractor).length);
            assertEquals("audio/mpeg", extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME));
        } finally {
            player.release();
            extractor.release();
        }

        whole(sound.whole(), uri);
        whole(SoundFile.withoutIndex(context, uri), uri);
    }

    @Test public void aFrameThePhoneTakesForAnotherFormatIsNotOpened() throws Exception {
        SoundFile sound = SoundFile.read(context, file("midi.mp3", mp3()), false);
        track(50, "audio/midi");
        track(49, "audio/mpeg");
        MediaExtractor extractor = new MediaExtractor();
        try {
            Mp3Part part = sound.open(51 * 576_000L / 22050 - 5, extractor);
            assertEquals(49 * FRAME, part.offset());
            assertEquals("each look at a frame is let go", 2, Extractor.released);
            assertEquals("audio/mpeg", extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME));
        } finally {
            extractor.release();
        }
    }

    /** What Android finds in the file when it is opened from this frame. */
    private static void track(int frame, String mime) {
        ShadowMediaExtractor.addTrack(DataSource.toDataSource("offset " + frame * FRAME), MediaFormat.createAudioFormat(mime, 22050, 1), new byte[0]);
    }

    @Test public void rereadingAnMp3OfTheSameSizeCanRebuildItsIndex() throws Exception {
        Uri uri = file("copying.mp3", new byte[FRAMES * 2 * FRAME + GARBAGE]);
        assertFalse(SoundFile.read(context, uri, false).indexed());
        File file = new File(uri.getPath());
        Files.write(file.toPath(), mp3());
        assertEquals(DURATION, SoundFile.read(context, uri, false).durationMs());
        Files.write(file.toPath(), new byte[(int) file.length()]);
        assertFalse(SoundFile.read(context, uri, true).indexed());
    }

    @Test public void anOrdinaryFileIsOpenedAsItIs() throws Exception {
        Uri uri = file("track.wav", new byte[]{'R', 'I', 'F', 'F'});
        whole(SoundFile.read(context, uri, false), uri);
        addTitle(uri);
        try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
            SoundFile.open(context, uri, metadata);
            assertEquals("Whole track", metadata.extractMetadata(TITLE));
        }
        try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
            SoundFile.open(context, uri, "track.wav", "audio/wav", metadata);
            assertEquals("Whole track", metadata.extractMetadata(TITLE));
        }
    }

    @Test public void oggOpensOnlyTheAudioAndExtractorLooksAgain() throws Exception {
        byte[] head = page(1, 2, "OpusHead"), cover = page(2, 6, "\u0080theora");
        byte[] tags = page(1, 0, "OpusTags"), end = page(1, 4, "last sound");
        Uri uri = file("covered.opus", join(head, cover, tags));
        SoundFile sound = SoundFile.read(context, uri, false);
        assertFalse(sound.indexed());
        assertTrue(sound.pieced());
        assertTrue(SoundFile.withoutIndex(context, uri).pieced());
        assertFalse(sound.whole().pieced());
        assertEquals(321, sound.from(321, 654));

        MediaPlayer player = new MediaPlayer();
        try {
            assertNull(sound.open(321, player));
            assertArrayEquals(join(head, tags), ((Player) shadowOf(player)).audio);
        } finally {
            player.release();
        }

        Files.write(new File(uri.getPath()).toPath(), join(head, cover, tags, end));
        byte[] complete = join(head, tags, end);
        MediaExtractor extractor = new MediaExtractor();
        try {
            assertNull(sound.open(321, extractor));
            assertArrayEquals(complete, Shadow.<Extractor>extract(extractor).audio);
        } finally {
            extractor.release();
        }

        try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
            SoundFile.open(context, uri, metadata);
            assertArrayEquals(complete, Shadow.<Metadata>extract(metadata).audio);
        }
        try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
            SoundFile.open(context, uri, "covered.opus", "application/octet-stream", metadata);
            assertArrayEquals(complete, Shadow.<Metadata>extract(metadata).audio);
        }
        addTitle(uri);
        try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
            SoundFile.open(context, uri, "track.wav", "audio/wav", metadata);
            assertEquals("Whole track", metadata.extractMetadata(TITLE));
            assertNull(Shadow.<Metadata>extract(metadata).audio);
        }
    }

    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void readerDropsAudioBeforeThePlaceAndMixesStereoThroughTheEnd() throws Exception {
        Uri uri = file("stereo.pcm", new byte[0]);
        DataSource source = DataSource.toDataSource(context, uri);
        ShadowMediaExtractor.addTrack(source, MediaFormat.createVideoFormat("video/avc", 8, 8), new byte[0]);
        ByteBuffer stereo = ByteBuffer.allocate(24).order(ByteOrder.nativeOrder());
        for (int sample : new int[]{1, 2, 3, 4, 5, 6, 16384, 0, -16384, -16384, 16384, -16384}) {
            stereo.putShort((short) sample);
        }
        ShadowMediaExtractor.addTrack(source, MediaFormat.createAudioFormat("audio/raw", 1000, 2), stereo.array());
        ShadowMediaCodec.addDecoder("audio/raw", new ShadowMediaCodec.CodecConfig(8, 8, (in, out) -> out.put(in)));
        MediaExtractor extractor = new MediaExtractor();
        extractor.setDataSource(context, uri, null);
        Extractor input = Shadow.extract(extractor);
        PcmCodec.closed = false;
        var samples = new ArrayList<Float>();
        var pieces = new ArrayList<Integer>();
        SoundReader.Sink sink = (mono, count, rate) -> {
            assertEquals(1000, rate);
            pieces.add(count);
            for (int i = 0; i < count; i++) samples.add(mono[i]);
        };

        try (SoundReader reader = new SoundReader(extractor, 3)) {
            assertEquals(3000, input.seekUs);
            assertEquals(MediaExtractor.SEEK_TO_PREVIOUS_SYNC, input.seekMode);
            assertEquals(1, extractor.getSampleTrackIndex());
            assertEquals(-1, reader.startMs());
            assertTrue(reader.read(sink));
            assertEquals(3, reader.startMs());
            assertFalse(reader.read(sink));
            assertFalse(reader.read(sink));
            assertEquals(List.of(1, 2), pieces);
            assertEquals(List.of(0.25f, -0.5f, 0f), samples);
        }
        assertTrue(input.closed);
        assertTrue(PcmCodec.closed);
    }

    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void readerMixesTheSoundOfADecoderThatGivesFloats() throws Exception {
        MediaFormat floats = MediaFormat.createAudioFormat("audio/raw", 1000, 2);
        floats.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT);
        ByteBuffer stereo = ByteBuffer.allocate(16).order(ByteOrder.nativeOrder());
        for (float sample : new float[]{0.5f, -1, 1, 0.5f}) stereo.putFloat(sample);
        try (SoundReader reader = new SoundReader(sound("floats.pcm", floats, stereo.array()), 0)) {
            assertEquals(List.of(-0.25f, 0.75f), readAll(reader));
            assertEquals(0, reader.startMs());
        }
    }

    /** Some AAC files tell half the rate and one channel; the decoder gives the whole sound. */
    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void readerBelievesTheDecoderAboutTheRateAndTheChannels() throws Exception {
        PcmCodec.decoded = MediaFormat.createAudioFormat("audio/raw", 2000, 2);
        MediaExtractor extractor = sound("half.aac", MediaFormat.createAudioFormat("audio/raw", 1000, 1), pcm(1, 1, 2, 2, 16384, 0, -16384, -16384));
        var samples = new ArrayList<Float>();
        try (SoundReader reader = new SoundReader(extractor, 1)) {
            while (reader.read((mono, count, rate) -> {
                assertEquals(2000, rate);
                for (int i = 0; i < count; i++) samples.add(mono[i]);
            })) {}
            assertEquals(1, reader.startMs());
        }
        assertEquals(List.of(0.25f, -0.5f), samples);
    }

    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void theStartStaysWhereTheFirstSoundWas() throws Exception {
        MediaFormat format = MediaFormat.createAudioFormat("audio/raw", 1000, 1);
        try (SoundReader reader = new SoundReader(sound("pieces.pcm", format, pcm(new int[24])), 0)) {
            var pieces = new ArrayList<Integer>();
            while (reader.read((mono, count, rate) -> pieces.add(count))) {}
            assertEquals(List.of(8, 8, 8), pieces);
            assertEquals(0, reader.startMs());
        }
    }

    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void aLongPieceLosesOnlyWhatIsBeforeThePlace() throws Exception {
        int[] sound = new int[10_000];
        for (int i = 0; i < sound.length; i++) sound[i] = i;
        MediaExtractor extractor = sound("long.pcm", MediaFormat.createAudioFormat("audio/raw", 1000, 1), pcm(sound));
        ShadowMediaCodec.addDecoder("audio/raw", new ShadowMediaCodec.CodecConfig(20_000, 20_000, (in, out) -> out.put(in)));
        try (SoundReader reader = new SoundReader(extractor, 1)) {
            List<Float> samples = readAll(reader);
            assertEquals(9999, samples.size());
            assertEquals(1 / 32768f, samples.get(0), 0);
            assertEquals(9999 / 32768f, samples.get(9998), 0);
        }
    }

    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void readerTakesTheFirstSoundOfAFileWithTwo() throws Exception {
        MediaFormat format = MediaFormat.createAudioFormat("audio/raw", 1000, 1);
        MediaExtractor extractor = sound("two.mp4", format, pcm(16384));
        ShadowMediaExtractor.addTrack(DataSource.toDataSource(context, Uri.fromFile(new File(files.getRoot(), "two.mp4"))), format, pcm(-16384));
        extractor.setDataSource(context, Uri.fromFile(new File(files.getRoot(), "two.mp4")), null);
        try (SoundReader reader = new SoundReader(extractor, 0)) {
            assertEquals(List.of(0.5f), readAll(reader));
        }
    }

    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void readerWaitsForASlowDecoderButNotForever() throws Exception {
        MediaFormat format = MediaFormat.createAudioFormat("audio/raw", 1000, 1);
        byte[] half = ByteBuffer.allocate(2).order(ByteOrder.nativeOrder()).putShort((short) 16384).array();
        PcmCodec.silent = 100;
        try (SoundReader reader = new SoundReader(sound("slow.pcm", format, half), 0)) {
            assertEquals(List.of(0.5f), readAll(reader));
        }
        PcmCodec.silent = Integer.MAX_VALUE;
        try (SoundReader reader = new SoundReader(sound("silent.pcm", format, half), 0)) {
            assertThrows(IOException.class, () -> readAll(reader));
        }
    }

    @Test
    @Config(shadows = {Extractor.class, PcmCodec.class})
    public void readerRefusesAFileItCannotDecodeAndLetsItGo() throws Exception {
        MediaExtractor picture = sound("picture.mp4", MediaFormat.createVideoFormat("video/avc", 8, 8), new byte[8]);
        assertThrows(IOException.class, () -> new SoundReader(picture, 0));
        assertTrue(Shadow.<Extractor>extract(picture).closed);

        // Android has told no rate of this sound
        MediaFormat broken = new MediaFormat();
        broken.setString(MediaFormat.KEY_MIME, "audio/raw");
        MediaExtractor sound = sound("broken.pcm", broken, new byte[8]);
        assertThrows(IOException.class, () -> new SoundReader(sound, 0));
        assertTrue(Shadow.<Extractor>extract(sound).closed);
    }

    /** A file with one track. What is decoded is the bytes of the track themselves. */
    private MediaExtractor sound(String name, MediaFormat format, byte[] bytes) throws IOException {
        Uri uri = file(name, new byte[0]);
        ShadowMediaExtractor.addTrack(DataSource.toDataSource(context, uri), format, bytes);
        ShadowMediaCodec.addDecoder("audio/raw", new ShadowMediaCodec.CodecConfig(16, 16, (in, out) -> out.put(in)));
        MediaExtractor extractor = new MediaExtractor();
        extractor.setDataSource(context, uri, null);
        return extractor;
    }

    private static byte[] pcm(int... samples) {
        ByteBuffer bytes = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.nativeOrder());
        for (int sample : samples) bytes.putShort((short) sample);
        return bytes.array();
    }

    private static List<Float> readAll(SoundReader reader) throws IOException {
        var samples = new ArrayList<Float>();
        while (reader.read((mono, count, rate) -> { for (int i = 0; i < count; i++) samples.add(mono[i]); })) {}
        return samples;
    }

    private void whole(SoundFile sound, Uri uri) throws IOException {
        assertEquals(uri, sound.uri());
        assertFalse(sound.indexed());
        assertFalse(sound.pieced());
        assertEquals(321, sound.from(321, 654));
        DataSource source = DataSource.toDataSource(context, uri);
        ShadowMediaPlayer.addMediaInfo(source, new ShadowMediaPlayer.MediaInfo(5000, 0));
        ShadowMediaExtractor.addTrack(source, MediaFormat.createAudioFormat("audio/raw", 8000, 1), new byte[0]);

        MediaPlayer player = new MediaPlayer();
        MediaExtractor extractor = new MediaExtractor();
        try {
            assertNull(sound.open(321, player));
            assertEquals(source, shadowOf(player).getDataSource());
            assertFalse(shadowOf(player).isPrepared());
            assertNull(sound.open(321, extractor));
            assertEquals("audio/raw", extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME));
        } finally {
            player.release();
            extractor.release();
        }
    }

    private void addTitle(Uri uri) {
        ShadowMediaMetadataRetriever.addMetadata(DataSource.toDataSource(context, uri), TITLE, "Whole track");
    }

    private Uri file(String name, byte[] bytes) throws IOException {
        File file = files.newFile(name);
        Files.write(file.toPath(), bytes);
        return Uri.fromFile(file);
    }

    private static byte[] mp3() {
        byte[] bytes = new byte[FRAMES * 2 * FRAME + GARBAGE];
        for (int i = 0; i < FRAMES * 2; i++) {
            int at = i * FRAME + (i < FRAMES ? 0 : GARBAGE);
            bytes[at] = (byte) 0xff;
            bytes[at + 1] = (byte) 0xf3;
            bytes[at + 2] = (byte) 0x80;
            bytes[at + 3] = (byte) 0x44;
        }
        return bytes;
    }

    private static byte[] page(int stream, int flags, String packet) {
        byte[] payload = packet.getBytes(StandardCharsets.ISO_8859_1);
        byte[] page = new byte[28 + payload.length];
        System.arraycopy(new byte[]{'O', 'g', 'g', 'S'}, 0, page, 0, 4);
        page[5] = (byte) flags;
        page[14] = (byte) stream;
        page[26] = 1;
        page[27] = (byte) payload.length;
        System.arraycopy(payload, 0, page, 28, payload.length);
        return page;
    }

    private static byte[] join(byte[]... pieces) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] piece : pieces) out.writeBytes(piece);
        return out.toByteArray();
    }

    /** Read exactly what was handed to Android. */
    private static byte[] audio(MediaDataSource source) throws IOException {
        try (source) {
            byte[] bytes = new byte[(int) source.getSize()];
            int at = 0;
            while (at < bytes.length) {
                int read = source.readAt(at, bytes, at, bytes.length - at);
                assertTrue("source ended early", read > 0);
                at += read;
            }
            return bytes;
        }
    }

    @Implements(MediaPlayer.class)
    public static class Player extends ShadowMediaPlayer {
        private long length;
        private byte[] audio;

        @Implementation @Override protected void setDataSource(FileDescriptor file, long offset, long length) throws IOException {
            this.length = length;
            super.setDataSource(file, offset, length);
        }

        @Implementation @Override protected void setDataSource(MediaDataSource source) throws IOException {
            audio = audio(source);
        }
    }

    @Implements(MediaExtractor.class)
    public static class Extractor extends ShadowMediaExtractor {
        private long length;
        private byte[] audio;

        private long seekUs = -1, sampleUs;
        private int seekMode = -1;
        private boolean closed;

        @Implementation protected void seekTo(long us, int mode) {
            seekUs = us;
            seekMode = mode;
        }

        @Implementation protected long getSampleTime() { return sampleUs; }

        @Implementation @Override protected boolean advance() {
            sampleUs += 2000;   // two frames at 1000 Hz
            return super.advance();
        }

        private static int released;

        @Implementation protected void release() {
            closed = true;
            released++;
        }

        @Implementation @Override protected void setDataSource(FileDescriptor file, long offset, long length) {
            this.length = length;
            super.setDataSource(file, offset, length);
        }

        @Implementation @Override protected void setDataSource(MediaDataSource source) {
            try {
                audio = audio(source);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
    }

    @Implements(MediaCodec.class)
    public static class PcmCodec extends ShadowMediaCodec {
        private static boolean closed;
        /** So many times the decoder has nothing to give yet. */
        private static int silent;
        /** What the decoder tells about its sound; null: the same as the file. */
        private static MediaFormat decoded;
        /** The buffer that was given out last and has not come back; a real decoder has only a few of them. */
        private int held = -1;

        @Implementation protected void native_release() { closed = true; }

        @Implementation @Override protected MediaFormat getOutputFormat() { return decoded != null ? decoded : super.getOutputFormat(); }

        @Implementation @Override protected void releaseOutputBuffer(int index, boolean render) {
            if (index == held) held = -1;
            super.releaseOutputBuffer(index, render);
        }

        @Implementation @Override protected int native_dequeueOutputBuffer(MediaCodec.BufferInfo info, long us) {
            assertEquals("the buffer before was not given back", -1, held);
            if (silent == 0) {
                int index = super.native_dequeueOutputBuffer(info, us);
                if (index >= 0) held = index;
                return index;
            }
            silent--;
            return MediaCodec.INFO_TRY_AGAIN_LATER;
        }
    }

    @Implements(MediaMetadataRetriever.class)
    public static class Metadata extends ShadowMediaMetadataRetriever {
        private byte[] audio;

        @Implementation @Override protected void setDataSource(MediaDataSource source) {
            try {
                audio = audio(source);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
    }
}
