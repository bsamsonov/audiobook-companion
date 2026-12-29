package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadheard.BookWords;
import io.github.bsamsonov.listenreadheard.LiveMap;
import io.github.bsamsonov.listenreadkit.text.Books;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.text.Layout;
import android.text.Spanned;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import org.robolectric.shadows.ShadowMediaPlayer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class FeedScreen {
    static final String SOUND = "voice.wav";
    static final int DURATION = 300_000;

    final TestApp app;
    final FeedInsides insides;

    FeedScreen() throws IOException {
        app = new TestApp();
        insides = new FeedInsides(app);
    }

    File sound(String folder, String name) throws IOException {
        ShadowMediaPlayer.setMediaInfoProvider(source -> new ShadowMediaPlayer.MediaInfo(DURATION, 5));
        File dir = app.folder(folder);
        byte[] wav = new byte[DURATION * 8];
        System.arraycopy(new byte[]{'R', 'I', 'F', 'F'}, 0, wav, 0, 4);
        Files.write(dir.toPath().resolve(name), wav);
        return dir;
    }

    void book(String folder, Map<String, Long> times, List<String> paragraphs, String... moreAudio) throws IOException {
        File dir = sound(folder, SOUND);
        File text = new File(dir, "book.epub");
        TestBooks.epub(text, folder, paragraphs.toArray(String[]::new));
        if (times.isEmpty()) return;
        List<String> blocks = Books.open(text).blocks.stream().map(block -> block.text).toList();
        List<String> names = new ArrayList<>(List.of(SOUND));
        for (String name : moreAudio) {
            sound(folder, name);
            names.add(name);
        }
        long[] sizes = names.stream().mapToLong(name -> new File(dir, name).length()).toArray();
        LiveMap map = new LiveMap(new BookWords(blocks), folder, names, sizes);
        StringBuilder file = new StringBuilder(map.head()).append('\n');
        for (int i = 0; i < names.size(); i++) {
            file.append("#audio\t").append(names.get(i)).append('\t').append(sizes[i]).append('\t').append(DURATION).append('\n');
        }
        file.append("#part\t0\t0\t").append(DURATION).append("\t1\n");
        int index = 0;
        for (String block : blocks) {
            var words = BookWords.WORD.matcher(block);
            while (words.find()) {
                Long ms = times.get(words.group());
                if (ms != null) file.append(ms).append('\t').append(index).append('\n');
                index++;
            }
        }
        Files.writeString(dir.toPath().resolve(TestApp.MAP), file.append("#end\n"));
    }

    void start(String folder) {
        app.lastBook(folder);
        app.start();
    }

    ListView list() {
        ListView list = (ListView) app.find(v -> v instanceof ListView);
        assertNotNull(app.shown().toString(), list);
        return list;
    }

    void layout() {
        ListView list = list();
        list.forceLayout();
        list.measure(View.MeasureSpec.makeMeasureSpec(list.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(list.getHeight(), View.MeasureSpec.EXACTLY));
        list.layout(list.getLeft(), list.getTop(), list.getRight(), list.getBottom());
    }

    List<TextView> rows() {
        ListView list = list();
        List<TextView> rows = new ArrayList<>();
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof TextView row && row.getLayout() != null) rows.add(row);
        }
        return rows;
    }

    TextView row(String words) {
        for (TextView row : rows()) if (row.getText().toString().contains(words)) return row;
        throw new AssertionError("no row with " + words + " among " + app.shown());
    }

    record Line(TextView row, int number, int top, int bottom, float left, float right) {
        float x() { return (left + right) / 2; }
        float y() { return (top + bottom) / 2f; }
    }

    /** The line relative to the list, and the horizontal bounds of the word in it. */
    Line line(String word) {
        TextView row = row(word);
        int offset = row.getText().toString().indexOf(word);
        Layout l = row.getLayout();
        int line = l.getLineForOffset(offset);
        int y = row.getTop() + row.getTotalPaddingTop(), x = row.getLeft() + row.getTotalPaddingLeft();
        return new Line(row, line, y + l.getLineTop(line), y + l.getLineBottom(line),
                x + l.getPrimaryHorizontal(offset), x + l.getPrimaryHorizontal(offset + word.length()));
    }

    void lineAt(String word, int top) {
        list().scrollListBy(line(word).top() - top);
        app.settle();
    }

    record Edge(String line, int top) {}

    Edge edge() {
        for (TextView row : rows()) {
            Layout l = row.getLayout();
            int top = row.getTop() + row.getTotalPaddingTop();
            int line = l.getLineForVertical(Math.max(0, list().getListPaddingTop() - top));
            if (top + l.getLineBottom(line) <= list().getListPaddingTop()) continue;
            return new Edge(l.getText().subSequence(l.getLineStart(line), l.getLineEnd(line)).toString(), top + l.getLineTop(line));
        }
        throw new AssertionError("no line at the edge among " + app.shown());
    }

    <T> List<String> marks(Class<T> kind) {
        List<String> result = new ArrayList<>();
        for (TextView row : rows()) {
            if (!(row.getText() instanceof Spanned s)) continue;
            for (T span : s.getSpans(0, s.length(), kind)) {
                result.add(s.subSequence(s.getSpanStart(span), s.getSpanEnd(span)).toString().strip());
            }
        }
        return result;
    }

    float dp(int value) { return value * app.context.getResources().getDisplayMetrics().density; }

    void tap(float x, float y) {
        long down = SystemClock.uptimeMillis();
        motion(down, MotionEvent.ACTION_DOWN, x, y);
        motion(down, MotionEvent.ACTION_UP, x, y);
        app.settle();
    }

    void motion(long down, int action, float x, float y) {
        assertTrue("point inside the list: " + x + ", " + y,
                x >= 0 && x < list().getWidth() && y >= 0 && y < list().getHeight());
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        list().dispatchTouchEvent(e);
        e.recycle();
    }
}
