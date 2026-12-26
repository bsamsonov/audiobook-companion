package io.github.bsamsonov.audiobookcompanion;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.bsamsonov.listenreadkit.ui.ThemedActivity;
import io.github.bsamsonov.listenreadkit.ui.Ui;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class AboutActivity extends ThemedActivity {
    private static final String LICENSES = "licenses";
    private static final String REPORT = "report";
    private ListView licenseList;
    private int licensePosition, licenseTop;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        boolean licenses = getIntent().getBooleanExtra(LICENSES, false);
        boolean report = getIntent().getBooleanExtra(REPORT, false);
        int title = licenses ? R.string.about_licenses : report ? R.string.about_report : R.string.about;
        setTitle(title);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.kit_background));
        root.setFitsSystemWindows(true);
        root.addView(Ui.header(this, title, this::finish), MATCH_PARENT, WRAP_CONTENT);
        if (licenses) showLicenses(root, saved);
        else if (report) showReport(root);
        else showAbout(root);
        setContentView(root);
        Ui.systemBars(getWindow());
    }

    @Override protected void onResume() {
        super.onResume();
        if (themeOverrideChanged()) recreate();
    }

    private void showAbout(LinearLayout root) {
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.about_scroll);
        Ui.scrollbar(scroll, getColor(R.color.kit_text));
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, pad, pad, pad);
        scroll.addView(content);

        heading(content, R.string.app_name);
        TextView version = label(16, R.color.kit_muted);
        try {
            version.setText(getString(R.string.about_version,
                    getPackageManager().getPackageInfo(getPackageName(), 0).versionName));
        } catch (PackageManager.NameNotFoundException e) {
            version.setText(R.string.about_version_unknown);
        }
        content.addView(version);
        paragraph(content, R.string.about_description);
        heading(content, R.string.about_privacy);
        paragraph(content, R.string.about_privacy_text);
        heading(content, R.string.about_dictionaries);
        paragraph(content, R.string.about_dictionaries_text);
        Button report = Ui.bigButton(this, false);
        report.setText(R.string.about_report);
        // The label does not fit one line at a large system font.
        report.setMaxLines(3);
        report.setPadding(pad, pad / 2, pad, pad / 2);
        report.setOnClickListener(v -> startActivity(new Intent(this, AboutActivity.class).putExtra(REPORT, true)));
        content.addView(report, MATCH_PARENT, WRAP_CONTENT);
        Button licenses = Ui.bigButton(this, false);
        licenses.setText(R.string.about_licenses);
        licenses.setOnClickListener(v -> startActivity(new Intent(this, AboutActivity.class).putExtra(LICENSES, true)));
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        below.topMargin = pad / 2;
        content.addView(licenses, below);
    }

    private void showReport(LinearLayout root) {
        int pad = Ui.dp(this, 16);
        ScrollView scroll = new ScrollView(this);
        Ui.scrollbar(scroll, getColor(R.color.kit_text));
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, pad, pad, pad);
        // Otherwise the selectable text takes the focus and the screen may open past the explanation.
        content.setFocusableInTouchMode(true);
        scroll.addView(content);
        paragraph(content, R.string.about_report_hint);
        TextView text = label(12, R.color.kit_text);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextIsSelectable(true);
        text.setText(R.string.about_report_loading);
        content.addView(text, MATCH_PARENT, WRAP_CONTENT);

        Button copy = Ui.bigButton(this, true);
        copy.setText(R.string.about_report_copy);
        copy.setMinimumHeight(Ui.dp(this, Ui.BIG));
        copy.setEnabled(false);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText(getString(R.string.about_report), text.getText().toString()));
            // Android 13 and later confirm a copy themselves.
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.about_report_copied, Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams bottom = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        bottom.setMargins(pad, pad / 2, pad, pad / 2);
        root.addView(copy, bottom);

        new Thread(() -> {
            String info = ReportInfo.collect(getApplicationContext());
            runOnUiThread(() -> {
                if (!isDestroyed() && !isFinishing()) {
                    text.setText(info);
                    copy.setEnabled(true);
                }
            });
        }, "report").start();
    }

    private TextView label(int size, int color) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setTextColor(getColor(color));
        return view;
    }

    private void heading(LinearLayout content, int title) {
        TextView view = label(20, R.color.kit_accent);
        view.setText(title);
        view.setAccessibilityHeading(true);
        // A long word at a large font is broken at a syllable, not anywhere
        view.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL);
        view.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 4));
        content.addView(view);
    }

    private void paragraph(LinearLayout content, int text) {
        TextView view = label(16, R.color.kit_text);
        view.setText(text);
        view.setPadding(0, 0, 0, Ui.dp(this, 12));
        content.addView(view);
    }

    private void showLicenses(LinearLayout root, Bundle saved) {
        if (saved != null) {
            licensePosition = saved.getInt("licensePosition");
            licenseTop = saved.getInt("licenseTop");
        }
        licenseList = new ListView(this);
        licenseList.setDivider(null);
        licenseList.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        Ui.scrollbar(licenseList, getColor(R.color.kit_text));
        root.addView(licenseList, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        TextView status = label(16, R.color.kit_text);
        status.setText(R.string.about_licenses_loading);
        status.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        root.addView(status);
        licenseList.setEmptyView(status);

        // Read the notices off the main thread. Only the visible lines need views and layout.
        new Thread(() -> {
            List<String> lines = new ArrayList<>();
            try {
                List<String> names = new ArrayList<>(List.of("NOTICE.txt", "third-party-licenses.txt", "onnxruntime-third-party-notices.txt"));
                names.addAll(Aloud.notices());
                for (String name : names) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                            getAssets().open(name), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) lines.add(line);
                    }
                    lines.add("");
                }
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing()) {
                        licenseList.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, lines) {
                            @Override public View getView(int position, View recycled, ViewGroup parent) {
                                TextView view = recycled instanceof TextView text ? text : label(14, R.color.kit_text);
                                view.setIncludeFontPadding(false);
                                view.setMinLines(1);
                                view.setText(getItem(position));
                                return view;
                            }
                        });
                        licenseList.setSelectionFromTop(licensePosition, licenseTop);
                    }
                });
            } catch (IOException e) {
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing()) status.setText(R.string.about_licenses_failed);
                });
            }
        }, "licenses").start();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (licenseList != null) {
            if (licenseList.getChildCount() > 0) {
                licensePosition = licenseList.getFirstVisiblePosition();
                licenseTop = licenseList.getChildAt(0).getTop() - licenseList.getPaddingTop();
            }
            out.putInt("licensePosition", licensePosition);
            out.putInt("licenseTop", licenseTop);
        }
    }
}
