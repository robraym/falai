package br.com.falai;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import java.util.Map;

/** Private account-scoped administration alerts, never a chat message. */
final class PessoaLimitNotice {
    private static final String CHANNEL = "pessoa_admin_v1";
    static synchronized void accept(Context context, Map<String, String> data) {
        if (!PessoaController.allowed() || !Backend.uid().equals(data.get("recipientId"))) return;
        String id = data.get("noticeId"), scope = data.get("limitScope");
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,200}") || !("total".equals(scope) || "user".equals(scope))) return;
        long expiresAt;
        int count;
        try {
            expiresAt = Long.parseLong(data.get("messageExpiresAt"));
            count = Integer.parseInt(data.get("limitCount"));
        } catch (RuntimeException invalid) { return; }
        if (expiresAt <= System.currentTimeMillis() || count < 1 || count > 10000) return;
        SharedPreferences preferences = context.getSharedPreferences("pessoa_notices_" + Backend.uid(), Context.MODE_PRIVATE);
        if (preferences.getBoolean(id, false)) return;
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManagerCompat notices = NotificationManagerCompat.from(context);
        if (!notices.areNotificationsEnabled()) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, context.getString(R.string.pessoa_admin_channel), NotificationManager.IMPORTANCE_DEFAULT));
            if (manager.getNotificationChannel(CHANNEL).getImportance() == NotificationManager.IMPORTANCE_NONE) return;
        }
        String name = data.get("limitedName");
        if (name == null || name.trim().isEmpty()) name = context.getString(R.string.pessoa_contact_fallback);
        if (name.length() > 100) name = name.substring(0, 100);
        String text = "total".equals(scope) ? context.getString(R.string.pessoa_ai_total_reached)
                : context.getString(R.string.pessoa_ai_user_reached, name, count);
        Intent intent = new Intent(context, MainActivity.class).setAction("br.com.falai.PESSOA_ADMIN")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("pessoaAdmin", true).putExtra("recipientId", Backend.uid());
        PendingIntent open = PendingIntent.getActivity(context, 1702, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        notices.notify(id, 0, new NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_app_update)
                .setContentTitle(context.getString(R.string.pessoa_limit_notification_title)).setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open)
                .setCategory(NotificationCompat.CATEGORY_STATUS).setAutoCancel(true).setOnlyAlertOnce(true)
                .setTimeoutAfter(expiresAt - System.currentTimeMillis()).build());
        SharedPreferences.Editor editor = preferences.edit(); if (preferences.getAll().size() >= 200) editor.clear();
        editor.putBoolean(id, true).apply();
    }
    private PessoaLimitNotice() { }
}
