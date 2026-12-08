package br.com.falai;

import android.content.Context;
import androidx.work.*;
import com.google.firebase.firestore.DocumentSnapshot;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.*;

/** Durable grace period: no server mutation is allowed before the undo deadline. */
final class PendingDeletion {
    static final long GRACE_MS = 5000;
    private static android.content.SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("pending_message_deletions", Context.MODE_PRIVATE);
    }
    static synchronized JSONObject get(Context context, String id) {
        try { return new JSONObject(prefs(context).getString(id, "")); } catch (Exception ignored) { return null; }
    }
    static synchronized List<JSONObject> items(Context context, String owner, String chat) {
        List<JSONObject> result = new ArrayList<>();
        for (String key : prefs(context).getAll().keySet()) {
            JSONObject job = get(context, key);
            if (job != null && owner.equals(job.optString("owner")) && chat.equals(job.optString("chat"))) result.add(job);
        }
        result.sort(Comparator.comparingLong(value -> value.optLong("deadline")));
        return result;
    }
    static synchronized String prepare(Context context, String owner, String chat, JSONArray targets, long now) {
        if (owner == null || owner.isEmpty() || targets.length() == 0) return null;
        try {
            String id = UUID.randomUUID().toString();
            JSONObject job = new JSONObject().put("id", id).put("owner", owner).put("chat", chat)
                    .put("deadline", now + GRACE_MS).put("status", "pending").put("targets", targets);
            return prefs(context).edit().putString(id, job.toString()).commit() ? id : null;
        } catch (JSONException error) { return null; }
    }
    static String stage(Context context, String owner, String chat, List<DocumentSnapshot> docs) {
        JSONArray targets = new JSONArray();
        try {
            for (DocumentSnapshot doc : docs) targets.put(new JSONObject().put("id", doc.getId())
                    .put("kind", doc.getString("kind")).put("media", doc.getString("mediaId")));
        } catch (JSONException error) { return null; }
        String id = prepare(context, owner, chat, targets, System.currentTimeMillis());
        if (id == null) return null;
        try {
            OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(MessageDeletionWorker.class)
                    .setInputData(new Data.Builder().putString("id", id).build())
                    .setInitialDelay(GRACE_MS, TimeUnit.MILLISECONDS)
                    .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build();
            Operation operation = WorkManager.getInstance(context).enqueueUniqueWork("delete-messages-" + id, ExistingWorkPolicy.KEEP, work);
            Context app = context.getApplicationContext();
            operation.getResult().addListener(() -> {
                try { operation.getResult().get(); }
                catch (Exception error) { failUnscheduled(app, id); }
            }, Runnable::run);
            notifyChanged(context); return id;
        } catch (RuntimeException error) { prefs(context).edit().remove(id).commit(); return null; }
    }
    static synchronized boolean undo(Context context, String owner, String id, long now) {
        JSONObject job = get(context, id);
        if (job == null || !owner.equals(job.optString("owner")) || now >= job.optLong("deadline") || !"pending".equals(job.optString("status"))) return false;
        boolean removed = prefs(context).edit().remove(id).commit();
        if (removed) notifyChanged(context);
        return removed;
    }
    static synchronized JSONObject claim(Context context, String owner, String id, long now) {
        JSONObject job = get(context, id);
        if (job == null || !owner.equals(job.optString("owner")) || now < job.optLong("deadline") || "complete".equals(job.optString("status"))) return null;
        try { job.put("status", "running"); } catch (JSONException ignored) { return null; }
        return prefs(context).edit().putString(id, job.toString()).commit() ? job : null;
    }
    static synchronized void mark(Context context, String id, String targetId, String state) {
        JSONObject job = get(context, id); if (job == null) return;
        JSONArray targets = job.optJSONArray("targets"); if (targets == null) return;
        try {
            for (int i = 0; i < targets.length(); i++) if (targetId.equals(targets.getJSONObject(i).optString("id"))) targets.getJSONObject(i).put("state", state);
            prefs(context).edit().putString(id, job.toString()).commit(); notifyChanged(context);
        } catch (JSONException ignored) { }
    }
    static synchronized void status(Context context, String id, String status) {
        JSONObject job = get(context, id); if (job == null) return;
        try { job.put("status", status); prefs(context).edit().putString(id, job.toString()).commit(); notifyChanged(context); } catch (JSONException ignored) { }
    }
    private static synchronized void failUnscheduled(Context context, String id) {
        JSONObject job = get(context, id); if (job == null) return;
        JSONArray targets = job.optJSONArray("targets");
        if (targets != null) for (int i = 0; i < targets.length(); i++) mark(context, id, targets.optJSONObject(i).optString("id"), "failed");
        status(context, id, "complete");
    }
    static Set<String> pendingIds(Context context, String owner, String chat) {
        Set<String> ids = new HashSet<>();
        for (JSONObject job : items(context, owner, chat)) {
            JSONArray targets = job.optJSONArray("targets");
            if (targets != null) for (int i = 0; i < targets.length(); i++) {
                JSONObject target = targets.optJSONObject(i);
                if (target != null && !"failed".equals(target.optString("state"))) ids.add(target.optString("id"));
            }
        }
        return ids;
    }
    /** Keep optimistic tombstones until the normal conversation listener confirms deletion. */
    static synchronized int reconcile(Context context, String owner, String chat, Map<String, DocumentSnapshot> loaded) {
        int failures = 0;
        for (JSONObject job : items(context, owner, chat)) {
            JSONArray before = job.optJSONArray("targets"), remaining = new JSONArray();
            if (before == null) continue;
            for (int i = 0; i < before.length(); i++) {
                JSONObject target = before.optJSONObject(i); if (target == null) continue;
                if ("failed".equals(target.optString("state"))) { failures++; continue; }
                DocumentSnapshot doc = loaded.get(target.optString("id"));
                if ("done".equals(target.optString("state")) && doc != null
                        && (Boolean.TRUE.equals(doc.getBoolean("deletedForAll")) || HistoryRetention.expired(doc))) continue;
                remaining.put(target);
            }
            try {
                if (remaining.length() == 0) prefs(context).edit().remove(job.getString("id")).commit();
                else if (remaining.length() != before.length()) {
                    job.put("targets", remaining); prefs(context).edit().putString(job.getString("id"), job.toString()).commit();
                }
            } catch (JSONException ignored) { }
        }
        return failures;
    }
    private static void notifyChanged(Context context) {
        context.sendBroadcast(new android.content.Intent("br.com.falai.OUTGOING_CHANGED").setPackage(context.getPackageName()));
    }
    private PendingDeletion() { }
}
