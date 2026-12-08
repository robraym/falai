package br.com.falai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.style.ReplacementSpan;

/** Compact inline GIF selection; preserves the original identifier for sending. */
final class GifDraftSpan extends ReplacementSpan {
    static void apply(Context context, android.text.Editable draft) {
        for (GifDraftSpan span : draft.getSpans(0, draft.length(), GifDraftSpan.class)) draft.removeSpan(span);
        java.util.regex.Matcher tokens = java.util.regex.Pattern.compile("\\[GIF:[a-z_]+\\]").matcher(draft);
        while (tokens.find()) {
            int index = GifCatalog.index(tokens.group());
            if (index >= 0) draft.setSpan(new GifDraftSpan(context, index), tokens.start(), tokens.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
    private static final android.util.LruCache<Integer, Bitmap> thumbnails = new android.util.LruCache<>(24);
    private final Bitmap thumbnail;
    private final int size, gap;
    GifDraftSpan(Context context, int index) {
        size = Ui.dp(context, 36); gap = Ui.dp(context, 3);
        int resource = GifCatalog.FILES[index];
        Bitmap image = thumbnails.get(resource);
        if (image == null) {
            BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeResource(context.getResources(), resource, bounds);
            BitmapFactory.Options options = new BitmapFactory.Options(); options.inScaled = false;
            options.inSampleSize = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > size * 2) options.inSampleSize *= 2;
            image = BitmapFactory.decodeResource(context.getResources(), resource, options);
            if (image != null) thumbnails.put(resource, image);
        }
        thumbnail = image;
    }
    @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt metrics) {
        if (metrics != null) {
            paint.getFontMetricsInt(metrics);
            int center = (metrics.ascent + metrics.descent) / 2;
            metrics.ascent = metrics.top = Math.min(metrics.ascent, center - size / 2);
            metrics.descent = metrics.bottom = Math.max(metrics.descent, center + size / 2);
        }
        return size + gap * 2;
    }
    @Override public void draw(Canvas canvas, CharSequence text, int start, int end, float x,
            int top, int baseline, int bottom, Paint paint) {
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float y = baseline + (metrics.ascent + metrics.descent - size) / 2;
        if (thumbnail != null) {
            Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(thumbnail, null, new RectF(x + gap, y, x + gap + size, y + size), imagePaint);
        }
    }
}
