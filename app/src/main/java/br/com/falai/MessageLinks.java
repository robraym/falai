package br.com.falai;

import android.content.ActivityNotFoundException;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.text.util.LinkifyCompat;
import java.util.function.BooleanSupplier;

/** Browser links that do not consume the conversation's long-press selection gesture. */
final class MessageLinks {
    static void bind(TextView view, SpannableStringBuilder text, BooleanSupplier canOpen) {
        LinkifyCompat.addLinks(text, Linkify.WEB_URLS);
        for (URLSpan link : text.getSpans(0, text.length(), URLSpan.class)) {
            int start = text.getSpanStart(link), end = text.getSpanEnd(link);
            text.removeSpan(link);
            String scheme = android.net.Uri.parse(link.getURL()).getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) continue;
            text.setSpan(new BrowserLink(link.getURL(), canOpen), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(text);
        view.setLinkTextColor(view.getContext().getColor(R.color.message_link));
        view.setHighlightColor(0x3353BDEB);
        if (text.getSpans(0, text.length(), URLSpan.class).length > 0) {
            view.setLinksClickable(true);
            view.setMovementMethod(new TapMovement());
        }
    }
    private static final class BrowserLink extends URLSpan {
        private final BooleanSupplier canOpen;
        BrowserLink(String url, BooleanSupplier canOpen) { super(url); this.canOpen = canOpen; }
        @Override public void onClick(View widget) {
            if (!canOpen.getAsBoolean()) return;
            try { super.onClick(widget); }
            catch (ActivityNotFoundException | SecurityException error) {
                Toast.makeText(widget.getContext(), R.string.link_open_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }
    private static final class TapMovement extends LinkMovementMethod {
        private URLSpan pressed;
        private float downX, downY;
        @Override public boolean onTouchEvent(TextView view, Spannable text, MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pressed = linkAt(view, text, event);
                downX = event.getX(); downY = event.getY();
                if (pressed != null) Selection.setSelection(text, text.getSpanStart(pressed), text.getSpanEnd(pressed));
                return pressed != null;
            }
            if (action == MotionEvent.ACTION_MOVE && pressed != null) {
                int slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
                if (Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) {
                    pressed = null; Selection.removeSelection(text);
                }
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                URLSpan link = pressed; pressed = null; Selection.removeSelection(text);
                if (action == MotionEvent.ACTION_UP && link != null && link == linkAt(view, text, event)
                        && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()) link.onClick(view);
                return link != null;
            }
            return pressed != null;
        }
        private URLSpan linkAt(TextView view, Spannable text, MotionEvent event) {
            Layout layout = view.getLayout(); if (layout == null) return null;
            float x = event.getX() - view.getTotalPaddingLeft() + view.getScrollX();
            float y = event.getY() - view.getTotalPaddingTop() + view.getScrollY();
            if (y < 0 || y >= layout.getHeight()) return null;
            int line = layout.getLineForVertical((int) y);
            if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null;
            int offset = layout.getOffsetForHorizontal(line, x);
            URLSpan[] links = text.getSpans(offset, offset, URLSpan.class);
            for (URLSpan link : links) if (offset < text.getSpanEnd(link)) return link;
            return null;
        }
    }
    private MessageLinks() { }
}
