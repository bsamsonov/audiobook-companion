package io.github.bsamsonov.listenreadfolder;

/**
 * Whether a book that is chosen is the open one and just stays open: reading it again stops the voice. access: the same grant;
 * folder: the same folder, maybe with another grant; writes: the new grant lets the app write there and the earlier one does
 * not; wanted: the voice plays, or is paused only for a search.
 */
public record SameBook(boolean access, boolean folder, boolean writes, boolean wanted) {
    /**
     * textRead: the text of the folder, if there is one, was read. current: the book is open and need not be read again.
     * asFolder: chosen in the window of the system; the folder is read again then on a pause, whatever has changed in it, and for
     * the right to write, which the app asks for this way.
     */
    public boolean stays(boolean textRead, boolean current, boolean asFolder) {
        return current && !(asFolder && writes) && (wanted ? access || folder : access && textRead && !asFolder);
    }
}
