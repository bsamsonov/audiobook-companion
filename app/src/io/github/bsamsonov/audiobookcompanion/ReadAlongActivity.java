package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.text.Block;
import io.github.bsamsonov.listenreadkit.text.Book;
import io.github.bsamsonov.listenreadkit.text.Books;
import io.github.bsamsonov.listenreadkit.ui.ThemedActivity;
import io.github.bsamsonov.listenreadkit.text.TocEntry;
import io.github.bsamsonov.listenreadkit.ui.TranslationLanguage;
import io.github.bsamsonov.listenreadkit.ui.Ui;
import io.github.bsamsonov.listenreadkit.ui.WordCard;
import io.github.bsamsonov.listenreadkit.core.Words;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.UnderlineSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Listening and reading together: the text of the book as a tape, the sentence that is heard now highlighted, a tap on a word
 * pauses the book and opens the translation. The audio is {@link ReadAlongPlayer}; the highlight comes from a {@link SyncMap}.
 * Debug: {@code adb logcat -s AudiobookCompanion} tells the place of the player at every change of the sentence.
 */
public class ReadAlongActivity extends ThemedActivity {
    private static final String TAG = "AudiobookCompanion";
    /** On a tablet the lines of the text do not get longer than this, dp. */
    private static final int MAX_WIDTH = 720;
    /** Less height than this is left while the keyboard is shown, dp: the margins and buttons, and the lines at the usual size of the text. */
    private static final int LOW_ROOM = 360, LOW_ROOM_LINES = 120;
    private static final int REQ_TREE = 10, REQ_NOTIFICATIONS = 11, REQ_TEXT = 13;
    private static final String PREF_TREE = "last_tree", PREF_NOTIFICATIONS_ASKED = "notifications_asked";
    private static final int TICK_MS = 75;
    private static final int KEEP = Integer.MIN_VALUE;
    /** In dp: how far from a word a tap still means it. */
    private static final int REACH_X = 40, REACH_Y = 8;
    /** Continue after a card goes back to the sentence start no further than this: more is a gap in the sync map. */
    private static final long CARD_RESTART_MAX_MS = 60_000;

    /** The book as the screen needs it. */
    private static final class Loaded {
        String access, key, title, folder, note = "", syncWarning = "";
        Book book;
        Sentences sentences;
        SyncMap map;
        /** The map made on this phone, when the book comes without one. */
        LiveMap live;
        /** The first words of the chapters, to be found in the sound; only with live. */
        int[] chapters;
        /** The words heard, when there is no text; book, sentences and map are made of them and replaced as they grow. */
        HeardText heard;
        HeardBook heardBook;
        /** The reader has added the text; it is read from inside the app. */
        boolean added;
        /** The added text is to be copied to the folder, see {@link TextCopy}. */
        boolean toCopy;
        /** How the text file of the folder was read; null if there is none, or the reader's own text took its place. */
        FolderText.State folderText;
        /** A text was added: this one is to be read again, also if another book was being opened then. */
        boolean outdated;
        /** Where live or heard is kept. */
        File liveFile;
        FolderCopy folderCopy;
        /** The place found in the folder; null after it was looked at, or if it could not be read. */
        FolderPlace.Look place;
        /** Set if the map has come with the book. */
        ReadyMap ready;
        /** A book without audio: the fields of the sound are empty then. */
        AloudBook aloud;
        String aloudMet;
        AloudVoice voice;
        DocumentFolder documents;
        /** See {@link TextChange#print}. */
        long textPrint;
        List<Uri> audio = new ArrayList<>();
        List<String> names = new ArrayList<>();
        long[] sizes = {};

        Listened<?> sound() { return live != null ? live : heard; }

        /** {@link SyncMap#timeOf}; in a text made of the sound also of a sentence whose first word follows a place not heard yet. */
        long[] timeOf(Position p) {
            return heardBook == null ? map.timeOf(p) : heardBook.gapOf(p.block) != null ? null : heardBook.timeOf(p);
        }
    }

    /** Survives the restart of the screen (day and night); the book is parsed once. */
    private static Loaded kept;

    /** Opens books and changes their texts; see {@link #queue}. */
    private static final KeyedSerial WORKER = new KeyedSerial("book-open");
    /** Makes the text of the words heard; asks no folder. */
    private static final ExecutorService ASSEMBLER = Executors.newSingleThreadExecutor();

    private final Handler main = new Handler(Looper.getMainLooper());
    private ReadAlongPlayer player;
    private MapMaker maker;
    private PlaceKeeper places;
    private final PlaceKeeper.Screen placeScreen = new PlaceKeeper.Screen() {
        @Override public boolean ready() { return started && !loadingBook && !card.isOpen(); }

        @Override public void taken(BookPlaces.Place place) {
            Toast.makeText(ReadAlongActivity.this, getString(R.string.place_taken,
                    LibraryDialog.position(ReadAlongActivity.this, place.file(), place.ms())), Toast.LENGTH_LONG).show();
        }

        @Override public void forgotten() { Toast.makeText(ReadAlongActivity.this, R.string.place_forgotten, Toast.LENGTH_LONG).show(); }

        @Override public void listed(List<FolderCopy.Document> files, long asked) {
            if (loaded == null) return;
            OwnCopy.View view = loaded.documents.listedView(files, asked);
            if (view != null && TextChange.readAgain(loaded.ready, player.wanted(), view.opened(), view.files(), loaded.names)) readAgain();
        }
    };
    private AloudKeeper aloudPlaces;
    private final AloudKeeper.Screen aloudScreen = new AloudKeeper.Screen() {
        @Override public boolean ready() { return placeScreen.ready(); }
        @Override public void taken(int percent) { Toast.makeText(ReadAlongActivity.this, getString(R.string.place_taken, percent + "%"), Toast.LENGTH_LONG).show(); follow(); }
        @Override public void forgotten() { placeScreen.forgotten(); follow(); }
        @Override public void replaced() { readAgain(); }
        private void follow() { if (loaded != null && loaded.voice != null) loaded.voice.move(aloudPlaces.place()); }
    };
    private SpeechModel speech;
    private final Runnable liveListener = this::liveChanged, speechListener = this::startLive;
    private SharedPreferences prefs;
    private Loaded loaded;
    /** Written on the main thread. */
    private volatile LoadGeneration generation;
    private String requestedAccess = "";
    private boolean restoringPosition, loadingBook;
    private static final String STATE_TEXT_FOR = "text_for", STATE_TEXT = "text";
    /** The key of the book the system window is open for, and the text chosen in it; both also outlive the process. */
    private String textFor;
    private Uri chosenText;
    /** The keys of the books a text is being added to: the work goes on when the screen is built anew. Main thread only. */
    private static final Set<String> ADDING = new HashSet<>();
    /** The screen that hears of an added text; null if there is none. */
    private static ReadAlongActivity screen;
    /** The block of a heading the text is sent to, until the list is laid out there; -1: none. */
    private int headingAsked = -1;
    /** The voice was sent to this place and its first word is not heard yet: the text waits here, not at the last word before. */
    private Position awaited;
    private int awaitedJumps;
    /** The wait has just ended: the voice may be at a place far below the one shown. */
    private boolean arrived;
    private boolean night;
    private boolean destroyed;
    private boolean started;

    private TextView title, chapterTitle, status;
    private Button toCurrent, fromHere, play, startLanguage;
    private Button back, forward, contents;
    private LibraryDialog library;
    private AlertDialog notOpened;   // about a book of the list
    private LinearLayout overlay, navigation;
    private TextView cover;
    private Button wasHere;
    private ListView list;
    private WordCard card;
    private final Tape tape = new Tape();

    /** The sentence heard now (index in {@link Sentences}), -1 before the first word, in a gap of the map or without one. */
    private int current = -1;
    /** The sentence the text was last brought to: the current one, in a gap of the map the last before it. */
    private int place = -1;
    /** The text follows the voice until the owner scrolls it away. */
    private boolean autoScroll = true;
    private boolean resumeAfterCard;
    /** {file, ms, moves} where the voice stopped when the card opened; null: the card must not move the voice back. */
    private long[] cardStop;
    private boolean touching;
    /** The anchor remains until release, even if Back has cancelled the selection. */
    private Hit selectionAnchor, selection;
    private Object caughtBack;   // while the back gesture is for the card or the selection (Android 13)
    private Words marked;
    private int markedBlock = -1;
    /** The word of the open card, for a second tap on it. */
    private Words shown;
    private int shownBlock = -1;
    private int markedTop = KEEP;
    /** The screen is turned or the window resized: this layout may leave the marked word under the card. */
    private boolean resized;
    private long lastLogged = -1;
    /** The word heard now: underlined in place, the line is not rebuilt for it. */
    private final UnderlineSpan underline = new UnderlineSpan();
    private int heardBlock = -1, heardStart, heardEnd;
    /** The row the underline sits on. */
    private TextView underlined;
    private int controlsState = -1;
    private float fontSp;
    private int chapterBlock = KEEP;
    private TocEntry displayedChapter;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tick();
            if (started) main.postDelayed(this, TICK_MS);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        player = ReadAlongPlayer.get(this);
        maker = MapMaker.get(this);
        places = PlaceKeeper.get(this);
        aloudPlaces = AloudKeeper.get(this);
        if (!Aloud.available(this)) aloudPlaces.leave();   // turned off while this screen was gone
        speech = SpeechModel.get(this);
        speech.addListener(speechListener);
        prefs = getSharedPreferences(ReadAlongPlayer.PREFS, MODE_PRIVATE);
        if (saved != null) {
            textFor = saved.getString(STATE_TEXT_FOR);
            String text = saved.getString(STATE_TEXT);
            chosenText = text == null ? null : Uri.parse(text);
        }
        fontSp = SettingsActivity.readTextSize(this);
        int pad = dp(20);

        title = new TextView(this);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.kit_text));
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chapterTitle = new TextView(this);
        chapterTitle.setTextSize(14);
        chapterTitle.setTextColor(getColor(R.color.kit_muted));
        chapterTitle.setSingleLine();
        chapterTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chapterTitle.setVisibility(View.GONE);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackgroundColor(getColor(R.color.kit_surface));
        top.setPadding(pad, dp(8), pad, dp(8));
        top.addView(title);
        top.addView(chapterTitle);

        status = new TextView(this);
        status.setTextSize(14);
        status.setTextColor(getColor(R.color.kit_muted));
        status.setPadding(pad, dp(4), pad, dp(4));
        status.setVisibility(View.GONE);
        status.setOnClickListener(v -> { if (offered()) SpeechModelDialog.show(this); });
        status.setClickable(false);

        list = new ListView(this) {
            private final GestureDetector taps = new GestureDetector(ReadAlongActivity.this,
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override public boolean onSingleTapUp(MotionEvent e) {
                            Hit hit = find(e.getX(), e.getY());
                            HeardBook.Gap gap = card.isOpen() ? null : gapAt(e);
                            if (gap != null) jump(new long[]{gap.file(), gap.from()}, true);
                            else if (hit != null) openCard(hit, false);
                            else card.close();   // a tap past the words
                            return false;
                        }

                        @Override public void onLongPress(MotionEvent e) { beginSelection(e); }
                    });

            @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
                super.onSizeChanged(w, h, oldW, oldH);   // forgets a position set before
                if (card.isOpen()) {
                    if (markedTop != KEEP) {
                        setSelectionFromTop(markedBlock, markedTop - getListPaddingTop());
                        markedTop = KEEP;
                    }
                    if (resized) afterLayoutForBook(() -> showMarked());
                } else if (headingAsked >= 0) {   // the status line has come or gone in the same moment
                    setSelectionFromTop(headingAsked, 0);
                } else if (autoScroll && !restoringPosition) {
                    postForBook(() -> follow(true));
                }
                resized = false;
            }

            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                headingAsked = -1;
            }

            @Override public boolean dispatchTouchEvent(MotionEvent e) {
                int action = e.getActionMasked();
                touching = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
                if (selectionAnchor != null) {
                    if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) extendSelection(e);
                    if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) cancelSelection();
                    if (!touching) {
                        Hit chosen = selection;
                        selectionAnchor = selection = null;
                        taps.onTouchEvent(e);
                        if (chosen != null) openCard(chosen, true);
                        updateBack();
                    }
                    return true;
                }
                taps.onTouchEvent(e);
                return super.dispatchTouchEvent(e);
            }

            private void beginSelection(MotionEvent e) {
                Hit hit = find(e.getX(), e.getY());
                if (!touching || hit == null || !canTranslate(hit)) return;
                selectionAnchor = selection = hit;
                updateBack();
                if (!card.isOpen()) {
                    resumeAfterCard = wantedBeforeCard();
                    cardStop = stopPlace();
                }
                pauseSound();
                updateControls();
                // End the list's own gesture before the finger starts to drag across words.
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                smoothScrollBy(0, 0);
                Ui.buzz(this);
                overlay.setVisibility(View.GONE);
                mark(hit.words, hit.block);
            }
        };
        list.setDivider(null);
        list.setClipToPadding(false);
        list.setPadding(0, dp(8), 0, dp(24));
        list.setSelector(android.R.color.transparent);
        list.setAdapter(tape);
        Ui.scrollbar(list, getColor(R.color.kit_text));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) {
                // Only the finger: the scrolling of the app itself is a fling
                if (state == SCROLL_STATE_TOUCH_SCROLL && !card.isOpen()) setAutoScroll(false);
                scrolling = state != SCROLL_STATE_IDLE;
            }
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                int audio = audioBlock();
                if (audio < 0) updateChapter(Chapters.named(audio, autoScroll, player.file(), player.ms(), first));
            }
        });

        toCurrent = Ui.button(this, false);
        Ui.style(toCurrent, Ui.SECOND);   // over the text it needs a ground
        toCurrent.setText(R.string.back_to_current);
        toCurrent.setOnClickListener(v -> {
            setAutoScroll(true);
            follow(true);
        });
        fromHere = Ui.button(this, true);
        fromHere.setText(R.string.play_from_here);
        fromHere.setOnClickListener(v -> playFromHere());
        overlay = new LinearLayout(this);
        overlay.setGravity(Gravity.CENTER);
        overlay.setPadding(dp(12), dp(8), dp(12), dp(12));
        overlay.addView(toCurrent, new LinearLayout.LayoutParams(0, dp(48), 1));
        View gap = new View(this);
        overlay.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
        overlay.addView(fromHere, new LinearLayout.LayoutParams(0, dp(48), 1));
        overlay.setVisibility(View.GONE);

        cover = new TextView(this);
        cover.setTextSize(18);
        cover.setTextColor(getColor(R.color.kit_muted));
        cover.setBackgroundColor(getColor(R.color.kit_background));
        cover.setGravity(Gravity.CENTER);
        cover.setPadding(dp(32), pad, dp(32), dp(64));
        cover.setOnClickListener(v -> { if (!speech.installed()) SpeechModelDialog.show(this); });
        cover.setVisibility(View.GONE);
        wasHere = Ui.button(this, false);
        Ui.style(wasHere, Ui.SECOND);
        wasHere.setText(R.string.was_here);
        wasHere.setOnClickListener(v -> goBack());
        wasHere.setVisibility(View.GONE);

        ScrollView start = new ScrollView(this);
        start.setTag("empty");
        Ui.scrollbar(start, getColor(R.color.kit_text));
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setPadding(pad, dp(28), pad, pad);
        TextView intro = new TextView(this);
        intro.setTextSize(18);
        intro.setTextColor(getColor(R.color.kit_text));
        intro.setText(R.string.start_intro);
        intro.setPadding(0, 0, 0, dp(24));
        empty.addView(intro);
        empty.addView(LibraryDialog.chooseButton(this, this::chooseFolder));
        startButton(empty, Ui.button(this, false), R.string.try_sample, () -> selectBook(SampleBook.tree()));
        startLanguage = Ui.button(this, false);
        startButton(empty, startLanguage, R.string.start_language, () -> startActivity(TranslationLanguage.screen(this)));
        showStartLanguage();
        start.addView(empty);

        FrameLayout text = new FrameLayout(this);
        text.addView(list);
        text.addView(cover);
        text.addView(start);
        text.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), Gravity.BOTTOM);
        under.setMargins(dp(12), 0, dp(12), dp(12));
        text.addView(wasHere, under);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(top);
        // The status line has a visibility of its own, so the layout hides it through its holder
        FrameLayout statusLine = new FrameLayout(this);
        statusLine.addView(status);
        column.addView(statusLine);
        column.addView(text, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        card = new WordCard(this, this::cardClosed, SettingsActivity.WORD_CARD_CONFIG, Translators.source(this));
        // The same weight as the text: a half each, whatever the number of senses
        column.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        contents = Ui.bigButton(this, false);
        contents.setText(R.string.contents_button);
        fitLabel(contents);
        contents.setOnClickListener(v -> showContents());
        Button books = Ui.bigButton(this, false);
        books.setText(R.string.library);
        fitLabel(books);
        books.setContentDescription(getString(R.string.library));
        books.setOnClickListener(v -> showLibrary());
        Button more = Ui.bigButton(this, false);
        more.setText("⋮");
        more.setTextSize(26);
        more.setContentDescription(getString(R.string.menu));
        more.setOnClickListener(v -> showMenu());
        navigation = new LinearLayout(this);
        navigation.setBaselineAligned(false);   // the larger sign of the menu would push the other buttons down
        navigation.setBackgroundColor(getColor(R.color.kit_surface));
        navigation.setPadding(dp(12), dp(8), dp(12), 0);
        LinearLayout.LayoutParams contentsWidth = new LinearLayout.LayoutParams(0, dp(56), 2);
        contentsWidth.setMarginEnd(dp(8));
        navigation.addView(contents, contentsWidth);
        LinearLayout.LayoutParams booksWidth = new LinearLayout.LayoutParams(0, dp(56), 1);
        booksWidth.setMarginEnd(dp(8));
        navigation.addView(books, booksWidth);
        navigation.addView(more, dp(56), dp(56));
        column.addView(navigation);

        // What is needed on the run: under the thumb, always in the same place
        back = Ui.bigButton(this, false);
        back.setText(icon(R.drawable.back));
        back.setContentDescription(getString(R.string.sentence_back));
        back.setOnClickListener(v -> { Ui.buzz(v); skip(-1); });
        forward = Ui.bigButton(this, false);
        forward.setText(icon(R.drawable.forward));
        forward.setContentDescription(getString(R.string.sentence_forward));
        forward.setOnClickListener(v -> { Ui.buzz(v); skip(1); });
        play = Ui.bigButton(this, true);
        play.setOnClickListener(v -> { Ui.buzz(v); toggle(); });
        LinearLayout controls = new LinearLayout(this);
        controls.setTag("controls");
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        side.setMarginEnd(dp(12));
        controls.addView(back, side);
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2);
        middle.setMarginEnd(dp(12));
        controls.addView(play, middle);
        controls.addView(forward, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        FrameLayout bottom = new FrameLayout(this);
        bottom.setBackgroundColor(getColor(R.color.kit_surface));
        bottom.setPadding(dp(12), dp(8), dp(12), dp(8));
        bottom.setElevation(dp(12));
        bottom.addView(controls, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(Ui.BIG)));
        bottom.addView(card.buttons, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(bottom);

        FrameLayout root = new FrameLayout(this) {
            private int lastRoom, lastHeight;

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
                column.getLayoutParams().width = Math.min(room, dp(MAX_WIDTH));
                int height = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();   // the bars come later
                if (room != lastRoom || height != lastHeight) resized = true;
                lastRoom = room;
                lastHeight = height;
                // With the keyboard on the screen an own translation is typed in a card which has all the room
                int low = dp(Math.round(LOW_ROOM + LOW_ROOM_LINES * getResources().getConfiguration().fontScale));
                int above = card.setLowRoom(height < low) ? View.GONE : View.VISIBLE;
                top.setVisibility(above);
                statusLine.setVisibility(above);
                text.setVisibility(above);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        root.setFitsSystemWindows(true);   // Android 15 draws edge to edge: the bars are padded here
        root.setBackgroundColor(getColor(R.color.kit_background));
        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
        setContentView(root);
        night = isNight(getResources().getConfiguration());
        Ui.systemBars(getWindow());
        WordCard.prepare(getApplicationContext());
        player.setSkipper(this::skip);

        String tree = requestedAccess = lastBook();
        if (kept != null && !kept.outdated && kept.access.equals(tree)) {
            generation = new LoadGeneration(tree);
            show(kept);
        } else if (!tree.isEmpty()) open(Uri.parse(tree));
        else {
            kept = null;
            if (player.loaded()) player.unload();
            showEmpty(true);
        }
        updateControls();
        screen = this;
        if (ADDING.isEmpty() && AddedText.interrupted(this, chosenText == null ? null : textFor)) {
            new AlertDialog.Builder(this).setMessage(R.string.add_interrupted).setPositiveButton(android.R.string.ok, null).show();
        }
        addChosenText();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(STATE_TEXT_FOR, textFor);
        if (chosenText != null) out.putString(STATE_TEXT, chosenText.toString());
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        Boolean chosen = chosenNight(this);
        redrawFor(chosen != null ? chosen : isNight(c));
    }

    /** The colors are set when the screen is built: day and night build it anew. */
    private void redrawFor(boolean wanted) {
        if (wanted != night || themeOverrideChanged()) buildAnew();
    }

    private void buildAnew() {
        cancelSelection();
        card.close();   // so that the book goes on
        recreate();
    }

    @Override protected void onResume() {
        super.onResume();
        boolean aloud = Aloud.available(this), leaves = AloudShelf.leaves(aloud, AloudShelf.prefs(this), requestedAccess);
        if (leaves) buildAnew();
        if (leaves || !aloud && loaded != null && loaded.aloud != null) {   // it may still be shown while another book is being opened
            Aloud.only(this, null);   // the closed card may have let the voice go on
            aloudPlaces.leave();
        }
        if (leaves) return;
        showStartLanguage();   // chosen on its screen meanwhile
        Boolean chosen = chosenNight(this);   // changed in the settings while this screen was behind them
        redrawFor(chosen != null ? chosen : isNight(getResources().getConfiguration()));
        float size = SettingsActivity.readTextSize(this);
        if (size != fontSp) {
            fontSp = size;
            tape.notifyDataSetChanged();
            if (autoScroll && !card.isOpen()) postForBook(() -> follow(true));
        }
    }

    @Override public void onRequestPermissionsResult(int req, String[] names, int[] results) {
        card.onRequestPermissionsResult(req);   // refused: the word goes to the file only
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        maker.show(liveListener);
        places.show(placeScreen);
        aloudPlaces.show(aloudScreen);
        if (loaded != null && loaded.outdated && !loadingBook) open(Uri.parse(loaded.access));   // the last try failed
        else liveChanged();   // it may have grown behind a dark screen
        card.setInsertsCopied(ChatGptSettings.insertsCopied(this));
        card.onStart();
        current = -2;   // forces the sentence to be found anew and the text to be put in place
        main.removeCallbacks(ticker);
        main.post(ticker);
    }

    @Override protected void onStop() {
        cancelSelection();
        selectionAnchor = null;
        touching = false;
        started = false;
        maker.hide(liveListener);
        card.onStop();
        updateBack();
        main.removeCallbacks(ticker);
        player.save();
        places.hide(placeScreen);
        aloudPlaces.hide(aloudScreen);
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (voiceDialog != null) voiceDialog.dismiss();   // the download goes on
        destroyed = true;
        if (screen == this) screen = null;
        speech.removeListener(speechListener);
        stopFinding(true);
        if (speedDialog != null) {
            restoreSpeed(loaded == null ? null : loaded.voice);
            speedDialog.dismiss();
        }
        closeContents();
        if (library != null) library.dismiss();
        card.onDestroy();
        if (menuDialog != null) menuDialog.dismiss();
        player.setSkipper(null);
        super.onDestroy();
    }

    /** Until Android 12: newer versions call {@link #back} only while there is something to close. */
    @Override public void onBackPressed() {
        if (backIsOurs()) back();
        else super.onBackPressed();
    }

    private boolean backIsOurs() { return selectionAnchor != null || card.isOpen(); }

    private void back() {
        if (selectionAnchor != null) cancelSelection();
        else if (!card.onBack()) card.close();
    }

    /** After every change of the selection or the card: otherwise the system closes the app instead of the card. */
    private void updateBack() {
        boolean ours = backIsOurs();
        if (ours && caughtBack == null) caughtBack = Compat.catchBack(this, this::back);
        else if (!ours && caughtBack != null) {
            Compat.releaseBack(this, caughtBack);
            caughtBack = null;
        }
    }

    // ---------------------------------------------------------------- choosing and loading

    /** The language of the phone needs its dictionary downloaded; the words are translated into Russian until then. */
    private void showStartLanguage() {
        String offer = TranslationLanguage.offer(this);
        startLanguage.setText(offer == null ? getString(R.string.start_language, TranslationLanguage.name(this))
                : getString(R.string.start_language_offer, offer));
    }

    /** One line of the lower row: with a large system font the label becomes smaller instead of being cut. */
    private static void fitLabel(Button b) {
        b.setAutoSizeTextTypeUniformWithConfiguration(8, 16, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    private void startButton(LinearLayout content, Button button, int label, Runnable action) {
        button.setText(label);
        button.setMaxLines(Integer.MAX_VALUE);
        button.setMinimumHeight(dp(Ui.BIG));
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams width = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        width.bottomMargin = dp(8);
        content.addView(button, width);
    }

    private String lastBook() {
        return AloudShelf.last(Aloud.available(this), AloudShelf.prefs(this).getString(AloudShelf.OPEN, null), prefs.getString(PREF_TREE, ""));
    }

    private void showLibrary() {
        if (library != null) return;
        player.save();
        library = new LibraryDialog(this, prefs, this::lastBook, this::chooseFolder, book -> {
            AloudShelf.chosen(AloudShelf.prefs(this), book);
            selectBook(Uri.parse(book.access()), false, book.title());
        }, () -> library = null);
    }

    /**
     * The system window goes one folder up at each Back and closes only from the first one: opened at the top of the storage and
     * not at the last folder, it comes back to the app at once.
     */
    private void chooseFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                        DocumentsContract.buildRootUri("com.android.externalstorage.documents", "primary"))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_TREE);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQ_TEXT) {
            chosenText = result == RESULT_OK && data != null ? data.getData() : null;
            if (chosenText == null) textFor = null;
            else addChosenText();
            return;
        }
        if (request != REQ_TREE || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri tree = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(tree, data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
        } catch (SecurityException e) {
            Log.w(TAG, "persistable permission: " + Trace.of(e));
            showNotOpened(null, getString(R.string.library_permission_failed));
            return;
        }
        if (library != null) library.dismiss();   // it comes back if this is a folder of books
        selectBook(tree, true, null);
    }

    private void showLibraryFolder(Uri tree) {
        prefs.edit().putString(LibraryScanner.PREF_ROOT, tree.toString()).apply();
        if (library == null) showLibrary();
        else library.refresh();
    }

    /**
     * silent: the folder, if it has no audio. The reader goes back to Books, unless there is nothing to list yet: with the earlier
     * book on the screen the folder would look like opened.
     */
    private void showNotOpened(String silent, String why) {
        if (loaded != null || loadingBook || !prefs.getString(LibraryScanner.PREF_ROOT, "").isEmpty()) showLibrary();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(silent == null ? getString(R.string.folder_not_opened) : getString(R.string.folder_no_audio, silent))
                .setMessage(why)
                .setPositiveButton(R.string.choose_other_folder, (d, w) -> chooseFolder())
                .setNegativeButton(android.R.string.cancel, null).show();
        dialog.getWindow().setGravity(Gravity.CENTER);   // Samsung puts it at the bottom, far from the list
    }

    /** The book chosen in Books did not open: back there, with the reason over the list. */
    private void showBookNotOpened(String book, String why) {
        showLibrary();
        notOpened = new AlertDialog.Builder(this).setTitle(getString(R.string.book_not_opened, book)).setMessage(why)
                .setPositiveButton(android.R.string.ok, null).show();
        notOpened.getWindow().setGravity(Gravity.CENTER);   // as the one about a folder
    }

    private void selectBook(Uri access) { selectBook(access, false, null); }

    /** asFolder: chosen in the window of the system, so it may be a library. listed: the title of a book chosen in Books. */
    private void selectBook(Uri access, boolean asFolder, String listed) {
        if (notOpened != null) notOpened.dismiss();   // it may have come under the window of the system
        notOpened = null;
        // A new selection of the current book also cancels any different load still in flight.
        // A second grant to the same playing folder must not interrupt playback.
        boolean wanted = soundWanted() || maker.finding() && playWhenFound.get(player.pauses());   // paused only for the search
        if (bookReady() && new SameBook(loaded.access.equals(access.toString()),
                BookDocuments.sameFolder(loaded.access, access.toString()),
                asFolder && DocumentFolder.writeGrant(getContentResolver(), access)
                        && !DocumentFolder.writeGrant(getContentResolver(), Uri.parse(loaded.access)), wanted)
                .stays(loaded.book != null || loaded.folderText == null, !loaded.outdated, asFolder)) {
            requestedAccess = loaded.access;
            generation = new LoadGeneration(requestedAccess);
            loadingBook = false;
            showStatus(loaded.note);
            if (started) maker.show(liveListener);
            liveChanged();
            addChosenText();
            places.check();   // its text may be another one now
            aloudPlaces.check();
            return;
        }
        open(access, asFolder, listed);
    }

    private boolean isCurrent(LoadGeneration request) {
        return !destroyed && request != null && request.isCurrent(generation, requestedAccess);
    }

    /** One folder has one queue, whatever grant it is opened with. */
    private static String queue(String access) { return String.valueOf(BookDocuments.identity(access)); }

    private void open(Uri tree) { open(tree, false, null); }

    private void open(Uri tree, boolean checkLibrary, String listed) {
        boolean first = loaded == null && loadingBook;   // the book of the last time is not open yet
        requestedAccess = tree.toString();
        loadingBook = true;
        restoringPosition = false;
        LoadGeneration request = generation = new LoadGeneration(requestedAccess);
        showEmpty(loaded == null);
        showStatus(getString(R.string.book_loading));
        String parent = Aloud.available(this) ? AloudShelf.parent(AloudShelf.prefs(this), requestedAccess) : null;
        String met = parent == null ? null : AloudKeeper.get(this).met(AloudShelf.key(BookDocuments.identity(requestedAccess)));
        WORKER.execute(queue(requestedAccess), () -> {
            if (request != generation) return;   // another choice was made while this one waited
            Loaded l = null;
            String error = null, empty = null;
            boolean libraryFolder = false;
            try {
                l = parent != null ? readAloud(tree, Uri.parse(parent), met) : read(tree, checkLibrary);
                libraryFolder = l == null;
            } catch (IOException | RuntimeException e) {
                Log.e(TAG, "load: " + Trace.of(e));
                error = getString(parent != null ? OpenTrouble.whyFile(e) : checkLibrary ? OpenTrouble.whyChosen(e) : OpenTrouble.why(e));
                if (e instanceof BookDocuments.NoAudioException none) empty = none.folder;
            }
            Loaded result = l;
            String failed = error, silent = empty;
            boolean showFolder = libraryFolder;
            main.post(() -> {
                if (!isCurrent(request)) return;
                loadingBook = false;
                if (result == null) {
                    boolean left = loaded != null && loaded.aloud != null && aloudPlaces.place() == null;   // reading aloud was turned off meanwhile
                    if (left) {
                        loaded = null;
                        tape.notifyDataSetChanged();
                    }
                    if (loaded != null && maker.retired(loaded.sound())) dropSearch();   // nobody looks any more
                    requestedAccess = loaded == null ? lastBook() : loaded.access;
                    generation = new LoadGeneration(requestedAccess);
                    if (loaded == null) showEmpty(true);
                    if (checkLibrary || listed != null) showStatus(loaded == null ? "" : loaded.note);
                    else showTrouble(getString(R.string.book_failed, failed));
                    if (loaded != null && !loaded.access.equals(request.key)) {
                        if (loaded.outdated) open(Uri.parse(loaded.access));
                        else liveChanged();   // its copy may have been deleted meanwhile
                    }
                    if ((first || left) && !requestedAccess.isEmpty() && !requestedAccess.equals(request.key)) {
                        if (!checkLibrary && listed == null) Toast.makeText(this, getString(R.string.book_failed, failed), Toast.LENGTH_LONG).show();
                        open(Uri.parse(requestedAccess));
                    }
                    if (showFolder) showLibraryFolder(tree);
                    else if (checkLibrary) showNotOpened(silent, failed);
                    else if (listed != null) showBookNotOpened(listed, OpenTrouble.alone(failed));
                    addChosenText();
                    return;
                }
                if (result.aloud != null) AloudShelf.opened(AloudShelf.prefs(this), result.access, result.key, System.currentTimeMillis());
                else {
                    BookPlaces.opened(prefs, PREF_TREE, result.access, result.key, System.currentTimeMillis());
                    AloudShelf.closed(AloudShelf.prefs(this));
                }
                kept = result;
                show(result);
                if (result.toCopy) copyText(result);
                if (library != null) library.opened();
                addChosenText();
            });
        });
    }

    /** Off the main thread: a book without audio. */
    private Loaded readAloud(Uri file, Uri parent, String met) throws IOException {
        Loaded l = new Loaded();
        l.access = file.toString();
        l.key = AloudShelf.key(BookDocuments.identity(l.access));
        l.aloudMet = met;
        l.aloud = AloudBook.read(getApplicationContext().getContentResolver(), file, parent);
        l.folder = AloudPlace.baseName(l.aloud.name());
        l.book = l.aloud.book();
        l.sentences = l.aloud.sentences();
        l.title = l.book.title == null || l.book.title.isBlank() ? l.folder : l.book.title;
        l.voice = Aloud.voice(getApplicationContext(), l.key, l.title, l.aloud);
        return l;
    }

    /** Off the main thread: the audio in order, one book, the sync map. Null for a newly chosen library folder. */
    private Loaded read(Uri tree, boolean checkLibrary) throws IOException {
        ContentResolver cr = getApplicationContext().getContentResolver();   // it outlives the screen in the folder of the book
        Loaded l = new Loaded();
        l.access = tree.toString();
        List<BookDocuments.Document> documents;
        try {
            l.folder = BookDocuments.name(cr, tree);
            documents = BookDocuments.children(cr, tree);
        } catch (IOException | RuntimeException e) {
            if (FolderAnswers.missing(e)) throw new BookDocuments.MissingFolderException(e);
            throw e;
        }
        if (checkLibrary && BookDocuments.folderKind(cr, tree, documents, Aloud.available(getApplicationContext())) == BookDocuments.FolderKind.LIBRARY) return null;
        BookDocuments.Folder folder = BookDocuments.folder(documents);
        List<BookDocuments.Document> audio = folder.audio();
        if (audio.isEmpty()) throw new BookDocuments.NoAudioException(l.folder);
        List<String> byName = folder.names();
        l.key = BookDocuments.positionKey(getApplicationContext(), tree, prefs, byName);

        BookPlaces.retryText(getApplicationContext(), prefs, l.key);
        List<FolderCopy.Document> listed = DocumentFolder.listed(documents);
        TextCopy.Found found = AddedText.textCopy(this, l.key, new DocumentFolder(cr, tree, byName, folder.text())).look(listed);
        File added = found.look() == TextCopy.Look.INSIDE || found.look() == TextCopy.Look.OWN ? AddedText.of(this, l.key) : null;
        if (added != null) {
            try (InputStream in = new FileInputStream(added)) {
                l.book = Books.open(in, added.getName());
                l.sentences = Sentences.of(l.book);
                l.added = true;
            } catch (IOException | RuntimeException e) {   // the sound opens without it
                Log.w(TAG, "added text: " + Trace.of(e));
            }
        }
        if (l.added) Log.d(TAG, "the text was added by the reader");
        else if (folder.text() != null) {
            String id = folder.text().id();
            FolderText.Result text = FolderText.read(() -> cr.openInputStream(BookDocuments.document(tree, id)), folder.text().name());
            l.folderText = text.state();
            l.book = text.book();
            l.sentences = text.sentences();
            if (l.book == null) {
                Log.w(TAG, "text of the folder: " + Trace.of(text.error()));
                // The line of the status gives way to the progress of the recognition: said once as a message too
                l.note = l.syncWarning = getString(text.state() == FolderText.State.BROKEN ? R.string.text_broken : R.string.text_unread);
            }
        } else if (!SpeechModel.supported(this)) {
            l.note = getString(R.string.no_text);
        }

        l.textPrint = TextChange.print(l.book);
        if (l.book != null) {
            if (folder.sync() != null) {
                try (InputStream in = cr.openInputStream(BookDocuments.document(tree, folder.sync().id()))) {
                    l.map = SyncMap.read(in, l.book);
                } catch (SyncMap.HeaderException e) {
                    l.syncWarning = getString(e.version ? R.string.sync_version : R.string.sync_words);
                } catch (IOException | RuntimeException e) {   // the book opens without it
                    Log.w(TAG, "sync map: " + Trace.of(e));
                }
            } else {
                File dir = getExternalFilesDir("sync");
                File f = dir == null ? null : new File(dir, l.folder + ".sync.tsv");
                if (f != null && f.isFile()) {
                    try (InputStream in = new FileInputStream(f)) {
                        l.map = SyncMap.read(in, l.book);
                    } catch (SyncMap.HeaderException e) {
                        l.syncWarning = getString(e.version ? R.string.sync_version : R.string.sync_words);
                    } catch (IOException e) {
                        Log.w(TAG, "sync map: " + Trace.of(e));
                    }
                }
            }
            if (l.map != null && l.map.size() == 0) l.map = null;
            if (l.map == null) l.note = l.syncWarning.isEmpty() ? getString(R.string.no_sync) : l.syncWarning;
        }

        // A map of another book: the text has no such place, or (a map without the names of the files) the audio has no such file
        if (l.map != null && (l.map.lastFile() >= audio.size() || l.map.lastBlock() >= l.book.blocks.size())) {
            l.map = null;
            l.note = getString(R.string.sync_mismatch);
        }

        // The playing order is the map's own when it names the files; otherwise the order of the names
        if (l.map != null && (folder.sync() == null || !l.map.names.isEmpty())) {
            List<BookDocuments.Document> files = audio;
            List<Integer> order = l.map.audioOrder(folder.names(), folder.sync() == null ? i -> BookDocuments.audioDuration(this,
                    BookDocuments.document(tree, files.get(i).id())) : null);
            if (order == null) {
                l.map = null;
                l.note = getString(R.string.sync_mismatch);
            } else {
                audio = new ArrayList<>();
                for (int i : order) audio.add(files.get(i));
            }
        }
        folder = new BookDocuments.Folder(audio, folder.text(), folder.sync());
        l.ready = l.map == null || folder.sync() == null ? null : new ReadyMap(folder.sync().name(), !byName.equals(folder.names()));
        l.names = folder.names();
        l.sizes = folder.sizes();
        l.audio = folder.uris(tree);
        l.documents = new DocumentFolder(cr, tree, l.names, folder.text());
        if (l.added && found.look() == TextCopy.Look.OWN) l.documents.own(found.copy());
        l.toCopy = l.added && found.look() == TextCopy.Look.INSIDE;
        try { l.place = FolderPlace.look(l.documents, BookPlaces.shared(prefs, l.key)); }
        catch (IOException e) { Log.w(TAG, "place in the folder: " + Trace.of(e)); }
        if (l.book != null && l.map == null && SpeechModel.supported(this)) {
            BookWords words = AddedText.words(l.book);
            if (!words.english()) leaveOtherText(l, words);
            else {
                l.live = new LiveMap(words, l.folder, l.names, folder.sizes());
                l.chapters = Chapters.words(words, l.book.toc);
                l.liveFile = MapMaker.file(this, l.key);
                LiveMap live = l.live;
                l.folderCopy = new FolderCopy(l.documents, l.liveFile, getNoBackupFilesDir(),
                        () -> new LiveMap(words, l.folder, l.names, live.sizes));
                restore(l);
                leaveOtherText(l.folderCopy);
                if (l.folderCopy.takesHeard(live)) addHeard(l, words);
            }
        }
        if (folder.text() == null && added == null) leaveOtherText(l, new BookWords(List.of()));
        if (l.book == null && (l.folderText == null || l.folderText.writesDown()) && SpeechModel.supported(this)) {
            l.heard = new HeardText(l.folder, l.names, folder.sizes());
            l.liveFile = MapMaker.heardFile(this, l.key);
            HeardText heard = l.heard;
            l.folderCopy = new FolderCopy(l.documents, l.liveFile, getNoBackupFilesDir(),
                    () -> new HeardText(l.folder, l.names, heard.sizes));
            restore(l);
            put(l, assemble(l));
        }
        String bookTitle = l.book == null ? "" : l.book.title;
        l.title = bookTitle == null || bookTitle.isBlank() ? l.folder : bookTitle;
        return l;
    }

    /** After the book is shown: it does not wait for the folder to take the file. */
    private void copyText(Loaded l) {
        l.documents.copying();
        WORKER.execute(queue(l.access), () -> {
            FolderCopy.Document made = null;
            try {
                made = AddedText.share(getApplicationContext(), l.key, l.documents);
            } finally {
                FolderCopy.Document copy = made;
                main.post(() -> {
                    if (copy == null || l.outdated) {
                        l.documents.copyEnded();
                        return;
                    }
                    // Our own copy is no new text: the book is not read again, also if it was opened anew meanwhile
                    l.documents.own(copy);
                    if (loaded != null && loaded != l && loaded.key.equals(l.key) && loaded.added && !loaded.outdated) loaded.documents.own(copy);
                });
            }
        });
    }

    /** The map of the text the book had before is not kept as its map any more. words: of the text now, empty if there is none. */
    private void leaveOtherText(Loaded l, BookWords words) {
        long[] sizes = l.sizes;
        Context app = getApplicationContext();
        leaveOtherText(new FolderCopy(l.documents, MapMaker.file(app, l.key), app.getNoBackupFilesDir(),
                () -> new LiveMap(words, l.folder, l.names, sizes)));
    }

    private static void leaveOtherText(FolderCopy map) {
        try { MapMaker.leaveOtherText(map); }
        catch (IOException e) { Log.w(TAG, "map of the earlier text: " + Trace.of(e)); }
    }

    /** What was heard before the text came is found in it at once. */
    private void addHeard(Loaded l, BookWords words) {
        HeardText heard = new HeardText(l.folder, l.names, l.sizes);
        File file = MapMaker.heardFile(this, l.key);
        try {
            MapMaker.restore(new FolderCopy(l.documents, file, getNoBackupFilesDir(), () -> new HeardText(l.folder, l.names, l.sizes)), heard);
            LiveMap map = TextChange.withHeard(l.live, heard, new LiveMap(words, l.folder, l.names, l.sizes));
            if (map != l.live) {
                Log.d(TAG, "words heard before: " + map.snapshot().size() + " of " + heard.wordCount() + " found in the text");
                l.live = map;
                synchronized (FolderCopy.lock(l.liveFile)) { MapMaker.write(map, l.liveFile, getNoBackupFilesDir()); }
            }
            l.folderCopy.heardTaken();
        } catch (IOException e) { Log.w(TAG, "words heard before: " + Trace.of(e)); }
    }

    private static void restore(Loaded l) {
        try { MapMaker.restore(l.folderCopy, l.sound()); }
        catch (IOException e) { Log.w(TAG, "saved map: " + Trace.of(e)); }
    }

    /** The book goes away: the card must not bring it back with its Continue. */
    private void closeCardForGood() {
        cancelSelection();
        selectionAnchor = null;
        touching = false;
        resumeAfterCard = false;
        cardStop = null;
        card.close();
        updateBack();
    }

    private void show(Loaded l) {
        closeCardForGood();
        closeContents();
        list.smoothScrollBy(0, 0);
        markedTop = KEEP;
        restoringPosition = true;
        attach(null);
        if (l.key.equals(player.key())) dropSearch();
        if (l.aloud == null && loaded != null && loaded != l && loaded.key.equals(l.key)) {
            l.documents.text(TextChange.settled(loaded.documents.text(), l.documents.text(), loaded.textPrint == l.textPrint));
        }
        loaded = l;
        awaited = null;
        next = null;
        grown = true;
        coverMoves = -1;
        cover.setVisibility(View.GONE);
        wayBack.forget();
        title.setText(l.title);
        chapterBlock = KEEP;
        updateChapter(-1);
        showStatus(l.note);
        if (!l.syncWarning.isEmpty()) Toast.makeText(this, l.syncWarning, Toast.LENGTH_LONG).show();
        l.syncWarning = "";   // once, not after every turn of the phone
        showEmpty(false);
        Aloud.only(this, l.voice);
        if (l.aloud == null) {
            aloudPlaces.leave();
            places.open(l.key, l.names, l.documents, l.place);
            l.place = null;   // the same book is shown again after a turn of the phone
            player.load(l.key, l.title, l.audio, l.names);
            places.check();
        } else {
            places.leave();
            if (player.key() != null) player.unload();
            try { aloudPlaces.open(l.access, l.key, l.aloud, l.aloudMet); }
            catch (IOException e) { Log.w(TAG, "number of the phone: " + Trace.of(e)); }   // no room on the phone: the place is not kept
        }
        startLive();
        if (started) maker.show(liveListener);
        marked = shown = null;
        markedBlock = shownBlock = -1;
        current = -2;
        heardBlock = -1;
        underlined = null;
        autoScroll = true;
        overlay.setVisibility(View.GONE);
        tape.notifyDataSetChanged();
        list.setSelectionFromTop(0, 0);
        updateControls();
        tick();
        afterLayoutForBook(() -> {
            restoringPosition = false;
            // A list hidden while loading keeps the rows of the previous book: without a heard sentence start from the top
            if (lastSentence() < 0) list.setSelectionFromTop(0, 0);
            else if (autoScroll) follow(true);
        });
    }

    private void postForBook(Runnable scroll) {
        LoadGeneration request = generation;
        Loaded book = loaded;
        list.post(() -> {
            if (book != null && loaded == book && isCurrent(request)) scroll.run();
        });
    }

    private void afterLayoutForBook(Runnable scroll) {
        LoadGeneration request = generation;
        Loaded book = loaded;
        list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                v.removeOnLayoutChangeListener(this);
                if (loaded == book && isCurrent(request)) postForBook(scroll);
            }
        });
        list.requestLayout();
    }

    private void showEmpty(boolean on) {
        View empty = ((ViewGroup) list.getParent()).findViewWithTag("empty");
        empty.setVisibility(on && !loadingBook ? View.VISIBLE : View.GONE);   // not over the book that is being opened
        list.setVisibility(on ? View.GONE : View.VISIBLE);
        ((View) title.getParent()).setVisibility(on ? View.GONE : View.VISIBLE);
    }

    private void showStatus(String text) {
        liveStatus = 0;
        troubleUntil = 0;
        setStatus(text);
    }

    /** The progress of the recognition does not take the line before it is read. */
    private void showTrouble(String text) {
        showStatus(text);
        troubleUntil = android.os.SystemClock.elapsedRealtime() + 8000;
    }

    private void setStatus(String text) {
        status.setText(text);
        boolean link = offered() && text.equals(getString(R.string.live_offer));
        status.setClickable(link);
        status.setTextColor(getColor(link ? R.color.kit_accent : R.color.kit_muted));
        status.setPadding(dp(20), dp(link ? 14 : 4), dp(20), dp(link ? 14 : 4));
        status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------- the map made on the phone

    /** The string shown by {@link #showLiveStatus}, 0 when the line belongs to somebody else. */
    private int liveStatus;
    /** The error of the player in the status line; it goes away with the error. */
    private String shownError = "";
    /** When the voice came to a place that has not been listened to, 0 when it is not at one. */
    private long unknownSince;
    private long troubleUntil;
    /** The word looked for in the sound was asked for while the book played. */
    private final PlayWhenFound playWhenFound = new PlayWhenFound();
    /** The book played when the search began: it plays on where it was if the search comes to nothing. */
    private boolean playedBefore;
    /** {@link ReadAlongPlayer#moves} at that moment. */
    private int movesWhenAsked;

    private boolean offered() { return loaded != null && loaded.live != null && !speech.installed(); }

    /** For a new book, and when the speech model comes or goes. */
    private void startLive() {
        Loaded l = loaded;
        if (l == null || l.outdated) return;   // outdated: its words must not be written again
        if (l.heard != null) {
            maker.open(l.key, l.heard, l.audio, l.liveFile, l.folderCopy, new int[0]);
            updateCover();
            return;
        }
        if (l.live == null) {
            maker.close();
            return;
        }
        maker.open(l.key, l.live, l.audio, l.liveFile, l.folderCopy, l.chapters);
        boolean had = l.map != null;
        if (speech.installed() || l.live.snapshot().size() > 0) {
            l.map = l.live.snapshot();
            l.note = "";
        } else {
            l.map = null;
            l.note = getString(R.string.live_offer);
        }
        if (speech.downloading()) {
            setStatus(getString(R.string.live_loading, speech.percent()));
            liveStatus = R.string.live_loading;
        } else if (had != (l.map != null) || l.map == null || liveStatus == R.string.live_loading) showStatus(l.note);
        updateControls();
    }

    /** The map of the book was deleted from its folder, or its text is another one now. */
    private void readAgain() {
        dropSearch();
        loaded.outdated = true;
        open(Uri.parse(loaded.access));
    }

    private void liveChanged() {
        Loaded l = loaded;
        if (started && !loadingBook && l != null && requestedAccess.equals(l.access) && maker.retired(l.sound())) {
            dropSearch();   // before the maker forgets what it was looking for
            maker.discard(l.liveFile);
            readAgain();
            return;
        }
        grown = true;
        refreshMap();
        if (contentsDialog != null && l != null && l.live != null) contentsDialog.refresh();
    }

    private void refreshMap() {
        if (loaded != null && loaded.live != null && loaded.map != null) loaded.map = loaded.live.snapshot();
    }

    private void showLiveStatus() {
        if (loaded == null || loaded.live == null || loaded.map == null || speech.downloading()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        boolean known = loaded.live.covers(player.file(), player.ms());
        if (known) unknownSince = 0;
        else if (unknownSince == 0) unknownSince = now;
        boolean waited = unknownSince > 0 && now - unknownSince > 1500;
        int text = !speech.installed() ? (waited ? R.string.live_offer : 0) : maker.finding() ? R.string.live_finding : maker.failed() ? R.string.live_failed
                : maker.mismatch() ? R.string.live_mismatch
                : waited ? R.string.live_matching : 0;
        if (text == liveStatus || now < troubleUntil) return;
        setStatus(text == 0 ? "" : getString(text));
        liveStatus = text;
    }

    /** The text is at the place already; the voice is stopped, and goes there when the place is found in the sound. */
    private void findInSound(Position p, boolean play) {
        findInSound(p, play, false, null);
    }

    /** then: what to do after the search, found or not, with whether the voice is to play; again: right after another search. */
    private void findInSound(Position p, boolean play, boolean again, Consumer<Boolean> then) {
        Loaded l = loaded;
        if (again) playWhenFound.set(play, player.pauses());
        else if (!maker.finding()) {
            playedBefore = player.wanted();
            playWhenFound.set(play || playedBefore, player.pauses());
        } else {
            playWhenFound.set(play || playWhenFound.get(player.pauses()), player.pauses());
        }
        player.pause();
        movesWhenAsked = player.moves();
        setAutoScroll(false);
        overlay.setVisibility(View.GONE);
        boolean asked = maker.find(l.live.book().indexFrom(p.block, p.offset), at -> {
            boolean resume = playWhenFound.take(player.pauses());
            if (destroyed || loaded != l || player.moves() != movesWhenAsked) return;
            if (then != null) {   // what was found is in the map now
                liveChanged();
                if (loaded != l || l.outdated) searchLost(resume);   // the map was deleted meanwhile: the book is read again
                else then.accept(resume);
                return;
            }
            if (at == null) {
                Toast.makeText(this, R.string.live_not_found, Toast.LENGTH_LONG).show();
                setAutoScroll(false);
                searchedInVain(resume);
                return;
            }
            liveChanged();
            seekTo(new long[]{at.file(), at.ms()}, resume, p);
        });
        if (!asked) {   // the map has just been deleted
            boolean resume = playWhenFound.take(player.pauses());
            setAutoScroll(false);   // shows the way back again
            searchLost(resume);
        }
        updateControls();
    }

    /** The voice stays where it was; it plays on only if it played before the search. */
    private void searchedInVain(boolean resume) {
        if (resume && playedBefore) player.play();
        if (!playedBefore) resumeAfterCard = false;
        updateControls();
    }

    /** The search has no answer; if the voice does not play on, the reader is told. */
    private void searchLost(boolean resume) {
        searchedInVain(resume);
        if (!player.wanted()) Toast.makeText(this, R.string.live_not_found, Toast.LENGTH_LONG).show();
    }

    /** The reader has gone on in another way; resume: the voice stopped for the search plays on where it was. */
    private void stopFinding(boolean resume) {
        if (!maker.finding()) return;
        maker.cancelFind();
        if (playWhenFound.take(player.pauses()) && resume && playedBefore && player.moves() == movesWhenAsked) player.play();
    }

    /** The book is read again and the search ends without an answer: the voice plays on where it was, or the reader is told. */
    private void dropSearch() {
        if (!maker.finding()) return;
        stopFinding(true);
        if (!player.wanted()) Toast.makeText(this, R.string.live_not_found, Toast.LENGTH_LONG).show();
    }

    /** Whether Continue in the card starts the voice; a search that goes on behind the card does not start it before that. */
    private boolean wantedBeforeCard() {
        if (!maker.finding()) return soundWanted();
        return playWhenFound.take(player.pauses());
    }

    // ---------------------------------------------------------------- the text made of the sound

    /** So much text ahead of the voice fills the screen; with less, and the model at work, it is not shown yet. */
    private static final long SCREEN_MS = 45_000;
    /** The voice has come by itself to a place not heard yet: the text before it stays so long. */
    private static final long LINGER_MS = 3000;
    /** The text is made anew once a minute, sooner when the voice or the screen is near the end of it. */
    private static final long REMAKE_MS = 60_000, REMAKE_NEAR_MS = 5000, REMAKE_COVERED_MS = 1000;
    /** Remaking takes no more than one part in so many of the time. */
    private static final int REMAKE_SHARE = 10;

    private record Assembled(HeardBook text, Sentences sentences) {}
    /** Made on the worker, waits for a quiet moment. */
    private Assembled next;
    private boolean assembling, scrolling;
    /** More has been heard since the last assembly began. */
    private boolean grown;
    private long assembledAt, assemblyMs;
    /** {@link ReadAlongPlayer#moves} at the last look at the cover: after a jump the screen must be full at once. */
    private int coverMoves = -1;
    private long uncoveredSince;
    private final WayBack wayBack = new WayBack();

    private Assembled assemble(Loaded l) {
        long[] durations = new long[l.names.size()];
        for (int i = 0; i < durations.length; i++) durations[i] = l.heard.duration(i);
        HeardBook text = HeardBook.of(l.folder, l.names, durations, l.heard.snapshot(), heardLabels());
        return new Assembled(text, Sentences.of(text.book));
    }

    private HeardBook.Labels heardLabels() {
        return new HeardBook.Labels() {
            @Override public String file(int number) { return getString(R.string.heard_file, number); }
            @Override public String gap(long ms) {
                return ms < 0 ? getString(R.string.heard_gap) : ms < 60_000 ? getString(R.string.heard_gap_short)
                        : getString(R.string.heard_gap_minutes, Math.round(ms / 60_000.0));
            }
        };
    }

    private static void put(Loaded l, Assembled made) {
        l.heardBook = made.text;
        l.book = made.text.book;
        l.map = made.text.map;
        l.sentences = made.sentences;
    }

    /** Called every tick. */
    private void growText() {
        Loaded l = loaded;
        if (l == null || l.heard == null || !bookReady()) return;
        if (next != null && calm()) {
            Assembled made = next;
            next = null;
            replaceText(l, made);
        }
        if (!grown || assembling || next != null) return;
        long wait = cover.getVisibility() == View.VISIBLE ? REMAKE_COVERED_MS
                : l.heardBook.ahead(player.file(), player.ms()) < REMAKE_MS || gapOnScreen(l)
                || contentsDialog != null ? REMAKE_NEAR_MS : REMAKE_MS;
        if (android.os.SystemClock.elapsedRealtime() - assembledAt < Math.max(wait, assemblyMs * REMAKE_SHARE)) return;
        assembling = true;
        grown = false;
        ASSEMBLER.execute(() -> {
            long t = android.os.SystemClock.elapsedRealtime();
            Assembled made = null;
            try {
                made = assemble(l);
            } catch (RuntimeException e) {
                Log.e(TAG, "assembly: " + Trace.of(e));
            }
            Assembled result = made;
            main.post(() -> {
                assembling = false;
                assembledAt = android.os.SystemClock.elapsedRealtime();
                assemblyMs = assembledAt - t;
                if (loaded == l) next = result;
            });
        });
    }

    /** Nobody touches the text, reads a card over it or chooses a place in it. */
    private boolean calm() {
        return !touching && !scrolling && !card.isOpen() && selectionAnchor == null && (contentsDialog == null || contentsDialog.calm())
                && !restoringPosition && headingAsked < 0 && !list.isLayoutRequested();
    }

    private boolean gapOnScreen(Loaded l) {
        for (int i = list.getFirstVisiblePosition(); i <= list.getLastVisiblePosition() + 1; i++) {
            if (l.heardBook.gapOf(i) != null) return true;
        }
        return false;
    }

    /** The numbers of the blocks change, what is on the screen stays where it is: all places go over by their time. */
    private void replaceText(Loaded l, Assembled made) {
        HeardBook old = l.heardBook, text = made.text;
        int first = list.getFirstVisiblePosition(), anchor = -1;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (old.gapOf(first + i) != null) continue;
            if (anchor < 0 || first + i == heardBlock) anchor = first + i;
        }
        if (anchor < 0) anchor = first;
        View row = list.getChildAt(anchor - first);
        int top = row == null ? 0 : row.getTop() - list.getListPaddingTop();
        Position moved = text.move(old, new Position(anchor, 0));
        int block = moved.block;
        if (awaited != null) awaited = text.move(old, awaited);
        if (current >= 0) current = made.sentences.indexOf(text.move(old, l.sentences.start(current)));
        if (place >= 0) place = made.sentences.indexOf(text.move(old, l.sentences.start(place)));
        if (heardBlock >= 0) {
            Position heard = text.move(old, new Position(heardBlock, heardStart));
            heardBlock = heard.block;
            heardEnd += heard.offset - heardStart;
            heardStart = heard.offset;
        }
        attach(null);
        put(l, made);
        chapterBlock = KEEP;
        if (row != null) top -= above(moved);
        tape.notifyDataSetChanged();
        list.setSelectionFromTop(block, top);
        if (contentsDialog != null) {
            int audio = audioBlock();
            contentsDialog.update(l.book.toc, audio >= 0 ? audio : block, entry -> text.entryAt(old.timeOf(entry)));
        }
    }

    /** The height of the lines before this place in its block: what was a block of its own may go on from the one before it now. */
    private int above(Position p) {
        if (p.offset == 0) return 0;
        TextView view = (TextView) tape.getView(p.block, null, list);
        attach(null);   // this view is never shown
        view.measure(View.MeasureSpec.makeMeasureSpec(list.getWidth() - list.getPaddingLeft() - list.getPaddingRight(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        Layout lines = view.getLayout();
        return lines == null ? 0 : lines.getLineTop(lines.getLineForOffset(Math.min(p.offset, view.length())));
    }

    private HeardBook.Gap gapAt(MotionEvent e) {
        int row = list.pointToPosition((int) e.getX(), (int) e.getY());
        return row < 0 || !bookReady() || loaded.heardBook == null ? null : loaded.heardBook.gapOf(row);
    }

    /** While the text at the voice is not there, a word about it stands in its place, unless the reader is elsewhere in the text. */
    private void updateCover() {
        Loaded l = loaded;
        boolean shown = cover.getVisibility() == View.VISIBLE, on = false;
        if (l != null && l.heard != null && bookReady() && autoScroll && !card.isOpen()) {
            long now = android.os.SystemClock.elapsedRealtime(), ahead = l.heardBook.ahead(player.file(), player.ms());
            boolean moved = coverMoves != player.moves();
            boolean works = speech.installed() && !maker.failed() && !maker.unreadable(player.file());
            if (ahead > 0) uncoveredSince = 0;
            else if (uncoveredSince == 0) uncoveredSince = now;
            on = speech.installed() && maker.mismatch() || (shown || moved ? ahead < (works ? SCREEN_MS : 1)
                    : ahead <= 0 && now - uncoveredSince > LINGER_MS);
            coverMoves = player.moves();
        }
        if (on) {
            String text = speech.downloading() ? getString(R.string.live_loading, speech.percent())
                    : getString(!speech.installed() ? R.string.heard_offer : maker.failed() ? R.string.live_failed
                    : maker.mismatch() ? R.string.heard_mismatch
                    : maker.unreadable(player.file()) ? R.string.heard_unreadable : R.string.heard_preparing);
            if (!text.contentEquals(cover.getText())) cover.setText(text);
        }
        if (on == shown) return;
        cover.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on || l == null) return;
        Position goal = awaited();
        if (goal != null) showHeading(goal.block);
        else if (autoScroll && current >= 0) follow(true);
        else if (autoScroll) follow(l.heardBook.place(player.file(), player.ms()), true);   // between two words
    }

    /** To {file, ms} in the text made of the sound, whether it is there yet or not. */
    private void jump(long[] at, boolean play) {
        if (at == null || !bookReady() || loaded.heardBook == null) return;
        long[] from = {player.file(), player.ms()};
        list.smoothScrollBy(0, 0);
        Position goal = loaded.heardBook.place((int) at[0], at[1]);
        seekTo(at, play, goal);
        showHeading(goal.block);
        wayBack.jumped(from, at, android.os.SystemClock.elapsedRealtime());
        updateWasHere();
    }

    private void goBack() {
        long[] at = wayBack.take();
        updateWasHere();
        if (at == null || !bookReady() || loaded.heardBook == null) return;
        list.smoothScrollBy(0, 0);
        seekTo(at, false, null);
        if (current >= 0) follow(true);
        else follow(loaded.heardBook.place((int) at[0], at[1]), true);
    }

    private void updateWasHere() {
        int v = wayBack.offered(android.os.SystemClock.elapsedRealtime()) && autoScroll && !card.isOpen() ? View.VISIBLE : View.GONE;
        if (v != wasHere.getVisibility()) wasHere.setVisibility(v);
    }

    // ---------------------------------------------------------------- menu

    private Dialog menuDialog;

    private void showMenu() {
        if (menuDialog != null || speedDialog != null) return;
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(getColor(R.color.kit_surface));
        String value = PlaybackSpeed.text(soundSpeed());
        Button speed = addMenuRow(panel, getString(R.string.speed_menu, value), () -> {
            menuDialog = null;   // the dismiss listener comes later, and the speed dialog must not wait for it
            dialog.dismiss();
            chooseSpeed();
        });
        speed.setContentDescription(getString(R.string.speed_value, value));
        speed.setEnabled(bookReady());
        speed.setAlpha(bookReady() ? 1f : 0.4f);
        addMenuRow(panel, getString(R.string.kit_settings), () -> {
            dialog.dismiss();
            startActivity(new Intent(this, SettingsActivity.class));
        });
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> { if (menuDialog == d) menuDialog = null; });
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(getColor(R.color.kit_surface)));
        window.setGravity(Gravity.BOTTOM);
        menuDialog = dialog;
        dialog.show();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private Button addMenuRow(LinearLayout panel, String label, Runnable action) {
        Button row = Ui.button(this, false);
        row.setText(label);
        row.setTextSize(18);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setOnClickListener(v -> action.run());
        panel.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        return row;
    }

    private void updateChapter(int block) {
        if (block == chapterBlock) return;
        chapterBlock = block;
        TocEntry chapter = loaded == null || loaded.book == null ? null : Chapters.current(loaded.book.toc, block);
        if (chapter == displayedChapter) return;
        displayedChapter = chapter;
        chapterTitle.setText(chapter == null ? "" : chapter.title);
        chapterTitle.setVisibility(chapter == null ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------- contents

    private TocDialog contentsDialog;

    private void showContents() {
        Loaded l = loaded;
        if (!bookReady() || l.book == null || l.book.toc.isEmpty() && !l.added) return;
        closeContents();
        int audio = audioBlock();
        int block = Chapters.named(audio, autoScroll, player.file(), player.ms(), list.getFirstVisiblePosition());
        contentsDialog = TocDialog.show(this, l.book.toc, block,
                chapter -> l.heardBook != null ? Chapters.clock(l.map, l.heardBook.timeOf(chapter))
                        : Chapters.startClock(l.map, l.live, l.book.toc, chapter),
                chapter -> l.heardBook == null && Chapters.textOnly(l.map, l.live, l.book.toc, chapter),
                chapter -> {
                    if (loaded != l) return;
                    // The text may be made anew before the jump: the time stays the same, the block does not
                    long[] at = l.heardBook == null ? null : l.heardBook.timeOf(chapter);
                    Runnable jump = at == null ? () -> goToChapter(chapter) : () -> jump(at, false);
                    if (!card.isOpen()) {
                        jump.run();
                        return;
                    }
                    // The card paused the voice: it plays on only after the jump, not for a moment at the old place
                    boolean resume = resumeAfterCard;
                    resumeAfterCard = false;
                    cardStop = null;   // the jump decides where the voice is
                    autoScroll = false;   // or the new size would scroll after the voice over the place of the jump
                    card.close();
                    afterLayoutForBook(() -> {   // after the text has got its full height back
                        jump.run();
                        if (resume) {
                            if (maker.finding()) {
                                playedBefore = true;
                                playWhenFound.set(true, player.pauses());
                            } else playSound();
                            updateControls();
                        }
                    });
                }, l.heard != null && l.folderText == null ? getString(R.string.add_text) : l.added ? getString(R.string.remove_text) : null,
                () -> { if (loaded == l) changeText(l); });
        contentsDialog.dialog.setOnDismissListener(d -> { if (contentsDialog != null && contentsDialog.dialog == d) contentsDialog = null; });
    }

    /** Adds the text to a book that has none, or takes the added one away. */
    private void changeText(Loaded l) {
        if (l.heard != null) {
            textFor = l.key;
            chosenText = null;
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_TEXT);
            return;
        }
        new AlertDialog.Builder(this).setMessage(R.string.remove_text_question)
                .setPositiveButton(R.string.yes, (d, w) -> {
                    if (loaded == l) removeText(l);
                })
                .setNegativeButton(R.string.no, null).show();
    }

    /** See {@link TextRemoval}; the screen may be another one, or none, by the time the folder has answered. */
    private void removeText(Loaded l) {
        Context app = getApplicationContext();
        TextRemoval.start(new TextRemoval.Book() {
            @Override public boolean begin() { return l.documents.removing(); }
            @Override public void end() { l.documents.removed(); }
            @Override public boolean remove() { return AddedText.textCopy(app, l.key, l.documents).remove(); }

            @Override public void forget() {
                l.documents.own(null);   // the folder has not the text the book was read with any more
                BookPlaces.textChosen(prefs, l.key);
                leaveOtherText(l, new BookWords(List.of()));
                AddedText.removeMap(app, l.key);
            }

            @Override public void outdate() {
                l.outdated = true;
                if (kept != null && kept.key.equals(l.key)) kept.outdated = true;
                if (open()) screen.loaded.outdated = true;
            }

            @Override public boolean open() { return screen != null && screen.loaded != null && screen.loaded.key.equals(l.key); }

            @Override public void stop() {
                screen.stopFinding(true);
                screen.maker.close();   // what is heard but not written yet is written by leaveOtherText, and nothing after that
            }

            @Override public boolean shown() { return open() && screen.requestedAccess.equals(screen.loaded.access); }

            @Override public void reopen() { screen.open(Uri.parse(screen.loaded.access)); }

            @Override public void failed() { Toast.makeText(app, R.string.remove_text_failed, Toast.LENGTH_LONG).show(); }
        }, task -> WORKER.execute(queue(l.access), task), main::post);
    }

    /** Called again whenever a book has opened or failed to: the text may have been chosen before its book was there. */
    private void addChosenText() {
        if (chosenText == null) return;
        Loaded l = loaded;
        if (ADDING.contains(textFor)) {   // its end calls this again
            if (l != null && l.key.equals(textFor) && !loadingBook) showStatus(getString(R.string.add_checking));
            return;
        }
        PendingText.Step step = PendingText.step(textFor, l == null ? null : l.key, loadingBook,
                l != null && l.outdated, l != null && l.heard != null && l.folderText == null, l != null && l.added);
        if (step == PendingText.Step.WAIT) return;
        if (step == PendingText.Step.ADD) {
            addText(l, chosenText);
            return;
        }
        forgetText();
        if (step == PendingText.Step.LOST) {
            new AlertDialog.Builder(this).setMessage(R.string.add_lost).setPositiveButton(android.R.string.ok, null).show();
        }
    }

    private void forgetText() {
        textFor = null;
        chosenText = null;
    }

    private void addText(Loaded l, Uri text) {
        ADDING.add(l.key);
        AddedText.begin(this, l.key);
        showStatus(getString(R.string.add_checking));
        WORKER.execute(queue(l.access), () -> {
            String error = null;
            try {
                AddedText.add(getApplicationContext(), l.key, l.heard, text, () -> BookPlaces.textChosen(prefs, l.key));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "add text: " + Trace.of(e));
                error = e instanceof AddedText.Refused ? e.getMessage() : getString(R.string.add_failed);
            }
            String failed = error;
            main.post(() -> {
                ADDING.remove(l.key);
                if (failed == null && kept != null && kept.key.equals(l.key)) kept.outdated = true;   // the next screen reads the book again
                if (screen != null) screen.textAdded(l, text, failed);
            });
        });
    }

    /** @param failed what to tell the reader; null if the book has the text now */
    private void textAdded(Loaded l, Uri text, String failed) {
        if (text.equals(chosenText) && l.key.equals(textFor)) forgetText();
        boolean same = loaded != null && loaded.key.equals(l.key), shown = same && requestedAccess.equals(l.access);
        if (same && failed == null) loaded.outdated = true;   // it may have been read again meanwhile, still without the text
        if (shown) showStatus("");
        if (shown && failed == null) open(Uri.parse(l.access));
        if (failed != null) {
            new AlertDialog.Builder(this).setTitle(shown ? null : l.title).setMessage(failed)
                    .setPositiveButton(android.R.string.ok, null).show();
        }
        addChosenText();   // another text may have been chosen for this book meanwhile
    }

    private void closeContents() {
        if (contentsDialog != null) contentsDialog.dialog.dismiss();
        contentsDialog = null;
    }

    /** The heading goes to the top; the player, playing or paused, to the start of the chapter or of the nearest one that is heard. */
    private void goToChapter(TocEntry chapter) {
        list.smoothScrollBy(0, 0);   // a scroll still going on would carry the text past the heading
        voiceTo(chapter, new ArrayList<>(), maker.finding() && playWhenFound.get(player.pauses()) && player.moves() == movesWhenAsked);   // paused only for the search
        showHeading(chapter.block);
    }

    /** searched: the chapters looked for in the sound since this one was chosen. */
    private void voiceTo(TocEntry chosen, List<TocEntry> searched, boolean play) {
        Loaded l = loaded;
        if (l.aloud != null) {
            moveAloud(new Position(chosen.block, 0));
            return;
        }
        ChapterVoice.Goal goal = ChapterVoice.of(l.map, l.live, l.book.toc, chosen, l.live != null && speech.installed(), searched);
        if (goal != null && goal.at() == null) {
            findInSound(new Position(goal.chapter().block, 0), play, !searched.isEmpty(), resume -> {
                searched.add(goal.chapter());
                voiceTo(chosen, searched, resume);
            });
            return;
        }
        if (goal == null) {
            if (searched.isEmpty()) stopFinding(true);
            else searchedInVain(play);
            setAutoScroll(false);   // not read aloud: the voice must not pull the text back
            Toast.makeText(this, ChapterVoice.silent(l.map, l.live, l.book.toc, chosen, searched)
                    ? R.string.no_sound : R.string.sound_unknown, Toast.LENGTH_LONG).show();
            return;
        }
        stopFinding(false);
        seekTo(goal.at(), play, new Position(goal.chapter().block, 0));
        if (goal.chapter() != chosen) {
            setAutoScroll(false);
            Toast.makeText(this, getString(R.string.no_sound_from, goal.chapter().title), Toast.LENGTH_LONG).show();
            return;
        }
        if (!card.isOpen() && awaited() != null) showHeading(chosen.block);
        postForBook(() -> follow(false));   // moves the text only if the voice starts far below the heading
    }

    private void showHeading(int block) {
        headingAsked = block;
        list.setSelectionFromTop(block, 0);
    }

    private AlertDialog speedDialog;
    private Float speedBeforePreview;

    /**
     * A slider with the speed in its label; the speed changes while the thumb moves, so it is heard at once. Cancel (and Back,
     * and a tap outside) puts the old one back, OK keeps the new one. A paused book stays paused: the player applies the speed
     * only to a playing one and starts with it later.
     */
    private void chooseSpeed() {
        if (!bookReady() || speedDialog != null || menuDialog != null) return;
        AloudVoice voice = loaded.voice;
        float old = soundSpeed();
        speedBeforePreview = old;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));
        TextView label = new TextView(this);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        SeekBar bar = new SeekBar(this);
        bar.setMax(voice == null ? PlaybackSpeed.STEPS : AloudVoice.SPEED_STEPS);
        bar.setProgress(PlaybackSpeed.stepOf(old));
        bar.setContentDescription(getString(R.string.speed));
        label.setText(getString(R.string.speed_value, PlaybackSpeed.text(PlaybackSpeed.speedOf(bar.getProgress()))));
        box.addView(label);
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));   // the whole row takes the touch
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int step, boolean fromUser) {
                float s = PlaybackSpeed.speedOf(step);
                label.setText(getString(R.string.speed_value, PlaybackSpeed.text(s)));
                previewSpeed(voice, s);
            }

            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        Button minus = Ui.bigButton(this, false);
        minus.setText("−");
        minus.setContentDescription(getString(R.string.speed_slower));
        minus.setOnClickListener(v -> bar.setProgress(bar.getProgress() - 1));
        Button reset = Ui.bigButton(this, false);
        reset.setText(getString(R.string.speed_multiplier, PlaybackSpeed.text(1f)));
        reset.setContentDescription(getString(R.string.speed_reset));
        reset.setOnClickListener(v -> {
            int normal = PlaybackSpeed.stepOf(1f);
            if (bar.getProgress() == normal) previewSpeed(voice, 1f);
            else bar.setProgress(normal);
        });
        Button plus = Ui.bigButton(this, false);
        plus.setText("+");
        plus.setContentDescription(getString(R.string.speed_faster));
        plus.setOnClickListener(v -> bar.setProgress(bar.getProgress() + 1));
        buttons.addView(minus, new LinearLayout.LayoutParams(0, dp(56), 1));
        LinearLayout.LayoutParams resetWidth = new LinearLayout.LayoutParams(0, dp(56), 1);
        resetWidth.setMargins(dp(8), 0, dp(8), 0);
        buttons.addView(reset, resetWidth);
        buttons.addView(plus, new LinearLayout.LayoutParams(0, dp(56), 1));
        box.addView(buttons);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.speed).setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    float chosen = PlaybackSpeed.speedOf(bar.getProgress());   // also snaps an old value that is not on the grid
                    if (voice == null) player.setSpeed(chosen);
                    else voice.setSpeed(chosen);
                    speedBeforePreview = null;
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(d -> {
                    speedDialog = null;
                    restoreSpeed(voice);
                })
                .create();
        dialog.setOnShowListener(d -> {
            for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE}) {
                Button b = dialog.getButton(which);
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                b.setMinHeight(dp(56));
                b.setMinWidth(dp(110));
            }
        });
        speedDialog = dialog;
        dialog.show();
    }

    private void previewSpeed(AloudVoice voice, float speed) {
        if (voice == null) player.previewSpeed(speed);
        else voice.previewSpeed(speed);
    }

    private void restoreSpeed(AloudVoice voice) {
        if (speedBeforePreview == null) return;
        previewSpeed(voice, speedBeforePreview);
        speedBeforePreview = null;
    }

    // ---------------------------------------------------------------- playing

    private boolean bookReady() {
        if (loaded != null && loaded.aloud != null) return aloudPlaces.place() != null;
        return loaded != null && player.loaded() && loaded.key.equals(player.key());
    }

    /** Whether the text can be sent to a sentence. */
    private boolean canSeek() {
        return loaded != null && (loaded.aloud != null ? aloudPlaces.place() != null : Sentences.canSeek(loaded.map, loaded.sentences));
    }

    /** A book without audio goes there, and the text follows it; where to scroll it now is the caller's business. */
    private void moveAloud(Position to) {
        aloudPlaces.move(to);
        if (loaded.voice != null) loaded.voice.move(to);
        autoScroll = false;   // the tick finds the new sentence without scrolling to it
        tick();
        setAutoScroll(true);
    }

    private boolean soundWanted() { return loaded != null && loaded.voice != null ? loaded.voice.wanted() : player.wanted(); }

    private float soundSpeed() { return loaded != null && loaded.voice != null ? loaded.voice.speed() : player.speed(); }

    private void pauseSound() {
        if (loaded != null && loaded.voice != null) loaded.voice.pause();
        else player.pause();
    }

    private void playSound() {
        if (loaded == null || loaded.voice == null) player.play();
        else if (loaded.voice.download().ready()) loaded.voice.play(aloudPlaces.place());
        else askForVoice();
    }

    private AlertDialog voiceDialog;

    /** The first Play of a book without audio. */
    private void askForVoice() {
        if (voiceDialog != null && voiceDialog.isShowing()) return;
        Loaded l = loaded;
        voiceDialog = AloudVoiceDialog.show(this, l.voice.download(), R.string.aloud_voice_about, () -> { if (started && loaded == l) playSound(); });
    }

    private void toggle() {
        if (!bookReady()) return;
        if (maker.finding()) {   // Play or Pause while the place is looked for: only whether it plays then
            playWhenFound.set(!playWhenFound.get(player.pauses()), player.pauses());
            updateControls();
            return;
        }
        if (!soundWanted() && (loaded.voice == null || loaded.voice.download().ready()) && Compat.notificationsMissing(this)
                && !prefs.getBoolean(PREF_NOTIFICATIONS_ASKED, false)) {
            // Without it the book plays all the same, only the notification with the pause button is hidden
            prefs.edit().putBoolean(PREF_NOTIFICATIONS_ASKED, true).apply();
            Compat.requestNotifications(this, REQ_NOTIFICATIONS);
        }
        if (loaded.voice == null) player.toggle();
        else if (soundWanted()) pauseSound();
        else playSound();
        updateControls();
    }

    private void updateControls() {
        if (maker.finding() && player.moves() != movesWhenAsked) stopFinding(false);   // moved by a headset or the notification
        boolean playing = maker.finding() ? playWhenFound.get(player.pauses()) : soundWanted();
        boolean ready = bookReady();
        // Called every tick: touch the buttons only when something about them changed
        boolean sync = canSeek();
        boolean hasContents = loaded != null && loaded.book != null && (loaded.added || !loaded.book.toc.isEmpty());
        int state = (playing ? 1 : 0) | (ready ? 2 : 0) | (sync ? 4 : 0) | (hasContents ? 8 : 0);
        if (state != controlsState) {
            controlsState = state;
            contents.setEnabled(ready && hasContents);
            // The same buttons jump a sentence with a map and 15 seconds without one
            back.setContentDescription(getString(sync ? R.string.sentence_back : R.string.skip_back_15));
            forward.setContentDescription(getString(sync ? R.string.sentence_forward : R.string.skip_forward_15));
            play.setText(Ui.withIcon(this, playing ? R.drawable.pause : R.drawable.play,
                    getString(playing ? R.string.pause : R.string.play)));
            play.setEnabled(ready);
        // Without a map the buttons jump by 15 seconds instead of a sentence, so they are live whenever a book is
            back.setEnabled(ready);
            forward.setEnabled(ready);
            back.setAlpha(ready ? 1f : 0.4f);
            forward.setAlpha(ready ? 1f : 0.4f);
        }
        String error = loaded != null && loaded.voice != null ? loaded.voice.error() : player.error();
        if (!error.isEmpty()) showStatus(shownError = error);
        else {
            if (!shownError.isEmpty() && shownError.contentEquals(status.getText())) showStatus(loaded == null ? "" : loaded.note);
            shownError = "";
            if (ready) showLiveStatus();
        }
    }

    private void tick() {
        updateControls();
        growText();
        updateCover();
        updateWasHere();
        if (!bookReady() || loaded.map == null && loaded.aloud == null || loaded.sentences == null) return;
        Position p = loaded.voice != null ? loaded.voice.word() : loaded.aloud != null ? null : loaded.map.heardAt(player.file(), player.ms());
        int s = p != null ? loaded.sentences.indexOf(p) : loaded.aloud != null ? lastSentence() : -1;
        hear(p);
        int audio = audioBlock();
        updateChapter(Chapters.named(audio, autoScroll, player.file(), player.ms(), list.getFirstVisiblePosition()));
        // A jump from one gap of the map into another changes only the place
        int now = s >= 0 ? s : lastSentence();
        boolean check = arrived;
        arrived = false;
        if (s == current && now == place) {
            if (check && autoScroll && !card.isOpen()) follow(false);
            return;
        }
        boolean first = current == -2;
        current = s;
        place = now;
        Log.d(TAG, "file=" + player.file() + " ms=" + player.ms() + " word=" + p + " sentence=" + s);
        tape.notifyDataSetChanged();
        if (autoScroll && !card.isOpen()) follow(first);
    }

    /**
     * The word heard now gets the underline. A word the map does not have is never "heard": the last one stays underlined
     * until the next one with a time, so nothing blinks. Only a long gap of the map (null) takes the underline away.
     */
    private void hear(Position p) {
        if (p == null) {
            if (heardBlock >= 0) {
                heardBlock = -1;
                attach(null);
            }
            return;
        }
        if (p.block < 0 || p.block >= loaded.book.blocks.size()) return;
        Words w = Words.heard(loaded.book.blocks.get(p.block).text, p.offset);
        if (w == null || p.block == heardBlock && w.start == heardStart) return;
        heardBlock = p.block;
        heardStart = w.start;
        heardEnd = w.end;
        int i = heardBlock - list.getFirstVisiblePosition();
        attach(i >= 0 && i < list.getChildCount() && list.getChildAt(i) instanceof TextView t ? t : null);
    }

    /** Moves the underline onto the row (null: nowhere on the screen, it is put on when the row appears). */
    private void attach(TextView row) {
        if (underlined != null && underlined.getText() instanceof Spannable old) old.removeSpan(underline);
        underlined = null;
        if (row != null && heardBlock >= 0 && row.getText() instanceof Spannable now && heardEnd <= now.length()) {
            now.setSpan(underline, heardStart, heardEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            underlined = row;
        }
    }

    /** The headset's and the buttons' skip over sentences. */
    private void skip(int direction) {
        if (loaded != null && loaded.voice != null && loaded.voice.skip(direction)) {
            setAutoScroll(true);
            return;
        }
        if (loaded != null && loaded.aloud != null) {
            int to = loaded.sentences.step(lastSentence(), direction);
            if (to < 0) return;
            moveAloud(loaded.sentences.start(to));
            if (!card.isOpen()) follow(false);
            return;
        }
        refreshMap();   // the headset works behind a dark screen too, and nobody tells the screen of the changes then
        if (!bookReady() || !Sentences.canSeek(loaded.map, loaded.sentences) || player.unreached()) {
            player.seekBy(direction * ReadAlongPlayer.JUMP_MS);
            return;
        }
        stopFinding(true);
        // Behind a dark screen the text of the sound is not made anew: it ends before the voice
        boolean unmade = loaded.heardBook != null && loaded.heardBook.unmade(player.file(), player.ms());
        long[] t = unmade ? null
                : loaded.sentences.skip(loaded.map, loaded::timeOf, loaded.sound(), player.file(), player.ms(), direction);
        if (t == null) {
            // Not listened to yet, or after the last sentence that is read aloud
            if (unmade || direction > 0 || !loaded.map.complete()) player.seekBy(direction * ReadAlongPlayer.JUMP_MS);
            return;
        }
        player.seek((int) t[0], t[1]);
        setAutoScroll(true);
        tick();
    }

    /** From the first sentence that begins on the screen. */
    private void playFromHere() {
        if (!canSeek()) return;
        int block = list.getFirstVisiblePosition();
        View row = list.getChildAt(0);
        int offset = 0;
        boolean cut = false;
        if (row instanceof TextView text && text.getLayout() != null) {
            int y = list.getListPaddingTop() - row.getTop() - text.getTotalPaddingTop();
            if (y > 0) {
                cut = true;
                offset = text.getLayout().getLineStart(text.getLayout().getLineForVertical(y));
            }
        }
        Sentences sentences = loaded.sentences;
        Position at = new Position(block, offset);
        int s = Math.max(0, sentences.indexOf(at));
        if (cut && sentences.start(s).compareTo(at) < 0 && s + 1 < sentences.size()) s++;
        // Nothing begins in this block (an empty one): the sentence found is above the screen, the next one is the first on it
        if (!cut && sentences.start(s).block < block && s + 1 < sentences.size()) s++;
        if (loaded.aloud != null) {
            moveAloud(sentences.start(s));
            follow(true);
            if (!soundWanted()) playSound();
            return;
        }
        if (loaded.heardBook != null) {
            jump(loaded.heardBook.timeOf(sentences.start(s)), true);
            return;
        }
        long[] t = loaded.map.timeOf(sentences.start(s));
        if (t == null && loaded.live != null && speech.installed() && !loaded.map.knows(sentences.start(s))) {
            findInSound(sentences.start(s), true);
            return;
        }
        if (t == null && offered() && !loaded.map.knows(sentences.start(s))) SpeechModelDialog.show(this);   // the model was deleted
        if (t == null) return;
        stopFinding(false);
        seekTo(t, true, sentences.start(s));
        follow(true);
    }

    /** The player goes to {file, ms}, where the goal in the text is heard, and the text follows the voice again; where to scroll it now is the caller's business. */
    private void seekTo(long[] at, boolean play, Position goal) {
        player.seek((int) at[0], at[1]);
        awaited = goal;
        awaitedJumps = player.jumps();
        if (play && !player.wanted()) player.play();
        autoScroll = false;   // the tick finds the new sentence without scrolling to it
        tick();
        setAutoScroll(true);
        updateControls();
    }

    private void setAutoScroll(boolean on) {
        autoScroll = on;
        boolean sync = canSeek();
        overlay.setVisibility(!on && sync && !card.isOpen() ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------- the text

    /** The sentence of the last word before now, also in a gap of the map: the place of the text while nothing is highlighted. */
    private int lastSentence() {
        if (!bookReady() || loaded.map == null && loaded.aloud == null || loaded.sentences == null) return -1;
        Position p = loaded.aloud != null ? aloudPlaces.place() : loaded.map.at(player.file(), player.ms());
        return p == null ? -1 : loaded.sentences.indexOf(p);
    }

    /** The place the voice was sent to, until its first word is heard or the place is changed again; else null. */
    private Position awaited() {
        if (awaited == null) return null;
        Position heard = bookReady() && loaded.map != null ? loaded.map.at(player.file(), player.ms()) : null;
        // On the way there the player already tells the time asked for, but it may land a little before it
        if (player.jumps() != awaitedJumps || (player.settled() || player.ended()) && heard != null && heard.compareTo(awaited) >= 0) {
            awaited = null;
            arrived = true;
        }
        return awaited;
    }

    /** The paragraph the voice is in, in a gap of the map the one of the last word before; -1 when there is none yet. */
    private int audioBlock() {
        Position goal = awaited();
        if (goal != null) return goal.block;
        if (loaded != null && loaded.heardBook != null && bookReady()) {
            HeardBook.Gap gap = loaded.heardBook.gapAt(player.file(), player.ms());
            if (gap != null) return gap.block();
        }
        if (heardBlock >= 0) return heardBlock;
        int s = lastSentence();
        return s < 0 ? -1 : loaded.sentences.start(s).block;
    }

    /** Keeps the current sentence in the upper part of the text; moves it only when it has left that part (or {@code force}). */
    private void follow(boolean force) {
        if (restoringPosition || touching || card.isOpen() || !bookReady() || loaded.sentences == null
                || list.getHeight() == 0) return;
        Position start = awaited();
        if (start == null) {
            int s = current >= 0 ? current : lastSentence();
            if (s < 0) return;
            start = loaded.sentences.start(s);
        }
        follow(start, force);
    }

    private void follow(Position start, boolean force) {
        int first = list.getFirstVisiblePosition(), last = list.getLastVisiblePosition();
        View row = start.block >= first && start.block <= last ? list.getChildAt(start.block - first) : null;
        if (row instanceof TextView text && text.getLayout() != null) {
            place(text, start.offset, force);
        } else {
            list.setSelectionFromTop(start.block, list.getHeight() / 5);
            afterLayoutForBook(() -> {
                int f = list.getFirstVisiblePosition();
                View r = list.getChildAt(start.block - f);
                if (r instanceof TextView t && t.getLayout() != null) place(t, start.offset, true);
            });
        }
    }

    private void place(TextView text, int offset, boolean force) {
        if (touching || card.isOpen()) return;
        Layout l = text.getLayout();
        int line = l.getLineForOffset(Math.min(offset, text.length()));
        int inRow = text.getTotalPaddingTop() + l.getLineTop(line);
        int top = text.getTop() + inRow;
        int h = list.getHeight();
        boolean inZone = top >= 0 && top <= h * 0.4;
        int goal = h / 5;
        if (force ? Math.abs(top - goal) < dp(4) : inZone) return;
        // A smooth scroll moves less than a screen per frame and drops the rest: with a slow frame a longer one ends short
        if (Math.abs(top - goal) < h - list.getPaddingTop() - list.getPaddingBottom()) {
            list.smoothScrollBy(top - goal, 300);
        } else {
            list.smoothScrollBy(0, 0);   // a scroll still going on would carry the text past the place
            list.setSelectionFromTop(list.getPositionForView(text), goal - inRow - list.getPaddingTop());
        }
    }

    private final class Hit {
        final Words words;
        final int block;
        Hit(Words words, int block) {
            this.words = words;
            this.block = block;
        }
    }

    /** The word nearest to this place of the list, null if none is in reach. */
    private Hit find(float x, float y) {
        return find(x, y, false);
    }

    private Hit find(float x, float y, boolean dragging) {
        if (!bookReady() || restoringPosition) return null;
        Hit best = null;
        double nearest = dragging ? Double.POSITIVE_INFINITY : 1;   // a drag can go past the text
        double nearestY = Double.POSITIVE_INFINITY;
        int first = list.getFirstVisiblePosition();
        for (int i = 0; i < list.getChildCount(); i++) {
            if (!(list.getChildAt(i) instanceof TextView text)) continue;
            Layout l = text.getLayout();
            if (l == null) continue;
            String s = text.getText().toString();
            float left = x - text.getTotalPaddingLeft();
            float top = y - text.getTop() - text.getTotalPaddingTop();
            for (int line = 0; line < l.getLineCount(); line++) {
                // A drag first chooses the line. Its bottom belongs to the next line, just as in Layout.
                double dy = outside(dragging ? (float) Math.floor(top) : top, l.getLineTop(line),
                        l.getLineBottom(line) - (dragging ? 1 : 0)) / dp(REACH_Y);
                if (dy > (dragging ? nearestY : nearest)) continue;
                int from = l.getLineStart(line), to = l.getLineEnd(line);
                for (Words w = Words.next(s, from); w != null && w.start < to; w = Words.next(s, w.end)) {
                    float a = w.start <= from ? 0 : l.getPrimaryHorizontal(w.start);
                    float b = w.end >= to ? l.getLineRight(line) : l.getPrimaryHorizontal(w.end);
                    double dx = outside(left, a, b) / dp(REACH_X);
                    double d = dragging ? dx : Math.hypot(dx, dy);
                    if ((!dragging || dy == nearestY) && (d > nearest || best != null && d == nearest)) continue;
                    nearestY = dy;
                    nearest = d;
                    best = new Hit(w, first + i);
                }
            }
        }
        return best;
    }

    private static double outside(float v, float from, float to) { return Math.max(0, Math.max(from - v, v - to)); }

    private void extendSelection(MotionEvent e) {
        if (selection == null) return;   // cancelled by Back
        Hit hit = find(e.getX(), e.getY(), true);
        if (hit == null) return;
        Hit anchor = selectionAnchor;
        String text = loaded.book.blocks.get(anchor.block).text;
        Words range = loaded.sentences.selection(text, anchor.block, anchor.words, new Position(hit.block, hit.words.start));
        if (range.start == selection.words.start && range.end == selection.words.end) return;
        selection = new Hit(range, anchor.block);
        mark(range, anchor.block);
    }

    private void cancelSelection() {
        if (selection == null) return;
        selection = null;
        if (card.isOpen()) mark(shown, shownBlock);
        else {
            resumeAfterCard = false;
            cardStop = null;
            mark(null, -1);
            setAutoScroll(autoScroll);
        }
    }

    private void mark(Words words, int block) {
        marked = words;
        markedBlock = block;
        tape.notifyDataSetChanged();
    }

    // ---------------------------------------------------------------- the card

    private boolean canTranslate(Hit hit) {
        if (loaded != null && loaded.heardBook != null && loaded.heardBook.gapOf(hit.block) != null) return false;
        // The dictionary is English: a book in another language is only text, and a tap must not stop the book
        String lang = loaded == null || loaded.book == null || loaded.book.lang == null ? "" : loaded.book.lang;
        return Words.canTranslate(lang, hit.words.word());
    }

    private void openCard(Hit hit, boolean selected) {
        if (!canTranslate(hit)) {
            card.close();
            return;
        }
        // The same word once more: as Continue
        if (!selected && card.isOpen() && shown != null && shownBlock == hit.block
                && shown.start == hit.words.start && shown.end == hit.words.end) {
            card.close();
            return;
        }
        if (!selected && !card.isOpen()) {
            resumeAfterCard = wantedBeforeCard();
            cardStop = stopPlace();
            pauseSound();
            updateControls();
        }
        if (!selected) Ui.buzz(list);
        mark(hit.words, hit.block);
        bringInSight(hit);   // after mark(): a change of the adapter puts back the place the list had before
        shown = hit.words;
        shownBlock = hit.block;
        controls().setVisibility(View.INVISIBLE);
        navigation.setVisibility(View.GONE);
        overlay.setVisibility(View.GONE);
        card.open(hit.words, loaded.title);
        updateBack();
    }

    private View controls() { return (View) ((ViewGroup) play.getParent()); }

    /** The selected words must stay in sight when the card takes half of the screen. */
    private void bringInSight(Hit hit) {
        View row = list.getChildAt(hit.block - list.getFirstVisiblePosition());
        if (!(row instanceof TextView text) || text.getLayout() == null) return;
        Layout l = text.getLayout();
        int firstLine = l.getLineForOffset(Math.min(hit.words.start, text.length()));
        int lastLine = l.getLineForOffset(Math.min(hit.words.end - 1, text.length()));
        int textTop = text.getTop() + text.getTotalPaddingTop();
        int top = textTop + l.getLineTop(firstLine), bottom = textTop + l.getLineBottom(lastLine);
        if (card.isOpen()) {
            // Keep the start in sight if the selection is taller than the text area.
            int by = top < 0 ? top : Math.min(Math.max(0, bottom - list.getHeight()), top);
            // Not scrollListBy: it goes no further than one height of the list, which is small after a turn of the screen
            if (by != 0) list.setSelectionFromTop(hit.block, text.getTop() - by - list.getListPaddingTop());
        } else {
            int height = (list.getHeight() + navigation.getHeight() - dp(WordCard.TRANSLATION_BAR_HEIGHT)) / 2;
            int need = bottom + text.getLineHeight() - height;
            markedTop = top < 0 || need > 0 ? text.getTop() - Math.min(Math.max(0, need), top) : KEEP;
        }
    }

    /** After the screen is turned: the word of the open card back into sight. */
    private void showMarked() {
        if (!card.isOpen() || shown == null) return;
        Hit hit = new Hit(shown, shownBlock);
        if (list.getChildAt(shownBlock - list.getFirstVisiblePosition()) != null) bringInSight(hit);
        else {
            list.setSelection(shownBlock);
            afterLayoutForBook(() -> { if (card.isOpen() && shown == hit.words) bringInSight(hit); });
        }
    }

    private void cardClosed() {
        updateBack();
        marked = null;
        markedBlock = -1;
        shown = null;
        shownBlock = -1;
        markedTop = KEEP;
        controls().setVisibility(View.VISIBLE);
        navigation.setVisibility(View.VISIBLE);
        tape.notifyDataSetChanged();
        setAutoScroll(autoScroll);
        long[] stop = cardStop;
        cardStop = null;
        if (maker.finding()) playWhenFound.set(resumeAfterCard || playWhenFound.get(player.pauses()), player.pauses());
        else {
            if (!destroyed) places.ready();
            if (!destroyed) aloudPlaces.ready();
            if (!destroyed && !soundWanted() && SettingsActivity.continueFromSentence(this)) {
                if (loaded != null && loaded.voice != null) loaded.voice.move(aloudPlaces.place());
                else backToSentenceStart(stop);
            }
            if (resumeAfterCard && !destroyed) playSound();
        }
        resumeAfterCard = false;
        updateControls();
    }

    private long[] stopPlace() {
        // After the end of the book Play starts it over: the card must not turn that into the last sentence once more.
        // Nor may it put the end of a file not all copied in the place of the kept one
        return bookReady() && !player.ended() && !player.unreached() ? new long[]{player.file(), player.ms(), player.moves()} : null;
    }

    /** The voice goes back to the start of the sentence it stopped in, if nothing has moved it while the card was open. */
    private void backToSentenceStart(long[] stop) {
        if (stop == null || !bookReady() || loaded.map == null || loaded.sentences == null) return;
        // Played on or moved with the card open (headset, notification): the reader has already chosen the place
        // (a failed jump puts the place back without a move; the end may come just after the card opened)
        if (player.moves() != stop[2] || player.ended() || player.file() != stop[0] || Math.abs(player.ms() - stop[1]) > 1000) return;
        Position p = loaded.map.heardAt((int) stop[0], stop[1]);   // in a gap of the map nobody knows the sentence
        if (p != null && !loaded.map.complete() && !loaded.sound().follows(loaded.map.timeOf(p), (int) stop[0], stop[1])) return;
        int s = p == null ? -1 : loaded.sentences.indexOf(p);
        if (s < 0) return;
        long[] start = Sentences.restart(stop, loaded.timeOf(loaded.sentences.start(s)), CARD_RESTART_MAX_MS);
        if (start == null || start[1] == stop[1]) return;
        player.seek((int) start[0], start[1]);   // not seekTo(): it would turn on auto-scroll for a reader who has scrolled away
        tick();
    }

    // ---------------------------------------------------------------- views

    private CharSequence icon(int res) {
        SpannableString s = new SpannableString("i");
        Drawable d = getDrawable(res).mutate();
        d.setTint(getColor(R.color.kit_accent));
        d.setBounds(0, 0, dp(32), dp(32));
        s.setSpan(new ImageSpan(d, ImageSpan.ALIGN_CENTER), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    private int dp(int n) { return Ui.dp(this, n); }

    /** A block of the book per row; the sentence that is heard is highlighted. */
    private final class Tape extends BaseAdapter {
        @Override public int getCount() { return loaded == null || loaded.book == null ? 0 : loaded.book.blocks.size(); }
        @Override public Object getItem(int i) { return loaded.book.blocks.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean isEnabled(int i) { return false; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            TextView view = (TextView) old;
            if (view == null) {
                view = new TextView(ReadAlongActivity.this);
                view.setLineSpacing(dp(4), 1f);
            }
            boolean gap = loaded.heardBook != null && loaded.heardBook.gapOf(i) != null;
            view.setTextColor(getColor(gap ? R.color.kit_accent : R.color.kit_text));
            Block block = loaded.book.blocks.get(i);
            boolean heading = block.kind == Block.HEADING, subtitle = block.kind == Block.SUBTITLE;
            // Keep the old pixel ratios for headings, including on devices with nonlinear font scaling.
            float fontPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSp, getResources().getDisplayMetrics());
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, heading ? fontPx * 26f / 18 : subtitle ? fontPx * 21f / 18 : fontPx);
            int style = heading || subtitle ? Typeface.BOLD
                    : block.kind == Block.EPIGRAPH || block.kind == Block.CITE ? Typeface.ITALIC : Typeface.NORMAL;
            view.setTypeface(Typeface.DEFAULT, style);
            view.setPadding(dp(20), dp(gap ? 16 : heading ? 20 : 6), dp(20), dp(gap ? 16 : heading ? 10 : 6));
            if (view == underlined) underlined = null;   // its text is replaced, the span goes with it
            view.setText(spans(i, block.text), TextView.BufferType.SPANNABLE);
            if (i == heardBlock) attach(view);
            return view;
        }

        private CharSequence spans(int row, String text) {
            boolean sentence = current >= 0 && loaded.sentences != null && loaded.sentences.start(current).block == row;
            boolean word = marked != null && markedBlock == row && marked.end <= text.length();
            if (!sentence && !word) return text;
            SpannableString s = new SpannableString(text);
            if (sentence) {
                int a = loaded.sentences.start(current).offset, b = Math.min(loaded.sentences.end(current).offset, text.length());
                if (a < b) s.setSpan(new BackgroundColorSpan(getColor(R.color.kit_selected)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (word) {
                // An active selection uses the selected color, with a stronger mark over the audio highlight.
                boolean overlaps = sentence && marked.start < loaded.sentences.end(current).offset
                        && marked.end > loaded.sentences.start(current).offset;
                int color = selection != null && !overlaps ? R.color.kit_selected : R.color.read_mark;
                s.setSpan(new BackgroundColorSpan(getColor(color)), marked.start, marked.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return s;
        }
    }
}
