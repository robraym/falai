package br.com.falai;

import android.content.Context;
import android.os.Bundle;
import org.json.JSONObject;

/** Private device-local drafts, isolated by account and conversation. */
final class ChatDrafts {
    static final class Draft {
        final String text;
        final Bundle reply;
        final long updatedAt;
        Draft(String text, Bundle reply, long updatedAt) { this.text = text; this.reply = reply; this.updatedAt = updatedAt; }
        String preview(Context context) {
            if (text.trim().isEmpty()) return context.getString(R.string.draft_reply);
            java.util.regex.Matcher gifs = java.util.regex.Pattern.compile("\\[GIF:[a-z_]+\\]").matcher(text);
            StringBuffer preview = new StringBuffer();
            while (gifs.find()) gifs.appendReplacement(preview, java.util.regex.Matcher.quoteReplacement(GifCatalog.preview(context, gifs.group())));
            gifs.appendTail(preview);
            return preview.toString().replace('\n', ' ');
        }
    }
    private static android.content.SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE);
    }
    static Draft read(Context context, String owner, String chatId) {
        if (owner == null || owner.isEmpty() || chatId == null) return null;
        String stored = prefs(context).getString(owner + ":" + chatId, null);
        if (stored == null) return null;
        try {
            JSONObject value = new JSONObject(stored);
            Bundle reply = null;
            JSONObject quote = value.optJSONObject("reply");
            if (quote != null && !quote.optString("id").isEmpty()) {
                reply = new Bundle();
                for (String field : new String[]{"id", "sender", "kind", "text"})
                    if (quote.has(field) && !quote.isNull(field)) reply.putString(field, quote.getString(field));
            }
            String text = value.optString("text", "");
            return text.trim().isEmpty() && reply == null ? null : new Draft(text, reply, value.optLong("updatedAt"));
        } catch (Exception ignored) { return null; }
    }
    static void save(Context context, String owner, String chatId, String text, Bundle reply) {
        if (owner == null || owner.isEmpty() || chatId == null) return;
        if (text == null) text = "";
        if (text.trim().isEmpty() && reply == null) { clear(context, owner, chatId); return; }
        try {
            JSONObject content = new JSONObject().put("text", text);
            if (reply != null) {
                JSONObject quote = new JSONObject();
                for (String field : new String[]{"id", "sender", "kind", "text"})
                    if (reply.getString(field) != null) quote.put(field, reply.getString(field));
                content.put("reply", quote);
            }
            String key = owner + ":" + chatId;
            String old = prefs(context).getString(key, null);
            if (old != null) {
                try {
                    JSONObject previous = new JSONObject(old); previous.remove("updatedAt");
                    if (previous.toString().equals(content.toString())) return;
                } catch (Exception ignored) { /* Replace an unreadable older draft. */ }
            }
            content.put("updatedAt", System.currentTimeMillis());
            prefs(context).edit().putString(key, content.toString()).apply();
        } catch (Exception error) { android.util.Log.w("Falai", "Unable to save draft", error); }
    }
    static void clear(Context context, String owner, String chatId) { prefs(context).edit().remove(owner + ":" + chatId).apply(); }
    private ChatDrafts() { }
}
