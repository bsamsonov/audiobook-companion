package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.ui.Ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

/** What is needed on the run: under the thumb, always in the same place. */
final class PlayPanel extends LinearLayout {
    interface Presses {
        void skip(int direction);
        void toggle();
    }

    private static final int PLAYING = 1, READY = 2, SYNC = 4;
    private final Button back, play, forward;
    private int state = -1;

    PlayPanel(Context context, Presses presses) {
        super(context);
        back = Ui.bigButton(context, false);
        back.setText(icon(R.drawable.back));
        back.setContentDescription(context.getString(R.string.sentence_back));
        back.setOnClickListener(v -> { Ui.buzz(v); presses.skip(-1); });
        forward = Ui.bigButton(context, false);
        forward.setText(icon(R.drawable.forward));
        forward.setContentDescription(context.getString(R.string.sentence_forward));
        forward.setOnClickListener(v -> { Ui.buzz(v); presses.skip(1); });
        play = Ui.bigButton(context, true);
        play.setOnClickListener(v -> { Ui.buzz(v); presses.toggle(); });
        setTag("controls");
        setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(Ui.BIG)));
        LayoutParams side = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        side.setMarginEnd(dp(12));
        addView(back, side);
        LayoutParams middle = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2);
        middle.setMarginEnd(dp(12));
        addView(play, middle);
        addView(forward, new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
    }

    /** Called every tick: touch the buttons only when something about them changed. */
    void show(boolean playing, boolean ready, boolean sync) {
        int next = (playing ? PLAYING : 0) | (ready ? READY : 0) | (sync ? SYNC : 0);
        if (state == next) return;
        int changed = state < 0 ? PLAYING | READY | SYNC : state ^ next;
        state = next;
        Context context = getContext();
        if ((changed & SYNC) != 0) {
            // The same buttons jump a sentence with a map and 15 seconds without one
            back.setContentDescription(context.getString(sync ? R.string.sentence_back : R.string.skip_back_15));
            forward.setContentDescription(context.getString(sync ? R.string.sentence_forward : R.string.skip_forward_15));
        }
        if ((changed & PLAYING) != 0) {
            play.setText(Ui.withIcon(context, playing ? R.drawable.pause : R.drawable.play,
                    context.getString(playing ? R.string.pause : R.string.play)));
        }
        if ((changed & READY) != 0) {
            play.setEnabled(ready);
            // Without a map the buttons jump by 15 seconds instead of a sentence, so they are live whenever a book is
            back.setEnabled(ready);
            forward.setEnabled(ready);
            back.setAlpha(ready ? 1f : 0.4f);
            forward.setAlpha(ready ? 1f : 0.4f);
        }
    }

    private CharSequence icon(int res) {
        SpannableString s = new SpannableString("i");
        Drawable d = getContext().getDrawable(res).mutate();
        d.setTint(getContext().getColor(R.color.kit_accent));
        d.setBounds(0, 0, dp(32), dp(32));
        s.setSpan(new ImageSpan(d, ImageSpan.ALIGN_CENTER), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    private int dp(int n) { return Ui.dp(getContext(), n); }
}
