package br.com.falai;

import android.app.NotificationManager;
import android.content.Context;
import android.service.notification.StatusBarNotification;

/** Keeps shade notifications in sync when a chat is read inside the app. */
final class ChatNotifications {
    static void cancel(Context context, String chatId) {
        if (context == null || chatId == null) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        for (StatusBarNotification notice : manager.getActiveNotifications()) {
            if (notice.getId() == 0 && chatId.equals(notice.getNotification().extras.getString("falai_chatId")))
                manager.cancel(notice.getTag(), notice.getId());
        }
    }
    private ChatNotifications() { }
}
