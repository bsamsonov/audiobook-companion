package io.github.bsamsonov.listenreadai;

import io.github.bsamsonov.listenreadkit.ui.TranslationSettings;
import io.github.bsamsonov.listenreadkit.ui.WordCard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowAlertDialog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
public class AiSettingsTest {
    private static final String KEY = "chatgpt_copy_to_card", ON = "Put on the card automatically", OFF = "Off";

    private Activity activity;
    private SharedPreferences prefs;
    private TextView value;
    private Runnable tap;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        prefs = activity.getSharedPreferences(WordCard.PREFS, Activity.MODE_PRIVATE);
    }

    @Test public void onAtFirstAndTurnedOffAndOnByTheReader() {
        AiSettings settings = new AiSettings(null);
        assertEquals("only the row", 1, ((ViewGroup) settings.create(activity, prefs, this::row)).getChildCount());
        settings.refresh("ru");
        assertEquals(ON, value.getText().toString());
        assertTrue(AiSettings.insertsCopied(activity));

        choose(0, 1);
        assertEquals(OFF, value.getText().toString());
        assertFalse(AiSettings.insertsCopied(activity));
        assertFalse(prefs.getBoolean(KEY, true));

        choose(1, 0);
        assertEquals(ON, value.getText().toString());
        assertTrue(AiSettings.insertsCopied(activity));
    }

    @Test public void valueOfAnEarlierVersionIsKeptAndShown() {
        prefs.edit().putBoolean(KEY, false).apply();
        AiSettings settings = new AiSettings(null);
        settings.create(activity, prefs, this::row);
        settings.refresh("ru");
        assertEquals(OFF, value.getText().toString());
    }

    @Test public void otherControlsStayAboveAndAreRefreshed() {
        View other = new View(activity);
        String[] refreshed = {null};
        AiSettings settings = new AiSettings(new TranslationSettings() {
            @Override public View create(Activity a, SharedPreferences p, RowFactory rows) { return other; }
            @Override public void refresh(String lang) { refreshed[0] = lang; }
        });
        ViewGroup controls = (ViewGroup) settings.create(activity, prefs, this::row);
        settings.refresh("de");
        assertEquals(2, controls.getChildCount());
        assertSame(other, controls.getChildAt(0));
        assertEquals("de", refreshed[0]);
        assertEquals(ON, value.getText().toString());
    }

    private View row(int title, View shown, Runnable action) {
        assertEquals("Translation copied in ChatGPT", activity.getString(title));
        value = (TextView) shown;
        tap = action;
        return shown;
    }

    private void choose(int checked, int which) {
        tap.run();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(checked, dialog.getListView().getCheckedItemPosition());
        dialog.getListView().performItemClick(null, which, which);
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(dialog.isShowing());
    }
}
