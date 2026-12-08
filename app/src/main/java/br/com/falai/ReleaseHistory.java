package br.com.falai;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bundled, append-only release notes. Available offline and shared with the publisher. */
final class ReleaseHistory {
    private ReleaseHistory() { }

    static JSONArray entries(Context context) {
        try (InputStream input = context.getAssets().open("release-history.json")) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1; ) output.write(buffer, 0, count);
            return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8)).getJSONArray("releases");
        } catch (Exception error) {
            android.util.Log.w("Falai", "Release history unavailable", error);
            return new JSONArray();
        }
    }

    static boolean needsAnnouncement(Context context) {
        if (BuildConfig.VERSION_NAME.equals(context.getSharedPreferences("release_history", Context.MODE_PRIVATE).getString("seen", ""))) return false;
        JSONArray entries = entries(context);
        for (int i = 0; i < entries.length(); i++) {
            JSONObject release = entries.optJSONObject(i);
            if (release != null && BuildConfig.VERSION_NAME.equals(release.optString("version"))) return true;
        }
        return false;
    }

    static void markSeen(Context context) {
        context.getSharedPreferences("release_history", Context.MODE_PRIVATE).edit().putString("seen", BuildConfig.VERSION_NAME).apply();
    }

    static void show(FalaiActivity activity, boolean announcement) {
        SettingsPage page = new SettingsPage(activity, announcement ? R.string.release_whats_new : R.string.release_history);
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout contents = Ui.column(activity);
        contents.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 12), Ui.dp(activity, 8), Ui.dp(activity, 24));
        JSONArray entries = entries(activity);
        for (int i = 0; i < entries.length(); i++) {
            JSONObject release = entries.optJSONObject(i);
            if (release == null || (announcement && !BuildConfig.VERSION_NAME.equals(release.optString("version")))) continue;
            TextView version = Ui.text(activity, activity.getString(R.string.release_heading, release.optString("version")), 24, true);
            version.setTextColor(Appearance.primary(activity)); contents.addView(version);
            contents.addView(Ui.text(activity, release.optString("date"), 13, false));
            JSONArray sections = release.optJSONArray("sections");
            if (sections == null) continue;
            for (int sectionIndex = 0; sectionIndex < sections.length(); sectionIndex++) {
                JSONObject section = sections.optJSONObject(sectionIndex);
                if (section == null) continue;
                Ui.gap(contents, 22);
                TextView title = Ui.text(activity, section.optString("title"), 18, true);
                title.setTextColor(activity.getColor(R.color.text_primary)); contents.addView(title);
                JSONArray items = section.optJSONArray("items");
                if (items == null) continue;
                for (int item = 0; item < items.length(); item++) {
                    TextView text = Ui.text(activity, "• " + items.optString(item), 15, false);
                    text.setPadding(0, Ui.dp(activity, 10), 0, 0); contents.addView(text);
                }
            }
            Ui.gap(contents, 32);
        }
        scroll.addView(contents);
        page.body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (announcement) {
            LinearLayout actions = Ui.column(activity); actions.setGravity(Gravity.CENTER);
            actions.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 16));
            actions.addView(Ui.button(activity, R.string.release_continue, view -> page.dismiss())); page.body.addView(actions);
            page.setOnDismissListener(dialog -> { if (!activity.isChangingConfigurations()) markSeen(activity); });
        }
        page.show();
    }
}
