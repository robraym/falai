package br.com.falai;

import android.app.Application;
import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 28)
public class PendingDeletionTest {
    private Context context;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("pending_message_deletions", Context.MODE_PRIVATE).edit().clear().commit();
    }
    private String prepare() throws Exception {
        return PendingDeletion.prepare(context, "alice", "chat", new JSONArray()
                .put(new JSONObject().put("id", "one").put("kind", "image").put("media", "photo"))
                .put(new JSONObject().put("id", "two").put("kind", "audio").put("media", "audio")), 10000);
    }
    @Test public void cannotClaimBeforeFiveSecondsAndUndoCancelsWholeBatch() throws Exception {
        String id = prepare(); assertNotNull(id);
        assertNull(PendingDeletion.claim(context, "alice", id, 14999));
        assertEquals(2, PendingDeletion.pendingIds(context, "alice", "chat").size());
        assertTrue(PendingDeletion.undo(context, "alice", id, 14999));
        assertNull(PendingDeletion.get(context, id));
        assertNull(PendingDeletion.claim(context, "alice", id, 15000));
        assertTrue(PendingDeletion.pendingIds(context, "alice", "chat").isEmpty());
    }
    @Test public void atDeadlineUndoIsClosedAndDeletionCanBeClaimed() throws Exception {
        String id = prepare();
        assertFalse(PendingDeletion.undo(context, "alice", id, 15000));
        assertNotNull(PendingDeletion.claim(context, "alice", id, 15000));
        assertEquals("running", PendingDeletion.get(context, id).getString("status"));
        assertFalse(PendingDeletion.undo(context, "alice", id, 14000));
    }
    @Test public void reopeningDoesNotRestartGracePeriod() throws Exception {
        String id = prepare();
        assertEquals(15000, PendingDeletion.get(context.getApplicationContext(), id).getLong("deadline"));
        assertTrue(PendingDeletion.undo(context.getApplicationContext(), "alice", id, 14999));
    }
    @Test public void anotherAccountOrConversationCannotCancelOrSeeTheOperation() throws Exception {
        String id = prepare();
        assertFalse(PendingDeletion.undo(context, "bob", id, 14000));
        assertNull(PendingDeletion.claim(context, "bob", id, 16000));
        assertTrue(PendingDeletion.items(context, "bob", "chat").isEmpty());
        assertTrue(PendingDeletion.items(context, "alice", "other").isEmpty());
        assertNotNull(PendingDeletion.get(context, id));
    }
    @Test public void retriesSkipCompletedTargetsAndKeepTheirOptimisticTombstones() throws Exception {
        String id = prepare(); PendingDeletion.claim(context, "alice", id, 15000);
        PendingDeletion.mark(context, id, "one", "done"); PendingDeletion.status(context, id, "pending");
        JSONObject retry = PendingDeletion.claim(context, "alice", id, 20000);
        assertEquals("done", retry.getJSONArray("targets").getJSONObject(0).getString("state"));
        assertEquals("", retry.getJSONArray("targets").getJSONObject(1).optString("state"));
        assertEquals(2, PendingDeletion.pendingIds(context, "alice", "chat").size());
    }
    @Test public void failureRestoresOnlyFailedTargetsAndIsReportedOnce() throws Exception {
        String id = prepare();
        PendingDeletion.mark(context, id, "one", "done"); PendingDeletion.mark(context, id, "two", "failed");
        PendingDeletion.status(context, id, "complete");
        assertEquals(java.util.Set.of("one"), PendingDeletion.pendingIds(context, "alice", "chat"));
        assertEquals(1, PendingDeletion.reconcile(context, "alice", "chat", java.util.Collections.emptyMap()));
        assertEquals(0, PendingDeletion.reconcile(context, "alice", "chat", java.util.Collections.emptyMap()));
        assertEquals(java.util.Set.of("one"), PendingDeletion.pendingIds(context, "alice", "chat"));
    }
}
