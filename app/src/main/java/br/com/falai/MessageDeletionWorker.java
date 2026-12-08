package br.com.falai;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.google.android.gms.tasks.Tasks;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MessageDeletionWorker extends Worker {
    public MessageDeletionWorker(@NonNull Context context, @NonNull WorkerParameters parameters) { super(context, parameters); }
    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext(); String id = getInputData().getString("id");
        if (id == null) return Result.success();
        JSONObject stored = PendingDeletion.get(context, id);
        if (stored == null || "complete".equals(stored.optString("status"))) return Result.success();
        String owner = stored.optString("owner"), chat = stored.optString("chat");
        if (!Backend.ready() || !owner.equals(Backend.uid())) return Result.retry();
        JSONObject job = PendingDeletion.claim(context, owner, id, System.currentTimeMillis());
        if (job == null) return PendingDeletion.get(context, id) == null ? Result.success() : Result.retry();
        JSONArray targets = job.optJSONArray("targets"); if (targets == null) return Result.failure();
        for (int i = 0; i < targets.length(); i++) {
            JSONObject target = targets.optJSONObject(i);
            if (target == null || !target.optString("state").isEmpty()) continue;
            if (!owner.equals(Backend.uid())) { PendingDeletion.status(context, id, "pending"); return Result.retry(); }
            try {
                Tasks.await(Backend.call("deleteMessage", Backend.data("chatId", chat, "messageId", target.optString("id"), "scope", "all")), 60, TimeUnit.SECONDS);
            } catch (Exception error) {
                Throwable cause = error.getCause() == null ? error : error.getCause();
                if (!(cause instanceof Backend.ApiException) || "unavailable".equals(((Backend.ApiException) cause).code)
                        || ((Backend.ApiException) cause).code.startsWith("database-")
                        || "resource-exhausted".equals(((Backend.ApiException) cause).code) || "unauthenticated".equals(((Backend.ApiException) cause).code)) {
                    PendingDeletion.status(context, id, "pending"); return Result.retry();
                }
                if (!"not-found".equals(((Backend.ApiException) cause).code)) {
                    PendingDeletion.mark(context, id, target.optString("id"), "failed"); continue;
                }
            }
            if ("audio".equals(target.optString("kind"))) ChatAudio.delete(context, target.optString("media"));
            else if ("image".equals(target.optString("kind"))) ChatMedia.delete(context, target.optString("media"));
            PendingDeletion.mark(context, id, target.optString("id"), "done");
        }
        PendingDeletion.status(context, id, "complete"); return Result.success();
    }
}
