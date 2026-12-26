package io.github.bsamsonov.listenreadsound;

/** An exception for the log: where it happened, without its message, which can name the files of the owner. */
final class Trace {
    private Trace() {}

    private static final int FRAMES = 6;

    static String of(Throwable e) {
        StringBuilder s = new StringBuilder();
        for (int depth = 0; e != null && depth < 3; e = e.getCause(), depth++) {
            if (depth > 0) s.append("\n  caused by ");
            s.append(e.getClass().getName());
            StackTraceElement[] frames = e.getStackTrace();
            for (int i = 0; i < Math.min(FRAMES, frames.length); i++) s.append("\n    at ").append(frames[i]);
        }
        return s.toString();
    }
}
