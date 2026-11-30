package br.com.falai;

import android.view.View;
import android.view.ViewTreeObserver;
import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/** Anchors the bottom after measurement, including cover screens and late bubble resizing. */
final class ChatScrollController {
    private final RecyclerView list;
    private final LinearLayoutManager layout;
    private final RecyclerView.Adapter<?> adapter;
    private final ChatScrollState state = new ChatScrollState();
    private boolean queued, closed, userScrolling;
    private final Runnable align = this::alignAfterLayout;
    private final ViewTreeObserver.OnGlobalLayoutListener measured = this::requestAlignment;
    private final RecyclerView.AdapterDataObserver changes = new RecyclerView.AdapterDataObserver() {
        @Override public void onChanged() { requestAlignment(); }
        @Override public void onItemRangeInserted(int start, int count) { requestAlignment(); }
        @Override public void onItemRangeRemoved(int start, int count) { requestAlignment(); }
        @Override public void onItemRangeChanged(int start, int count) { requestAlignment(); }
        @Override public void onItemRangeChanged(int start, int count, Object payload) { requestAlignment(); }
        @Override public void onItemRangeMoved(int from, int to, int count) { requestAlignment(); }
    };
    private final RecyclerView.OnScrollListener scroll = new RecyclerView.OnScrollListener() {
        @Override public void onScrollStateChanged(@NonNull RecyclerView view, int next) {
            if (next == RecyclerView.SCROLL_STATE_DRAGGING || next == RecyclerView.SCROLL_STATE_SETTLING) {
                userScrolling = true; state.beginScroll(); cancelAlignment();
            } else if (next == RecyclerView.SCROLL_STATE_IDLE && userScrolling) {
                userScrolling = false;
                state.endScroll(!list.canScrollVertically(1)); requestAlignment();
            }
        }
    };
    ChatScrollController(RecyclerView list, LinearLayoutManager layout) {
        this.list = list; this.layout = layout; this.adapter = list.getAdapter();
        adapter.registerAdapterDataObserver(changes); list.addOnScrollListener(scroll);
        list.getViewTreeObserver().addOnGlobalLayoutListener(measured);
    }
    void search(boolean active) {
        state.search(active);
        if (active) cancelAlignment(); else requestAlignment();
    }
    void browseHistory() { state.browseHistory(); cancelAlignment(); }
    void requestAlignment() {
        if (closed || queued || !state.followsLatest() || !ViewCompat.isAttachedToWindow(list)) return;
        queued = true; ViewCompat.postOnAnimation(list, align);
    }
    private void cancelAlignment() { list.removeCallbacks(align); queued = false; }
    private void alignAfterLayout() {
        queued = false;
        if (closed || !ViewCompat.isAttachedToWindow(list)) return;
        int count = adapter.getItemCount();
        // The next global-layout event retries after an in-flight diff/resize; no polling loop.
        boolean ready = list.getHeight() > 0 && list.getWidth() > 0
                && !list.isComputingLayout() && !list.hasPendingAdapterUpdates() && !list.isLayoutRequested();
        View last = count > 0 ? layout.findViewByPosition(count - 1) : null;
        int bottom = last == null ? 0 : layout.getDecoratedBottom(last)
                + ((RecyclerView.LayoutParams) last.getLayoutParams()).bottomMargin;
        if (state.needsAlignment(count, ready, last != null, bottom, list.getHeight() - list.getPaddingBottom())) {
            if (last == null) {
                // Attach the last row first; its final height is not known until the next layout.
                layout.scrollToPosition(count - 1);
            } else {
                // Align the measured bottom, including a bubble taller than the cover-screen viewport.
                list.scrollBy(0, bottom - (list.getHeight() - list.getPaddingBottom()));
            }
        }
    }
    void close() {
        closed = true; cancelAlignment(); adapter.unregisterAdapterDataObserver(changes);
        list.removeOnScrollListener(scroll);
        ViewTreeObserver observer = list.getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnGlobalLayoutListener(measured);
    }
}
