package br.com.falai;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.work.*;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Durable, account-scoped outgoing messages. */
final class OutgoingQueue {
    private static SharedPreferences prefs(Context context, String owner) {
        return context.getSharedPreferences("outgoing_" + owner, Context.MODE_PRIVATE);
    }
    static synchronized boolean add(Context context, String owner, String chat, String id, String text, String kind, String reply) {
        try {
            long queuedAt = System.currentTimeMillis();
            for (JSONObject previous : items(context, owner, chat)) queuedAt = Math.max(queuedAt, previous.optLong("time") + 1);
            JSONObject item = new JSONObject().put("id", id).put("chat", chat).put("text", text)
                    .put("kind", kind == null ? "" : kind).put("reply", reply == null ? "" : reply)
                    .put("time", queuedAt).put("state", "pending");
            if (!prefs(context, owner).edit().putString(id, item.toString()).commit()) return false;
            schedule(context, owner, chat); notifyChange(context); return true;
        } catch (Exception e) { return false; }
    }
    static synchronized List<JSONObject> items(Context context, String owner, String chat) {
        List<JSONObject> result = new ArrayList<>();
        for (Object value : prefs(context, owner).getAll().values()) try {
            JSONObject item = new JSONObject((String) value);
            if (chat.equals(item.optString("chat"))) result.add(item);
        } catch (Exception ignored) { }
        result.sort(Comparator.comparingLong(item -> item.optLong("time")));
        return result;
    }
    static synchronized void remove(Context context, String owner, String id) {
        prefs(context, owner).edit().remove(id).commit(); notifyChange(context);
    }
    static synchronized void fail(Context context, String owner, JSONObject item) { fail(context, owner, item, ""); }
    static synchronized void fail(Context context, String owner, JSONObject item, String error) {
        try { item.put("state", "failed").put("error", error == null ? "" : error); prefs(context, owner).edit().putString(item.getString("id"), item.toString()).commit(); notifyChange(context); } catch (Exception ignored) { }
    }
    static synchronized void sent(Context context, String owner, JSONObject item) {
        try { item.put("state", "sent"); prefs(context, owner).edit().putString(item.getString("id"), item.toString()).commit(); notifyChange(context); } catch (Exception ignored) { }
    }
    static synchronized void retry(Context context, String owner, JSONObject item) {
        try { item.put("state", "pending").put("error", ""); prefs(context, owner).edit().putString(item.getString("id"), item.toString()).commit(); schedule(context, owner, item.getString("chat")); notifyChange(context); } catch (Exception ignored) { }
    }
    static void schedule(Context context, String owner, String chat) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(OutgoingWorker.class)
                .setInputData(new Data.Builder().putString("owner", owner).putString("chat", chat).build())
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build();
        WorkManager.getInstance(context).enqueueUniqueWork("outgoing-" + owner + "-" + chat, ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }
    private static void notifyChange(Context context) {
        context.sendBroadcast(new android.content.Intent("br.com.falai.OUTGOING_CHANGED").setPackage(context.getPackageName()));
    }
}
