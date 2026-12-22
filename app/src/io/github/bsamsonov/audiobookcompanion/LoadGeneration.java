package io.github.bsamsonov.audiobookcompanion;

/** A new token for every book load, including another load of the same folder. */
final class LoadGeneration {
    final String key;

    LoadGeneration(String key) { this.key = key; }

    boolean isCurrent(LoadGeneration current, String selectedKey) {
        return this == current && key.equals(selectedKey);
    }
}
