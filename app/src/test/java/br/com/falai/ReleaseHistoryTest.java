package br.com.falai;

import android.app.Application;
import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 28)
public class ReleaseHistoryTest {
    private Context context;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("release_history", Context.MODE_PRIVATE).edit().clear().commit();
    }
    @Test public void newVersionIsAnnouncedUntilAcknowledgedAndHistoryStaysAvailable() {
        assertTrue(ReleaseHistory.needsAnnouncement(context));
        ReleaseHistory.markSeen(context);
        assertFalse(ReleaseHistory.needsAnnouncement(context));
        assertTrue(ReleaseHistory.entries(context).length() > 0);
    }
    @Test public void acknowledgementOfAnotherVersionDoesNotHideThisRelease() {
        context.getSharedPreferences("release_history", Context.MODE_PRIVATE).edit().putString("seen", "2.0").commit();
        assertTrue(ReleaseHistory.needsAnnouncement(context));
    }
    @Test public void bundledHistoryHasUniqueVersionsAndCompleteCurrentRelease() throws Exception {
        JSONArray releases = ReleaseHistory.entries(context);
        java.util.Set<String> versions = new java.util.HashSet<>();
        boolean currentFound = false;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            assertTrue(versions.add(release.getString("version")));
            assertFalse(release.getString("date").isEmpty());
            JSONArray sections = release.getJSONArray("sections"); assertTrue(sections.length() > 0);
            for (int section = 0; section < sections.length(); section++) {
                JSONObject entry = sections.getJSONObject(section);
                assertFalse(entry.getString("title").isEmpty());
                assertTrue(entry.getJSONArray("items").length() > 0);
            }
            if (BuildConfig.VERSION_NAME.equals(release.getString("version"))) currentFound = true;
        }
        assertTrue("Publishing requires notes matching the installed public version", currentFound);
    }
}
