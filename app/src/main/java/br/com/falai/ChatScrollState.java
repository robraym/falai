package br.com.falai;

/** Follow intent survives intermediate layouts; only deliberate navigation changes it. */
final class ChatScrollState {
    private boolean following = true, scrolling, searching;
    void beginScroll() { scrolling = true; following = false; }
    void endScroll(boolean atBottom) { scrolling = false; following = atBottom; }
    void browseHistory() { following = false; }
    void search(boolean active) { searching = active; }
    boolean followsLatest() { return following && !scrolling && !searching; }
    boolean needsAlignment(int count, boolean layoutReady, boolean lastAttached, int lastBottom, int viewportBottom) {
        return followsLatest() && layoutReady && count > 0
                && (!lastAttached || Math.abs((long) lastBottom - viewportBottom) > 1);
    }
}
