package br.com.falai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.*;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Seek bar rendered with the actual PCM amplitude envelope, decoded outside the UI thread. */
final class AudioWaveformView extends androidx.appcompat.widget.AppCompatSeekBar {
    private static final int BARS = 48;
    private static final java.util.concurrent.ExecutorService DECODER = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final android.util.LruCache<String, float[]> CACHE = new android.util.LruCache<>(80);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] levels;
    private String requested;
    AudioWaveformView(Context context) {
        super(context); setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0);
        setThumb(null); setSplitTrack(false); paint.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription(context.getString(R.string.audio_seek));
    }
    void load(File file, long duration) {
        String key = file.getAbsolutePath();
        if (key.equals(requested)) return;
        requested = key;
        synchronized (CACHE) { levels = CACHE.get(key); }
        if (levels != null) { invalidate(); return; }
        DECODER.execute(() -> {
            float[] decoded = readEnvelope(file, duration);
            if (decoded != null) synchronized (CACHE) { CACHE.put(key, decoded); }
            post(() -> { if (key.equals(requested)) { levels = decoded; invalidate(); } });
        });
    }
    @Override protected synchronized void onDraw(Canvas canvas) {
        float available = getWidth() - getPaddingLeft() - getPaddingRight();
        float step = available / BARS, middle = getHeight() / 2f;
        float fraction = getMax() <= 0 ? 0 : getProgress() / (float) getMax();
        paint.setStrokeWidth(Math.max(1, Math.min(Ui.dp(getContext(), 2), step * .5f)));
        int before = Appearance.primary(getContext()), after = getContext().getColor(R.color.text_secondary);
        for (int i = 0; i < BARS; i++) {
            float amplitude = levels == null ? 0 : levels[i];
            float height = Math.max(Ui.dp(getContext(), 1), amplitude * getHeight() * .4f);
            paint.setColor(i / (float) BARS < fraction ? before : after);
            paint.setAlpha(i / (float) BARS < fraction ? 255 : 125);
            float x = getPaddingLeft() + (i + .5f) * step;
            canvas.drawLine(x, middle - height, x, middle + height, paint);
        }
        paint.setColor(before); paint.setAlpha(255);
        canvas.drawCircle(getPaddingLeft() + fraction * available, middle, Ui.dp(getContext(), 3), paint);
    }
    private static float[] readEnvelope(File file, long duration) {
        if (duration <= 0 || duration > 121000) return null;
        MediaExtractor extractor = new MediaExtractor(); MediaCodec codec = null;
        try {
            extractor.setDataSource(file.getAbsolutePath());
            int track = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                if (extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("audio/")) { track = i; break; }
            }
            if (track < 0) return null;
            extractor.selectTrack(track); MediaFormat format = extractor.getTrackFormat(track);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)); codec.configure(format, null, null, 0); codec.start();
            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            boolean inputDone = false, done = false; float[] peaks = new float[BARS];
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo(); long deadline = android.os.SystemClock.elapsedRealtime() + 15000;
            while (!done && android.os.SystemClock.elapsedRealtime() < deadline) {
                if (!inputDone) {
                    int index = codec.dequeueInputBuffer(5000);
                    if (index >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(index); buffer.clear(); int count = extractor.readSampleData(buffer, 0);
                        if (count < 0) { codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true; }
                        else { codec.queueInputBuffer(index, 0, count, extractor.getSampleTime(), 0); extractor.advance(); }
                    }
                }
                int index = codec.dequeueOutputBuffer(info, 5000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat output = codec.getOutputFormat(); rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                } else if (index >= 0) {
                    ByteBuffer buffer = codec.getOutputBuffer(index);
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset); buffer.limit(info.offset + info.size); buffer.order(ByteOrder.LITTLE_ENDIAN);
                        long first = Math.max(0, info.presentationTimeUs) * rate / 1000000;
                        int sample = 0;
                        while (buffer.remaining() >= 2) {
                            int amplitude = Math.abs((int) buffer.getShort());
                            int bucket = (int) Math.min(BARS - 1, ((first + sample / Math.max(1, channels)) * BARS * 1000) / Math.max(1, duration * rate));
                            peaks[bucket] = Math.max(peaks[bucket], amplitude / 32768f); sample++;
                        }
                    }
                    done = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0; codec.releaseOutputBuffer(index, false);
                }
            }
            if (!done) return null;
            for (int i = 0; i < peaks.length; i++) peaks[i] = (float) Math.sqrt(peaks[i]);
            return peaks;
        } catch (Exception error) { return null; }
        finally { if (codec != null) { try { codec.stop(); } catch (RuntimeException ignored) { } codec.release(); } extractor.release(); }
    }
}
