package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadfolder.FolderPlace;
import io.github.bsamsonov.listenreadfolder.OpenedBook;

import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/** The book as the screen needs it. */
final class Loaded extends OpenedBook {
    String access, note = "", syncWarning = "";
    /** A text was added: this one is to be read again, also if another book was being opened then. */
    boolean outdated;
    /** The place found in the folder; null after it was looked at, or if it could not be read. */
    FolderPlace.Look place;
    /** A book without audio: the fields of the sound are empty then. */
    AloudBook aloud;
    String aloudMet;
    /** Reads a book without audio; null in a book with audio. */
    AloudVoice reader;
    ShownVoice voice;
    DocumentFolder documents;
    List<Uri> audio = new ArrayList<>();
}
