package br.com.falai;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import java.util.HashMap;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {26, 35})
public class UpdateNoticeTest {
    private Context context;
    private NotificationManager manager;
    private Map<String, Object> offer;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        manager = context.getSystemService(NotificationManager.class);
        Shadows.shadowOf((Application) context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        context.getSharedPreferences("update_notices", Context.MODE_PRIVATE).edit().clear().putBoolean("enabled", true).commit();
        long code = (long) BuildConfig.VERSION_CODE + 3600;
        offer = new HashMap<>(); offer.put("versionName", "2.1"); offer.put("versionCode", code);
        offer.put("tag", "v2.1-apk." + code); offer.put("asset", "Falai.apk");
        offer.put("size", 100000); offer.put("digest", "sha256:" + "a".repeat(64));
    }
    @Test public void updateNoticeShowsAppIdentityClearActionAndOpensTheUpdateFlow() {
        manager.createNotificationChannel(new NotificationChannel("app_updates_v1", "Updates", NotificationManager.IMPORTANCE_DEFAULT));
        UpdateNotice.accept(context, offer);
        Notification notice = Shadows.shadowOf(manager).getAllNotifications().get(0);
        assertEquals("app_updates_v2", notice.getChannelId());
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(notice.getChannelId()).getImportance());
        assertNull("The system must not add a second large logo", notice.getLargeIcon());
        assertEquals(R.drawable.ic_app_update, notice.getSmallIcon().getResId());
        assertEquals(context.getString(R.string.apk_update_notification_title), notice.extras.getCharSequence(Notification.EXTRA_TITLE));
        assertTrue(notice.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("Toque para baixar e instalar"));
        assertEquals("android.app.Notification$BigTextStyle", notice.extras.getString(Notification.EXTRA_TEMPLATE));
        assertEquals(context.getString(R.string.apk_update_notification_body, "2.1"), notice.extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        assertNull("No image may be added to the content", notice.extras.getParcelable(Notification.EXTRA_PICTURE));
        assertEquals(context.getString(R.string.apk_update_now), notice.actions[0].title);
        assertEquals(notice.contentIntent, notice.actions[0].actionIntent);
        assertTrue(Shadows.shadowOf(notice.contentIntent).getSavedIntent().getBooleanExtra("appUpdate", false));
        UpdateNotice.accept(context, offer); assertEquals(1, Shadows.shadowOf(manager).getAllNotifications().size());
    }
    @Test public void disabledUpdatePreferenceNeverShowsANotice() {
        context.getSharedPreferences("update_notices", Context.MODE_PRIVATE).edit().putBoolean("enabled", false).commit();
        UpdateNotice.accept(context, offer); assertTrue(Shadows.shadowOf(manager).getAllNotifications().isEmpty());
    }
    @Test public void upgradingAnExistingNoticeReplacesItInsteadOfCreatingASecondNotification() {
        manager.createNotificationChannel(new NotificationChannel("app_updates_v1", "Updates", NotificationManager.IMPORTANCE_DEFAULT));
        manager.notify("app-update", 0, new Notification.Builder(context, "app_updates_v1")
                .setSmallIcon(R.drawable.ic_app_update).setContentTitle("Previous update notice").build());
        UpdateNotice.accept(context, offer);
        assertEquals(1, Shadows.shadowOf(manager).getAllNotifications().size());
        Notification notice = Shadows.shadowOf(manager).getAllNotifications().get(0);
        assertEquals("app_updates_v2", notice.getChannelId());
        assertEquals(R.drawable.ic_app_update, notice.getSmallIcon().getResId());
        assertNull(notice.getLargeIcon());
        UpdateNotice.accept(context, offer);
        assertEquals(1, Shadows.shadowOf(manager).getAllNotifications().size());
    }
    @Test public void channelUpgradePreservesAnExistingNotificationBlock() {
        manager.createNotificationChannel(new NotificationChannel("app_updates_v1", "Updates", NotificationManager.IMPORTANCE_NONE));
        UpdateNotice.accept(context, offer);
        assertTrue(Shadows.shadowOf(manager).getAllNotifications().isEmpty());
        assertEquals(NotificationManager.IMPORTANCE_NONE, manager.getNotificationChannel("app_updates_v2").getImportance());
    }
}
