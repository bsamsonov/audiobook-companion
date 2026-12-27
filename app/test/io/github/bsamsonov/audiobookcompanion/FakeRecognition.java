package io.github.bsamsonov.audiobookcompanion;

/** All is well and nothing goes on, unless the test says otherwise. */
final class FakeRecognition implements Recognition {
    boolean supported = true, installed = true, downloading, finding, failed, mismatch, unreadable;

    @Override public boolean supported() { return supported; }
    @Override public boolean installed() { return installed; }
    @Override public boolean downloading() { return downloading; }
    @Override public boolean finding() { return finding; }
    @Override public boolean failed() { return failed; }
    @Override public boolean mismatch() { return mismatch; }
    @Override public boolean unreadable() { return unreadable; }
}
