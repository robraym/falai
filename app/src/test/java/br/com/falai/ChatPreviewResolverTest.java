package br.com.falai;

import com.google.firebase.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChatPreviewResolverTest {
    private Timestamp at(long millis) { return new Timestamp(new java.util.Date(millis)); }
    private Map<String, Object> message(long time) {
        Map<String, Object> value = new HashMap<>(); value.put("createdAt", at(time)); value.put("text", "Ok"); return value;
    }
    @Test public void removedDeletedNoticeIsExcludedJustLikeAnyRemovedMessage() {
        Map<String, Object> removed = message(3000); removed.put("deletedForAll", true); removed.put("hiddenFor", List.of("alice"));
        Map<String, Object> removedText = message(2000); removedText.put("hiddenFor", List.of("alice"));
        Map<String, Object> ok = message(1000);
        Map<String, Object> result = List.of(removed, removedText, ok).stream()
                .filter(value -> ChatPreviewResolver.visible(value, "alice", null, 0, 4000)).findFirst().orElse(null);
        assertSame(ok, result);
        assertTrue("The other participant still sees their deleted-message notice", ChatPreviewResolver.visible(removed, "bob", null, 0, 4000));
    }
    @Test public void deletionForEveryoneKeepsNoticeOnlyWhileItIsVisibleInTheConversation() {
        Map<String, Object> notice = message(1000); notice.put("deletedForAll", true);
        assertTrue(ChatPreviewResolver.visible(notice, "alice", null, 0, 4000));
        notice.put("hiddenFor", List.of("alice", "bob"));
        assertFalse(ChatPreviewResolver.visible(notice, "alice", null, 0, 4000));
        assertFalse(ChatPreviewResolver.visible(notice, "bob", null, 0, 4000));
    }
    @Test public void expiredOrClearedMessagesCannotBeRecoveredAsPreview() {
        Map<String, Object> value = message(2000); value.put("expiresAt", at(4000));
        assertFalse(ChatPreviewResolver.visible(value, "alice", null, 0, 4000));
        value.remove("expiresAt");
        assertFalse(ChatPreviewResolver.visible(value, "alice", at(2000), 0, 4000));
        assertFalse(ChatPreviewResolver.visible(value, "alice", null, 2000, 4000));
        assertTrue(ChatPreviewResolver.visible(value, "alice", at(1999), 1999, 4000));
    }
    @Test public void noRemainingVisibleMessageProducesNoPreviewCandidate() {
        Map<String, Object> value = message(2000); value.put("hiddenFor", List.of("alice"));
        assertFalse(ChatPreviewResolver.visible(value, "alice", null, 0, 4000));
        assertFalse(ChatPreviewResolver.visible(null, "alice", null, 0, 4000));
    }
}
