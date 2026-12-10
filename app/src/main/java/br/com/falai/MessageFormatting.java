package br.com.falai;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.EditText;

/** Formatting markers are retained in stored text and interpreted only for display. */
final class MessageFormatting {
    private static final String[] MARKERS = {"*", "_", "~", "```"};
    private static final String[] LABELS = {"Negrito", "Itálico", "Tachado", "Monoespaçado"};
    private static final class HiddenMarker extends android.text.style.ReplacementSpan {
        @Override public int getSize(android.graphics.Paint paint, CharSequence text, int start, int end, android.graphics.Paint.FontMetricsInt metrics) { return 0; }
        @Override public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, android.graphics.Paint paint) { }
    }
    static SpannableStringBuilder display(String text) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String source = text == null ? "" : text;
        SpannableStringBuilder links = new SpannableStringBuilder(source);
        androidx.core.text.util.LinkifyCompat.addLinks(links, android.text.util.Linkify.WEB_URLS);
        java.util.List<int[]> ranges = new java.util.ArrayList<>();
        for (android.text.style.URLSpan link : links.getSpans(0, links.length(), android.text.style.URLSpan.class))
            ranges.add(new int[]{links.getSpanStart(link), links.getSpanEnd(link)});
        append(out, source, 0, 0, ranges);
        return out;
    }
    private static boolean insideLink(int offset, java.util.List<int[]> ranges) {
        for (int[] range : ranges) if (offset >= range[0] && offset < range[1]) return true;
        return false;
    }
    private static void append(SpannableStringBuilder out, String text, int depth, int offset, java.util.List<int[]> ranges) {
        for (int i = 0; i < text.length();) {
            if (insideLink(offset + i, ranges)) { out.append(text.charAt(i++)); continue; }
            int type = text.startsWith("```", i) ? 3 : text.charAt(i) == '*' ? 0 : text.charAt(i) == '_' ? 1 : text.charAt(i) == '~' ? 2 : -1;
            if (type >= 0 && depth < 8) {
                String marker = MARKERS[type]; int start = i + marker.length(); int end = text.indexOf(marker, start);
                while (end >= 0 && insideLink(offset + end, ranges)) end = text.indexOf(marker, end + marker.length());
                if (end > start && !Character.isWhitespace(text.charAt(start)) && !Character.isWhitespace(text.charAt(end - 1))
                        && (i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1)))
                        && (end + marker.length() == text.length() || !Character.isLetterOrDigit(text.charAt(end + marker.length())))) {
                    int first = out.length(); String inner = text.substring(start, end);
                    if (type == 3) out.append(inner); else append(out, inner, depth + 1, offset + start, ranges);
                    Object span = type == 0 ? new StyleSpan(Typeface.BOLD) : type == 1 ? new StyleSpan(Typeface.ITALIC)
                            : type == 2 ? new StrikethroughSpan() : new TypefaceSpan("monospace");
                    out.setSpan(span, first, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + marker.length(); continue;
                }
            }
            out.append(text.charAt(i++));
        }
    }
    static void enableSelection(EditText input) {
        java.util.List<Object> previewSpans = new java.util.ArrayList<>();
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable editable) {
                for (Object span : previewSpans) editable.removeSpan(span);
                previewSpans.clear();
                preview(editable, editable.toString(), 0, editable.length(), 0, previewSpans);
            }
        });
        input.setCustomSelectionActionModeCallback(new ActionMode.Callback() {
            @Override public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                for (int i = 0; i < LABELS.length; i++) menu.add(0, 0x7f0f1000 + i, 100 + i, LABELS[i]).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                return true;
            }
            @Override public boolean onPrepareActionMode(ActionMode mode, Menu menu) { return false; }
            @Override public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                int index = item.getItemId() - 0x7f0f1000;
                if (index < 0 || index >= MARKERS.length) return false;
                int start = Math.min(input.getSelectionStart(), input.getSelectionEnd()), end = Math.max(input.getSelectionStart(), input.getSelectionEnd());
                if (start < 0 || start == end) return true;
                String marker = MARKERS[index]; android.text.Editable editable = input.getText();
                editable.insert(end, marker); editable.insert(start, marker);
                input.setSelection(start + marker.length(), end + marker.length()); mode.finish(); return true;
            }
            @Override public void onDestroyActionMode(ActionMode mode) { }
        });
    }
    private static void preview(android.text.Editable editable, String text, int from, int limit, int depth, java.util.List<Object> spans) {
        for (int i = from; i < limit;) {
            int type = text.startsWith("```", i) ? 3 : text.charAt(i) == '*' ? 0 : text.charAt(i) == '_' ? 1 : text.charAt(i) == '~' ? 2 : -1;
            if (type >= 0 && depth < 8) {
                String marker = MARKERS[type]; int start = i + marker.length(), end = text.indexOf(marker, start);
                if (end > start && end + marker.length() <= limit && !Character.isWhitespace(text.charAt(start))
                        && !Character.isWhitespace(text.charAt(end - 1))
                        && (i == from || !Character.isLetterOrDigit(text.charAt(i - 1)))
                        && (end + marker.length() == limit || !Character.isLetterOrDigit(text.charAt(end + marker.length())))) {
                    Object span = type == 0 ? new StyleSpan(Typeface.BOLD) : type == 1 ? new StyleSpan(Typeface.ITALIC)
                            : type == 2 ? new StrikethroughSpan() : new TypefaceSpan("monospace");
                    editable.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); spans.add(span);
                    Object opening = new HiddenMarker(), closing = new HiddenMarker();
                    editable.setSpan(opening, i, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    editable.setSpan(closing, end, end + marker.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    spans.add(opening); spans.add(closing);
                    if (type != 3) preview(editable, text, start, end, depth + 1, spans);
                    i = end + marker.length(); continue;
                }
            }
            i++;
        }
    }
    private MessageFormatting() { }
}
