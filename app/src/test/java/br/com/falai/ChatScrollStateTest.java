package br.com.falai;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChatScrollStateTest {
    @Test public void cacheAndServerSnapshotsBeforeFirstLayoutDoNotLoseTheInitialAnchor() {
        ChatScrollState state = new ChatScrollState();
        assertFalse(state.needsAlignment(0, false, false, 0, 0));
        assertFalse(state.needsAlignment(1, false, false, 0, 300)); // A timer notice arrives first.
        assertFalse(state.needsAlignment(51, false, false, 0, 300)); // Cache/server data, not measured yet.
        assertTrue(state.needsAlignment(51, true, false, 0, 300));
        assertFalse(state.needsAlignment(51, true, true, 300, 300));
    }
    @Test public void narrowCoverScreenAndLateBubbleGrowthKeepTheBottomVisible() {
        ChatScrollState state = new ChatScrollState();
        assertFalse(state.needsAlignment(50, true, true, 700, 700));
        assertTrue(state.needsAlignment(50, true, true, 700, 280)); // Smaller available viewport.
        assertFalse(state.needsAlignment(50, true, true, 280, 280));
        assertTrue(state.needsAlignment(50, true, true, 620, 280)); // Text wraps or photo is measured later.
        assertFalse(state.needsAlignment(50, true, true, 280, 280));
    }
    @Test public void largerViewportAlsoRealignsWithoutRepeatedLayoutsWhenAlreadyAtBottom() {
        ChatScrollState state = new ChatScrollState();
        assertTrue(state.needsAlignment(1, true, true, 280, 700));
        assertFalse(state.needsAlignment(1, true, true, 700, 700));
        assertFalse(state.needsAlignment(1, true, true, 701, 700));
    }
    @Test public void eachIncomingMessageRemainsVisibleAcrossDiffAndComposerHeightChanges() {
        ChatScrollState state = new ChatScrollState();
        assertFalse(state.needsAlignment(10, true, true, 300, 300));
        assertFalse(state.needsAlignment(11, false, false, 0, 300)); // Incoming diff is still being applied.
        assertTrue(state.needsAlignment(11, true, false, 0, 300));
        assertTrue(state.needsAlignment(11, true, true, 460, 300)); // New message is taller on the narrow screen.
        assertFalse(state.needsAlignment(11, true, true, 300, 300));
        assertTrue(state.needsAlignment(12, true, false, 0, 250)); // Next message and smaller composer viewport.
        assertFalse(state.needsAlignment(12, true, true, 250, 250));
        assertTrue(state.followsLatest());
    }
    @Test public void browsingOldMessagesIsNotInterruptedByNewMessagesOrResizing() {
        ChatScrollState state = new ChatScrollState(); state.beginScroll();
        assertFalse(state.needsAlignment(50, true, false, 0, 280));
        state.endScroll(false);
        assertFalse(state.needsAlignment(51, true, false, 0, 700));
        state.beginScroll(); state.endScroll(true);
        assertTrue(state.needsAlignment(52, true, false, 0, 700));
    }
    @Test public void searchingAndJumpingToAQuotedMessageNeverForceTheLatestPosition() {
        ChatScrollState state = new ChatScrollState(); state.search(true);
        assertFalse(state.needsAlignment(10, true, false, 0, 280));
        state.search(false);
        assertTrue(state.needsAlignment(50, true, false, 0, 280));
        state.browseHistory();
        assertFalse(state.needsAlignment(100, true, false, 0, 280));
    }
}
