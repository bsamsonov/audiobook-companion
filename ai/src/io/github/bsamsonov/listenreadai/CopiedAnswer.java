package io.github.bsamsonov.listenreadai;

import io.github.bsamsonov.listenreadkit.ui.AiQuestion;
import io.github.bsamsonov.listenreadkit.ui.WordCard;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.View;
import android.view.ViewTreeObserver;

/** Takes short translations copied after the reader opens ChatGPT from a word card. */
public final class CopiedAnswer {
    // The key used by Android 13 and by password managers on earlier versions.
    private static final String SENSITIVE = "android.content.extra.IS_SENSITIVE";

    private final Context context;
    private AiQuestion question;
    private long since;

    private CopiedAnswer(Context context) { this.context = context; }

    /**
     * Install once per card on the main thread, before the reader can tap ChatGPT. The card may still be detached.
     * The clipboard is consulted on window focus only after a successful ChatGPT tap, while the card still shows that word
     * and insertion is enabled, and no more after the card has taken an answer.
     */
    public static void attach(WordCard card) {
        CopiedAnswer copied = new CopiedAnswer(card.getContext());
        card.setOnAiQuestion(copied::asked);
        ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> {
            if (focused) copied.takeCopied();
        };
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                view.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
            }
        });
        if (card.isAttachedToWindow()) card.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
    }

    private void asked(AiQuestion asked) {
        question = AiSettings.insertsCopied(context) ? asked : null;
        if (question != null) since = System.currentTimeMillis();
    }

    private void takeCopied() {
        if (question == null) return;
        if (!question.isOpen() || !AiSettings.insertsCopied(context)) {
            question = null;
            return;
        }
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        if (!mayBeCopied(clipboard.getPrimaryClipDescription())) return;
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || !mayBeCopied(clip.getDescription()) || clip.getItemCount() == 0) return;
        since = clip.getDescription().getTimestamp();
        String text = CopiedTranslation.of(clip.getItemAt(0).getText(), question.word(), question.sentence());
        if (!text.isEmpty() && question.answer(text)) question = null;   // what is copied later is not about this word
    }

    private boolean mayBeCopied(ClipDescription about) {
        return about != null && CopiedTranslation.mayBe(since, about.getTimestamp(), about.hasMimeType("text/*"),
                about.getExtras() != null && about.getExtras().getBoolean(SENSITIVE));
    }
}
