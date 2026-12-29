package br.com.falai;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.google.android.gms.tasks.Tasks;
import org.json.JSONObject;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class OutgoingWorker extends Worker {
    public OutgoingWorker(@NonNull Context context, @NonNull WorkerParameters parameters) { super(context, parameters); }
    @NonNull @Override public Result doWork() {
        String owner = getInputData().getString("owner"), chat = getInputData().getString("chat");
        if (owner == null || chat == null || !Backend.ready() || !owner.equals(Backend.uid())) return Result.success();
        for (JSONObject item : OutgoingQueue.items(getApplicationContext(), owner, chat)) {
            if (!"pending".equals(item.optString("state"))) continue;
            String id = item.optString("id"), kind = item.optString("kind"), reply = item.optString("reply");
            Map<String, Object> data = Backend.data("chatId", chat, "messageId", id);
            boolean media = "image".equals(kind) || "audio".equals(kind);
            if (media) { data.put("kind", kind); data.put("mediaId", id); } else data.put("text", item.optString("text"));
            if (!reply.isEmpty()) data.put("replyToId", reply);
            try {
                if (media) {
                    byte[] bytes = "audio".equals(kind) ? ChatAudio.read(getApplicationContext(), id) : ChatMedia.read(getApplicationContext(), id);
                    Tasks.await(Backend.uploadChatMedia(chat, id, bytes, "audio".equals(kind) ? "audio/aac" : "image/jpeg"), 90, TimeUnit.SECONDS);
                }
                Tasks.await(Backend.call("sendMessage", data), 60, TimeUnit.SECONDS);
                OutgoingQueue.sent(getApplicationContext(), owner, item); ConsumoWidget.refresh(getApplicationContext());
            } catch (Exception e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                if (cause instanceof Backend.ApiException && !"unavailable".equals(((Backend.ApiException) cause).code)) {
                    OutgoingQueue.fail(getApplicationContext(), owner, item, ((Backend.ApiException) cause).code); continue;
                }
                if (cause instanceof java.io.FileNotFoundException) { OutgoingQueue.fail(getApplicationContext(), owner, item, ((Backend.ApiException) cause).code); continue; }
                return Result.retry();
            }
        }
        return Result.success();
    }
}
