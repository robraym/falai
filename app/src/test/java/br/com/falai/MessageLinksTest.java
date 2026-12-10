package br.com.falai;

import android.app.Activity;
import android.content.Intent;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.StyleSpan;
import android.text.style.URLSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class, sdk = 28)
public class MessageLinksTest {
    private Activity activity;
    private TextView view;
    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        view = new TextView(activity); view.setTextSize(16); activity.setContentView(view);
    }
    private void bind(String content, boolean allowed) {
        MessageLinks.bind(view, MessageFormatting.display(content), () -> allowed);
        view.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 900, 400);
    }
    private void event(int action, long time, float x) {
        MotionEvent event = MotionEvent.obtain(1000, time, action, x, view.getLayout().getLineBottom(0) / 2f, 0);
        view.getMovementMethod().onTouchEvent(view, (Spannable) view.getText(), event); event.recycle();
    }
    @Test public void webLinksAreHighlightedWithoutChangingFormattingOrAddress() {
        String address = "https://example.org/_abc_?name=foo_bar&x=1";
        bind("*Veja* " + address + " e www.example.com", true);
        Spannable text = (Spannable) view.getText();
        assertEquals("Veja " + address + " e www.example.com", text.toString());
        URLSpan[] links = text.getSpans(0, text.length(), URLSpan.class);
        assertEquals(2, links.length); assertEquals(address, links[0].getURL());
        assertEquals(1, text.getSpans(0, 4, StyleSpan.class).length);
        assertEquals(activity.getColor(R.color.message_link), view.getLinkTextColors().getDefaultColor());
    }
    @Test public void shortTapOpensBrowser() {
        bind("https://example.com", true);
        event(MotionEvent.ACTION_DOWN, 1000, 5); event(MotionEvent.ACTION_UP, 1100, 5);
        Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(opened); assertEquals(Intent.ACTION_VIEW, opened.getAction());
        assertEquals("https://example.com", opened.getDataString());
    }
    @Test public void longPressAndDragDoNotOpenTheLink() {
        bind("https://example.com", true);
        event(MotionEvent.ACTION_DOWN, 1000, 5);
        event(MotionEvent.ACTION_UP, 1000 + ViewConfiguration.getLongPressTimeout(), 5);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        event(MotionEvent.ACTION_DOWN, 1000, 5); event(MotionEvent.ACTION_MOVE, 1050, 200); event(MotionEvent.ACTION_UP, 1100, 5);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @Test public void selectionModePreventsOpeningAndOtherSchemesAreNotActivated() {
        bind("https://example.com", false);
        event(MotionEvent.ACTION_DOWN, 1000, 5); event(MotionEvent.ACTION_UP, 1100, 5);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        bind("javascript:alert(1) rtsp://example.com/video", true);
        Spannable text = (Spannable) view.getText();
        assertEquals(0, text.getSpans(0, text.length(), URLSpan.class).length);
    }
    @Test public void timestampRemainsOutsideClickableSpan() {
        SpannableStringBuilder text = MessageFormatting.display("https://example.com");
        text.append("  \uFFFC"); MessageLinks.bind(view, text, () -> true);
        Spannable rendered = (Spannable) view.getText();
        URLSpan link = rendered.getSpans(0, rendered.length(), URLSpan.class)[0];
        assertEquals("https://example.com".length(), rendered.getSpanEnd(link));
    }
}
