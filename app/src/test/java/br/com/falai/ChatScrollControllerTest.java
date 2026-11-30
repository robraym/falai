package br.com.falai;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

/** Exercises real RecyclerView measurement and scrolling without a device or Firebase. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {26, 35}, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ChatScrollControllerTest {
    private ActivityController<Activity> activity;
    private RecyclerView list;
    private LinearLayoutManager layout;
    private Rows rows;
    private ChatScrollController scroll;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().visible();
        list = new RecyclerView(activity.get());
        layout = new LinearLayoutManager(activity.get()); layout.setStackFromEnd(true);
        list.setLayoutManager(layout); rows = new Rows(); list.setAdapter(rows);
        FrameLayout root = new FrameLayout(activity.get());
        root.addView(list, new FrameLayout.LayoutParams(-1, -1)); activity.get().setContentView(root);
        scroll = new ChatScrollController(list, layout);
    }
    @After public void cleanup() { scroll.close(); activity.pause().stop().destroy(); }
    private void settle(int width, int height) {
        for (int pass = 0; pass < 6; pass++) {
            list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            list.layout(0, 0, width, height);
            list.getViewTreeObserver().dispatchOnGlobalLayout();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS);
        }
        assertEquals("Requested screen width must be used", width, list.getWidth());
        assertEquals("Requested viewport height must be used", height, list.getHeight());
    }
    private void assertLatestVisible() {
        View last = layout.findViewByPosition(rows.getItemCount() - 1);
        assertNotNull("Latest row must be attached", last);
        assertEquals(list.getHeight() - list.getPaddingBottom(), layout.getDecoratedBottom(last));
        assertFalse("Nothing remains below the viewport", list.canScrollVertically(1));
    }
    @Test public void coldOpenWithCacheThenServerDataReachesTheLastMessageOnTheCoverScreen() {
        rows.set(1, 70); rows.set(50, 70); // A notice followed by cached history, before the first layout.
        settle(300, 250); assertLatestVisible();
        rows.set(51, 70); settle(300, 250); assertLatestVisible(); // Server delivers the new message.
    }
    @Test public void laterViewportResizeAndTallLastBubbleStillExposeItsBottom() {
        rows.set(50, 70); settle(400, 700); assertLatestVisible();
        rows.lastHeight = 600; rows.notifyItemChanged(49);
        settle(280, 240); assertLatestVisible();
        settle(280, 170); assertLatestVisible(); // Keyboard/composer/insets reduce available height.
    }
    @Test public void explicitHistoryNavigationIsPreservedWhenAnotherMessageArrives() {
        rows.set(50, 70); settle(300, 250); assertLatestVisible();
        scroll.browseHistory(); layout.scrollToPositionWithOffset(10, 0); settle(300, 250);
        int first = layout.findFirstVisibleItemPosition();
        View anchor = layout.findViewByPosition(first); int top = layout.getDecoratedTop(anchor);
        rows.set(51, 70); settle(300, 250);
        assertEquals(first, layout.findFirstVisibleItemPosition());
        assertEquals(top, layout.getDecoratedTop(layout.findViewByPosition(first)));
        assertTrue(list.canScrollVertically(1));
    }
    private static final class Holder extends RecyclerView.ViewHolder { Holder(View view) { super(view); } }
    private static final class Rows extends RecyclerView.Adapter<Holder> {
        int count, lastHeight = 70;
        void set(int count, int height) {
            int previous = this.count; this.count = count; this.lastHeight = height;
            if (count > previous) notifyItemRangeInserted(previous, count - previous); else notifyDataSetChanged();
        }
        @Override public int getItemCount() { return count; }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new Holder(new View(parent.getContext()));
        }
        @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
            holder.itemView.setLayoutParams(new RecyclerView.LayoutParams(-1, position == count - 1 ? lastHeight : 70));
        }
    }
}
