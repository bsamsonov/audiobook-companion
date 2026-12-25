package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.TargetLang;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

/** One cancellable Google lookup. Only network failures and temporary HTTP errors get a second attempt. */
final class GoogleRequest {
    private static final int TIMEOUT_MS = 4000;
    private static final int RETRY_TIMEOUT_MS = 6000;
    private static final int RETRY_DELAY_MS = 400;

    interface Open { HttpURLConnection connection() throws IOException; }

    private final Open open;
    private volatile boolean cancelled;
    private HttpURLConnection active;

    public GoogleRequest(String text) {
        this(text, TargetLang.BUILT_IN);
    }

    public GoogleRequest(String text, String lang) {
        this(() -> (HttpURLConnection) URI.create(GoogleTranslate.url(text, lang)).toURL().openConnection());
    }

    GoogleRequest(Open open) { this.open = open; }

    public boolean isCancelled() { return cancelled; }

    public void cancel(Executor cleanup) {
        HttpURLConnection connection;
        synchronized (this) {
            if (cancelled) return;
            cancelled = true;
            connection = active;
        }
        // disconnect() itself may do I/O, so do not call it on the main thread.
        if (connection != null) cleanup.execute(() -> {
            try { connection.disconnect(); } catch (RuntimeException ignored) {}
        });
    }

    /** Run on a worker. The caller interrupts that worker when cancelling during the delay. */
    public String fetch() throws IOException {
        for (int attempt = 0; attempt < 2; attempt++) {
            if (cancelled || Thread.currentThread().isInterrupted()) return null;
            HttpURLConnection c = null;
            try {
                c = open.connection();
                int timeout = attempt == 0 ? TIMEOUT_MS : RETRY_TIMEOUT_MS;
                c.setConnectTimeout(timeout);
                c.setReadTimeout(timeout);
                c.setRequestProperty("User-Agent", "Mozilla/5.0");
                synchronized (this) {
                    if (cancelled) return null;
                    active = c;
                }
                int code = c.getResponseCode();
                if (cancelled) return null;
                if (code == HttpURLConnection.HTTP_OK) return readUtf8(c.getInputStream());
                boolean temporary = code == 408 || code == 500 || code == 502 || code == 503 || code == 504;
                if (attempt != 0 || !temporary || c.getHeaderField("Retry-After") != null) {
                    throw new IOException("HTTP " + code);
                }
            } catch (IOException e) {
                if (cancelled) return null;
                if (attempt != 0 || !(e instanceof UnknownHostException || e instanceof SocketTimeoutException
                        || e instanceof SocketException || e instanceof EOFException)) throw e;
            } finally {
                synchronized (this) { active = null; }
                if (c != null) c.disconnect();
            }
            if (cancelled) return null;
            try {
                Thread.sleep(RETRY_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private static String readUtf8(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int total = 0;
            int n;
            while ((n = stream.read(buffer)) != -1) {
                total += n;
                if (total > 256 * 1024) throw new IOException("response too large");
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
