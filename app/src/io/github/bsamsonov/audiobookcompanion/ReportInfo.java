package io.github.bsamsonov.audiobookcompanion;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import io.github.bsamsonov.listenreadkit.ui.TranslationLanguage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The text a reader can add to a report of a problem. It must not name their books or folders. */
final class ReportInfo {
    private ReportInfo() {}

    private static final int LINES = 200;
    private static final long TIMEOUT_SECONDS = 5;
    private static final Pattern LOG_PREFIX = Pattern.compile("^\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d+ [A-Z]/[^(]*\\(\\s*\\d+\\): ");
    private static final Pattern FRAME = Pattern.compile("\\s*(at [\\w$.<>/-]+\\([^()]*\\)|\\.\\.\\. \\d+ more)\\s*");
    private static final Pattern EXCEPTION =
            Pattern.compile("(?:[A-Za-z_$][\\w$]*\\.)+[\\w$]*(?:Exception|Error|Throwable|Failure)(?:\\$[\\w$]+)?(?=:)");
    private static final Pattern PATH = Pattern.compile("(?:content://|file://|/storage/|/sdcard/|/data/).*");

    static List<String> clean(List<String> log) {
        List<String> clean = new ArrayList<>();
        String message = null;   // the log prefix of the exception message which is being left out
        for (String line : log) {
            Matcher m = LOG_PREFIX.matcher(line);
            String prefix = m.find() ? m.group() : "";
            String body = line.substring(prefix.length());
            if (FRAME.matcher(body).matches()) {
                message = null;
                clean.add(line);
                continue;
            }
            // A message of several lines: each has the prefix of the first.
            if (prefix.equals(message) && !body.startsWith("Caused by: ") && !body.trim().startsWith("Suppressed: ")) continue;
            Matcher exception = EXCEPTION.matcher(body);
            if (exception.find()) {
                message = prefix;
                body = body.substring(0, exception.end());
            } else {
                message = null;
            }
            clean.add(prefix + PATH.matcher(body).replaceFirst("<path>"));
        }
        return new ArrayList<>(clean.subList(Math.max(0, clean.size() - LINES), clean.size()));
    }

    /** Not for the main thread: it waits for logcat. */
    static String collect(Context c) {
        StringBuilder s = new StringBuilder("App: ");
        try {
            PackageInfo app = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            s.append(app.versionName).append(" (").append(app.getLongVersionCode()).append(')');
        } catch (Exception e) {   // not the narrower class: the test runs this file without Android
            s.append("unknown");
        }
        s.append("\nAndroid: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(')');
        s.append("\nPhone: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL);
        s.append("\nABI: ").append(Build.SUPPORTED_ABIS[0]);
        s.append("\nInterface language: ").append(c.getResources().getConfiguration().getLocales().get(0).toLanguageTag());
        s.append("\nDictionary language: ").append(TranslationLanguage.name(c));
        s.append("\nSpeech model: ").append(SpeechModel.get(c).installed() ? "present" : "not present");
        s.append("\n\nLog:");
        try {
            for (String line : clean(log())) s.append('\n').append(line);
        } catch (IOException e) {
            s.append("\nlog is not available");
        }
        return s.toString();
    }

    /** Android gives an app its own lines only, without a permission. */
    private static List<String> log() throws IOException {
        // Without -t: logcat counts the lines before it looks at the tags.
        Process process = new ProcessBuilder("logcat", "-d", "-v", "time",
                "AudiobookCompanion:V", "ListenReadKit:V", "AnkiDroid:V", "AndroidRuntime:E", "*:S")
                .redirectErrorStream(true).start();
        // Reading blocks, so the time limit needs a thread of its own.
        Thread limit = new Thread(() -> {
            try {
                if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) process.destroyForcibly();
            } catch (InterruptedException ignored) {
                process.destroyForcibly();
            }
        }, "logcat-limit");
        limit.start();
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) lines.add(line);
            if (process.waitFor() != 0) throw new IOException("logcat failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } finally {
            process.destroy();
        }
        return lines;
    }
}
