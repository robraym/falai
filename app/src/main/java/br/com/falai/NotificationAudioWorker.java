package br.com.falai;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.*;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import com.google.android.gms.tasks.Tasks;
import java.util.concurrent.TimeUnit;

/** Makes a local audio attachment available to notification consumers after durable download. */
public final class NotificationAudioWorker extends Worker {
    public NotificationAudioWorker(@NonNull Context context, @NonNull WorkerParameters params) { super(context, params); }
    static void schedule(Context context, String owner, String chat, String id) {
        if (id == null || !id.matches("[a-f0-9-]{36}")) return;
        OneTimeWorkRequest job = new OneTimeWorkRequest.Builder(NotificationAudioWorker.class)
                .setInputData(new Data.Builder().putString("owner", owner).putString("chat", chat).putString("id", id).build())
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build();
        WorkManager.getInstance(context).enqueueUniqueWork("audio-notice-" + owner + "-" + id, ExistingWorkPolicy.KEEP, job);
    }
    @NonNull @Override public Result doWork() {
        String owner = getInputData().getString("owner"), chat = getInputData().getString("chat"), id = getInputData().getString("id");
        Context context = getApplicationContext();
        if (!Backend.ready() || !Backend.uid().equals(owner)) return Result.success();
        try {
            Tasks.await(ChatAudio.fetch(context, chat, id), 90, TimeUnit.SECONDS);
            if (!Backend.uid().equals(owner)) return Result.success();
            Transcription.schedule(context, owner, id);
            for (android.service.notification.StatusBarNotification active : context.getSystemService(android.app.NotificationManager.class).getActiveNotifications()) {
                if (!id.equals(active.getTag()) || active.getId() != 0 || active.getNotification().extras.getBoolean("falai_reply_status")) continue;
                NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(active.getNotification());
                if (style == null) continue;
                android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(context, context.getPackageName() + ".chatmedia", ChatAudio.file(context, id));
                for (NotificationCompat.MessagingStyle.Message message : style.getMessages()) message.setData("audio/aac", uri);
                android.os.Bundle metadata = new android.os.Bundle(); metadata.putBoolean("falai_audio_attached", true);
                NotificationCompat.Builder builder = new NotificationCompat.Builder(context, active.getNotification()).setStyle(style).addExtras(metadata).setOnlyAlertOnce(true).setSilent(true);
                NotificationManagerCompat.from(context).notify(id, 0, builder.build());
            }
            return Result.success();
        } catch (Exception error) {
            Throwable cause = error.getCause() == null ? error : error.getCause();
            if (cause instanceof Backend.ApiException && java.util.Arrays.asList("not-found", "permission-denied", "invalid-argument").contains(((Backend.ApiException) cause).code)) return Result.failure();
            return getRunAttemptCount() >= 8 ? Result.failure() : Result.retry();
        }
    }
}
