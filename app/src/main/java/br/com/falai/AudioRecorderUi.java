package br.com.falai;

import android.media.MediaRecorder;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.lifecycle.*;

/** Inline press/release recording, slide to cancel and slide up to lock. */
final class AudioRecorderUi implements DefaultLifecycleObserver {
    private final ChatActivity activity;
    private final java.util.function.Consumer<String> send;
    private MediaRecorder recorder;
    private String id;
    private long started;
    private boolean locked, tracking;
    private boolean previousKeepScreenOn;
    private float downX, downY;
    private LinearLayout input, panel;
    private ImageButton action;
    private TextView timer, hint, dot;
    private VoiceWaveView wave;
    private android.animation.ObjectAnimator pulse;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() {
        if (recorder == null) return;
        long elapsed = SystemClock.elapsedRealtime() - started;
        timer.setText(AudioMessageView.time(elapsed));
        try { wave.sample(recorder.getMaxAmplitude() / 32768f); } catch (RuntimeException ignored) { }
        if (elapsed >= 120000) finish(true); else handler.postDelayed(this, 80);
    }};
    AudioRecorderUi(ChatActivity activity, java.util.function.Consumer<String> send) {
        this.activity = activity; this.send = send; activity.getLifecycle().addObserver(this);
    }
    void attach(LinearLayout input, ImageButton action) { this.input = input; this.action = action; }
    boolean recording() { return recorder != null; }
    boolean touch(MotionEvent event) {
        if (locked && !tracking) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (locked) return false;
                downX = event.getRawX(); downY = event.getRawY(); tracking = true;
                action.getParent().requestDisallowInterceptTouchEvent(true);
                start(false); return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking || recorder == null || locked) return true;
                float left = downX - event.getRawX(), up = downY - event.getRawY();
                if (left >= Ui.dp(activity, 80)) { tracking = false; finish(false); }
                else if (up >= Ui.dp(activity, 64)) lock();
                else {
                    action.setTranslationX(-Math.min(Ui.dp(activity, 36), Math.max(0, left * .4f)));
                    action.setTranslationY(-Math.min(Ui.dp(activity, 24), Math.max(0, up * .4f)));
                    hint.setAlpha(Math.max(.3f, 1 - Math.max(0, left) / Ui.dp(activity, 100)));
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!tracking) return true;
                tracking = false; action.getParent().requestDisallowInterceptTouchEvent(false);
                if (recorder != null && !locked) finish(true); else resetAction();
                return true;
            case MotionEvent.ACTION_CANCEL:
                tracking = false; if (!locked) finish(false); return true;
            default: return tracking;
        }
    }
    // Accessibility activation starts hands-free; normal presses use touch events.
    void click() { if (recorder == null) start(true); else if (locked) finish(true); }
    private void start(boolean handsFree) {
        if (recorder != null || input == null || !activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
        AudioMessageView.stopAll(); id = java.util.UUID.randomUUID().toString(); locked = handsFree;
        try {
            java.io.File file = ChatAudio.file(activity, id);
            if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) throw new java.io.IOException();
            recorder = new MediaRecorder(); recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS); recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioChannels(1); recorder.setAudioSamplingRate(24000); recorder.setAudioEncodingBitRate(24000);
            recorder.setMaxDuration(120000); recorder.setMaxFileSize(ChatMedia.MAX_BYTES);
            recorder.setOutputFile(file.getAbsolutePath());
            recorder.setOnInfoListener((r, what, extra) -> { if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) finish(true); });
            recorder.setOnErrorListener((r, what, extra) -> { finish(false); error(); });
            recorder.prepare(); recorder.start(); started = SystemClock.elapsedRealtime();
            showRecording(); action.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); handler.post(tick);
        } catch (Exception error) { finish(false); error(); }
    }
    private void showRecording() {
        previousKeepScreenOn = input.getKeepScreenOn(); input.setKeepScreenOn(true);
        for (int i = 0; i < input.getChildCount(); i++) input.getChildAt(i).setVisibility(View.GONE);
        panel = Ui.column(activity); panel.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 4), Ui.dp(activity, 6), Ui.dp(activity, 4));
        LinearLayout top = Ui.row(activity);
        dot = Ui.text(activity, "●", 14, false); dot.setTextColor(0xffff5c68);
        top.addView(dot, new LinearLayout.LayoutParams(Ui.dp(activity, 20), -2));
        timer = Ui.text(activity, "0:00", 14, true); timer.setMinWidth(Ui.dp(activity, 43)); top.addView(timer);
        wave = new VoiceWaveView(activity); top.addView(wave, new LinearLayout.LayoutParams(0, Ui.dp(activity, 26), 1));
        panel.addView(top, new LinearLayout.LayoutParams(-1, -2));
        hint = Ui.text(activity, "", 11, false); hint.setGravity(Gravity.CENTER); hint.setMinHeight(Ui.dp(activity, 24));
        hint.setOnClickListener(v -> { if (locked) finish(false); });
        panel.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        input.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        pulse = android.animation.ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, .3f, 1f);
        pulse.setDuration(900); pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        if (android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()) pulse.start();
        action.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start(); updateMode();
    }
    private void lock() { locked = true; resetAction(); updateMode(); action.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); }
    private void updateMode() {
        hint.setAlpha(1); hint.setText(locked ? R.string.audio_locked_cancel : R.string.audio_slide_hint);
        hint.setTextColor(locked ? 0xffff5c68 : activity.getColor(R.color.text_secondary));
        hint.setContentDescription(activity.getString(locked ? R.string.cancel : R.string.audio_slide_hint));
        action.setImageResource(locked ? R.drawable.ic_send : R.drawable.ic_microphone);
        action.setContentDescription(activity.getString(locked ? R.string.send : R.string.record_audio));
    }
    void cancel() { tracking = false; finish(false); }
    private void finish(boolean shouldSend) {
        if (recorder == null) return;
        MediaRecorder current = recorder; recorder = null; handler.removeCallbacks(tick);
        boolean valid = shouldSend && SystemClock.elapsedRealtime() - started >= 500;
        try { current.stop(); } catch (RuntimeException error) { valid = false; } finally { current.release(); }
        if (pulse != null) { pulse.cancel(); pulse = null; }
        if (panel != null) { input.removeView(panel); panel = null; }
        input.setKeepScreenOn(previousKeepScreenOn);
        for (int i = 0; i < input.getChildCount(); i++) input.getChildAt(i).setVisibility(View.VISIBLE);
        locked = false; resetAction(); action.setImageResource(R.drawable.ic_microphone); action.setContentDescription(activity.getString(R.string.record_audio));
        java.io.File file = ChatAudio.file(activity, id);
        if (valid && file.length() > 7 && file.length() <= ChatMedia.MAX_BYTES) {
            ChatAudio.trim(file.getParentFile(), file); send.accept(id);
        } else {
            ChatAudio.delete(activity, id);
            android.widget.Toast.makeText(activity, shouldSend ? R.string.audio_hold_hint : R.string.audio_cancelled, android.widget.Toast.LENGTH_SHORT).show();
        }
    }
    private void resetAction() {
        if (action == null) return;
        action.animate().cancel(); action.setTranslationX(0); action.setTranslationY(0); action.setScaleX(1); action.setScaleY(1);
    }
    private void error() { android.widget.Toast.makeText(activity, R.string.audio_error, android.widget.Toast.LENGTH_LONG).show(); }
    @Override public void onPause(LifecycleOwner owner) { cancel(); }
    @Override public void onDestroy(LifecycleOwner owner) { cancel(); activity.getLifecycle().removeObserver(this); }
    private static final class VoiceWaveView extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float[] levels = new float[32];
        VoiceWaveView(android.content.Context context) { super(context); paint.setColor(Appearance.primary(context)); paint.setStrokeCap(android.graphics.Paint.Cap.ROUND); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void sample(float value) {
            System.arraycopy(levels, 1, levels, 0, levels.length - 1);
            levels[levels.length - 1] = Math.max(.08f, Math.min(1, (float) Math.sqrt(Math.max(0, value)))); invalidate();
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas); float gap = getWidth() / 34f, center = getHeight() / 2f;
            paint.setStrokeWidth(Math.max(1, Math.min(Ui.dp(getContext(), 2), gap * .45f)));
            for (int i = 0; i < levels.length; i++) {
                float height = Math.max(Ui.dp(getContext(), 1), levels[i] * getHeight() * .42f), x = gap * (i + 1);
                canvas.drawLine(x, center - height, x, center + height, paint);
            }
        }
    }
}
