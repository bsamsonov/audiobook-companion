package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.URL;
import java.net.URLStreamHandler;
import java.util.ArrayDeque;
import java.util.Queue;
import javax.net.ssl.SSLHandshakeException;

public final class GoogleRequestTest {
    private static final class Response extends HttpURLConnection {
        IOException failure;
        IOException readFailure;
        boolean disconnected;
        String retryAfter;
        Runnable onDisconnect = () -> {};

        Response(int code) {
            super(null);
            responseCode = code;
        }

        Response(IOException failure) {
            this(200);
            this.failure = failure;
        }

        @Override public int getResponseCode() throws IOException {
            if (failure != null) throw failure;
            return responseCode;
        }
        @Override public String getHeaderField(String name) {
            return "Retry-After".equalsIgnoreCase(name) ? retryAfter : null;
        }
        @Override public InputStream getInputStream() throws IOException {
            if (readFailure != null) throw readFailure;
            return new ByteArrayInputStream("[]".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        @Override public void disconnect() { disconnected = true; onDisconnect.run(); }
        @Override public void connect() {}
        @Override public boolean usingProxy() { return false; }
    }

    // A third attempt, or an unexpected retry, fails immediately on remove().
    private static void check(String expected, Response... calls) throws IOException {
        Queue<Response> replies = new ArrayDeque<>(java.util.Arrays.asList(calls));
        GoogleRequest request = new GoogleRequest(replies::remove);
        try {
            eq(expected, request.fetch());
        } catch (IOException e) {
            eq(null, expected);
            Response last = calls[calls.length - 1];
            if (last.failure != null) eq(last.failure, e);
            else eq("HTTP " + last.getResponseCode(), e.getMessage());
        }
        eq(0, replies.size());
        for (int i = 0; i < calls.length; i++) {
            eq(true, calls[i].disconnected);
            eq(i == 0 ? 4000 : 6000, calls[i].getConnectTimeout());
            eq(i == 0 ? 4000 : 6000, calls[i].getReadTimeout());
        }
    }

    public static void main(String[] args) throws Exception {
        check("[]", new Response(200));  // a valid response with no translation is final
        check("[]", new Response(new UnknownHostException()), new Response(200));
        check("[]", new Response(new SocketTimeoutException()), new Response(200));
        Response slow = new Response(200);
        slow.readFailure = new SocketTimeoutException();
        check("[]", slow, new Response(200));
        check("[]", new Response(503), new Response(200));
        check(null, new Response(502), new Response(504));
        check(null, new Response(new SocketTimeoutException()), new Response(new SocketTimeoutException()));
        check(null, new Response(403));
        check(null, new Response(429));
        Response busy = new Response(503);
        busy.retryAfter = "120";
        check(null, busy);
        check(null, new Response(new SSLHandshakeException("untrusted")));
        check(null, new Response(new IOException("response too large")));

        Response first = new Response(503);
        Queue<Response> only = new ArrayDeque<>();
        only.add(first);
        GoogleRequest closed = new GoogleRequest(only::remove);
        first.onDisconnect = () -> closed.cancel(Runnable::run);
        eq(null, closed.fetch());
        eq(true, closed.isCancelled());
        eq(null, closed.fetch());
        Response interrupted = new Response(503);
        interrupted.onDisconnect = () -> Thread.currentThread().interrupt();
        only.add(interrupted);
        eq(null, new GoogleRequest(only::remove).fetch());
        eq(true, Thread.interrupted());
        language();
        System.out.println("GoogleRequestTest: OK");
    }

    private static void language() throws IOException {
        Queue<String> urls = new ArrayDeque<>();
        URL.setURLStreamHandlerFactory(protocol -> "https".equals(protocol) ? new URLStreamHandler() {
            @Override protected HttpURLConnection openConnection(URL url) {
                urls.add(url.toString());
                return new Response(200);
            }
        } : null);
        eq("[]", new GoogleRequest("give up", "uk").fetch());
        eq(GoogleTranslate.url("give up", "uk"), urls.remove());
        eq("[]", new GoogleRequest("give up").fetch());
        eq(GoogleTranslate.url("give up", "ru"), urls.remove());
        eq(0, urls.size());
    }
}
