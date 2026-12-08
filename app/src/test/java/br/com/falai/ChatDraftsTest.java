package br.com.falai;

import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 28)
public class ChatDraftsTest {
    private Context context;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE).edit().clear().commit();
    }
    @Test public void textGifAndReplySurviveReloadWithoutSending() {
        Bundle quote = new Bundle(); quote.putString("id", "message"); quote.putString("sender", "other");
        quote.putString("kind", "message"); quote.putString("text", "Olá!");
        String text = "  Bom dia 😀\n[GIF:heart]";
        ChatDrafts.save(context, "alice", "chat", text, quote);
        ChatDrafts.Draft restored = ChatDrafts.read(context.getApplicationContext(), "alice", "chat");
        assertNotNull(restored); assertEquals(text, restored.text);
        assertEquals("message", restored.reply.getString("id")); assertEquals("Olá!", restored.reply.getString("text"));
        assertTrue(restored.updatedAt > 0); assertFalse(restored.preview(context).contains("[GIF:"));
    }
    @Test public void conversationsAndAccountsStayIsolated() {
        ChatDrafts.save(context, "alice", "one", "Primeiro", null);
        ChatDrafts.save(context, "alice", "two", "Segundo", null);
        ChatDrafts.save(context, "bob", "one", "Outra conta", null);
        ChatDrafts.clear(context, "alice", "one");
        assertNull(ChatDrafts.read(context, "alice", "one"));
        assertEquals("Segundo", ChatDrafts.read(context, "alice", "two").text);
        assertEquals("Outra conta", ChatDrafts.read(context, "bob", "one").text);
    }
    @Test public void removingTextClearsDraftButPreparedReplyCanRemain() {
        ChatDrafts.save(context, "alice", "chat", "Olá", null);
        ChatDrafts.save(context, "alice", "chat", "   ", null);
        assertNull(ChatDrafts.read(context, "alice", "chat"));
        Bundle reply = new Bundle(); reply.putString("id", "message");
        ChatDrafts.save(context, "alice", "chat", "", reply);
        assertEquals(context.getString(R.string.draft_reply), ChatDrafts.read(context, "alice", "chat").preview(context));
    }
    @Test public void reopeningUnchangedDraftDoesNotChangeItsOrderingTimestamp() {
        ChatDrafts.save(context, "alice", "chat", "Olá", null);
        long before = ChatDrafts.read(context, "alice", "chat").updatedAt;
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(1));
        ChatDrafts.save(context, "alice", "chat", "Olá", null);
        assertEquals(before, ChatDrafts.read(context, "alice", "chat").updatedAt);
    }
    @Test public void malformedDraftCanBeReplaced() {
        context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE).edit().putString("alice:chat", "broken").commit();
        assertNull(ChatDrafts.read(context, "alice", "chat"));
        ChatDrafts.save(context, "alice", "chat", "Recuperado", null);
        assertEquals("Recuperado", ChatDrafts.read(context, "alice", "chat").text);
    }
}
