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
    private long pausedAt, pausedTotal;
    private boolean locked, tracking;
    private boolean previousKeepScreenOn;
    private float downX, downY;
    private LinearLayout input, panel;
    private ImageButton action;
    private TextView timer, hint, dot;
    private LinearLayout lockedControls;
    private LinearLayout recordingLine;
    private RecordingPreview preview;
    private TextView pauseLabel;
    private ImageView pauseIcon;
    private VoiceWaveView wave;
    private android.animation.ObjectAnimator pulse;
    private RecordingLockGuide lockGuide;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable beginCapture = () -> {
        if (recorder == null) return;
        try {
            recorder.start(); started = SystemClock.elapsedRealtime(); handler.post(this.tick);
        } catch (RuntimeException error) { finish(false); error(); }
    };
    private final Runnable tick = new Runnable() { public void run() {
        if (recorder == null) return;
        long elapsed = elapsed();
        timer.setText(AudioMessageView.time(elapsed));
        if (pausedAt == 0) try { wave.sample(recorder.getMaxAmplitude() / 32768f); } catch (RuntimeException ignored) { }
        if (elapsed >= 120000) finish(true); else handler.postDelayed(this, 80);
    }};
    AudioRecorderUi(ChatActivity activity, java.util.function.Consumer<String> send) {
        this.activity = activity; this.send = send; activity.getLifecycle().addObserver(this);
    }
    void attach(LinearLayout input, ImageButton action) {
        this.input = input; this.action = action;
        // The held microphone grows above the composer without moving its layout.
        if (action.getParent() instanceof ViewGroup) {
            ViewGroup row = (ViewGroup) action.getParent(); row.setClipChildren(false); row.setClipToPadding(false);
            if (row.getParent() instanceof ViewGroup) ((ViewGroup) row.getParent()).setClipChildren(false);
        }
    }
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
                else if (up >= Ui.dp(activity, 80)) lock();
                else {
                    action.setTranslationX(-Math.min(Ui.dp(activity, 36), Math.max(0, left * .4f)));
                    action.setTranslationY(-Math.min(Ui.dp(activity, 80), Math.max(0, up)));
                    hint.setAlpha(Math.max(.3f, 1 - Math.max(0, left) / Ui.dp(activity, 100)));
                    if (lockGuide != null) lockGuide.progress(Math.max(0, up) / Ui.dp(activity, 80));
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!tracking) return true;
                tracking = false; action.getParent().requestDisallowInterceptTouchEvent(false);
                if (recorder != null && !locked) finish(true); else if (!locked) resetAction();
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
            recorder.prepare(); started = 0; pausedAt = pausedTotal = 0;
            showRecording(); action.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            SentMessageSound.recordingStart(activity);
            // Finish the 144 ms cue before microphone capture starts.
            handler.postDelayed(beginCapture, 210);
        } catch (Exception error) { finish(false); error(); }
    }
    private void showRecording() {
        previousKeepScreenOn = input.getKeepScreenOn(); input.setKeepScreenOn(true);
        for (int i = 0; i < input.getChildCount(); i++) input.getChildAt(i).setVisibility(View.GONE);
        panel = Ui.column(activity); panel.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 4), Ui.dp(activity, 6), Ui.dp(activity, 4));
        LinearLayout top = Ui.row(activity); recordingLine = top; top.setMinimumHeight(Ui.dp(activity, 40));
        dot = Ui.text(activity, "●", 14, false); dot.setTextColor(0xffff5c68);
        top.addView(dot, new LinearLayout.LayoutParams(Ui.dp(activity, 20), -2));
        timer = Ui.text(activity, "0:00", 14, false); timer.setTextColor(0xffff5c68);
        timer.setMinWidth(Ui.dp(activity, 43)); top.addView(timer);
        wave = new VoiceWaveView(activity); top.addView(wave, new LinearLayout.LayoutParams(0, Ui.dp(activity, 26), 1));
        panel.addView(top, new LinearLayout.LayoutParams(-1, -2));
        preview = new RecordingPreview(activity); panel.addView(preview, new LinearLayout.LayoutParams(-1, -2));
        hint = Ui.text(activity, "", 11, false); hint.setGravity(Gravity.CENTER); hint.setMinHeight(Ui.dp(activity, 24));
        hint.setOnClickListener(v -> { if (locked) finish(false); });
        top.addView(hint, new LinearLayout.LayoutParams(0, -2, 1));
        lockedControls = Ui.row(activity); lockedControls.setVisibility(View.GONE);
        ImageButton discard = Ui.icon(activity, R.drawable.ic_recording_delete, R.string.cancel, v -> finish(false));
        discard.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        discard.setImageTintList(android.content.res.ColorStateList.valueOf(0xffff5c68));
        lockedControls.addView(discard, new LinearLayout.LayoutParams(Ui.dp(activity, 44), Ui.dp(activity, 44)));
        LinearLayout pause = Ui.row(activity); pause.setGravity(Gravity.CENTER);
        pause.setBackground(Ui.shape(activity, R.color.search_surface, 22));
        pause.setFocusable(true); pause.setOnClickListener(v -> togglePause());
        pauseIcon = new ImageView(activity); pauseIcon.setImageResource(R.drawable.ic_audio_pause);
        pauseIcon.setImageTintList(android.content.res.ColorStateList.valueOf(activity.getColor(R.color.text_primary)));
        pause.addView(pauseIcon, new LinearLayout.LayoutParams(Ui.dp(activity, 18), Ui.dp(activity, 18)));
        pauseLabel = Ui.text(activity, activity.getString(R.string.audio_pause_recording), 14, false);
        pauseLabel.setTextColor(activity.getColor(R.color.text_primary)); pauseLabel.setPadding(Ui.dp(activity, 6), 0, 0, 0);
        pause.addView(pauseLabel); pause.setContentDescription(activity.getString(R.string.audio_pause_recording));
        lockedControls.addView(pause, new LinearLayout.LayoutParams(0, Ui.dp(activity, 44), 1));
        panel.addView(lockedControls, new LinearLayout.LayoutParams(-1, -2));
        input.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        pulse = android.animation.ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, .3f, 1f);
        pulse.setDuration(900); pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        if (android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()) pulse.start();
        clearActionAnimation();
        action.setPivotX(action.getWidth()); action.setPivotY(action.getHeight());
        if (!locked) action.animate().scaleX(1.65f).scaleY(1.65f).setDuration(180)
                .setInterpolator(new android.view.animation.OvershootInterpolator(.65f)).start();
        if (!locked) lockGuide = RecordingLockGuide.show(action);
        updateMode();
    }
    private void lock() {
        locked = true;
        if (lockGuide != null) lockGuide.lock();
        // Keep the real send control visible; its restoration must not depend on
        // an animation callback that can be cancelled by a gesture or lifecycle event.
        updateMode(); releaseAction();
        action.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        hint.announceForAccessibility(activity.getString(R.string.audio_recording_locked));
    }
    private void updateMode() {
        lockedControls.setVisibility(locked ? View.VISIBLE : View.GONE);
        wave.setVisibility(locked ? View.VISIBLE : View.GONE);
        hint.setVisibility(locked ? View.GONE : View.VISIBLE);
        if (locked) {
            lockedControls.setAlpha(0); lockedControls.setTranslationY(Ui.dp(activity, 8));
            lockedControls.animate().alpha(1).translationY(0).setDuration(180).start();
        }
        hint.setAlpha(1); hint.setText(locked ? R.string.audio_locked_cancel : R.string.audio_slide_hint);
        hint.setTextColor(locked ? 0xffff5c68 : activity.getColor(R.color.text_secondary));
        hint.setContentDescription(activity.getString(locked ? R.string.cancel : R.string.audio_slide_hint));
        action.setImageResource(locked ? R.drawable.ic_send : R.drawable.ic_microphone);
        restoreActionAppearance();
        action.setContentDescription(activity.getString(locked ? R.string.send : R.string.record_audio));
    }
    void cancel() { tracking = false; finish(false); }
    private long elapsed() {
        return started == 0 ? 0 : Math.max(0, (pausedAt == 0 ? SystemClock.elapsedRealtime() : pausedAt) - started - pausedTotal);
    }
    private void togglePause() {
        if (recorder == null || started == 0 || !locked) return;
        try {
            if (pausedAt == 0) {
                recorder.pause(); pausedAt = SystemClock.elapsedRealtime();
                recordingLine.setVisibility(View.GONE); preview.open(ChatAudio.file(activity, id), elapsed());
            } else {
                // Stop preview playback before opening the microphone again.
                preview.close(); recorder.resume(); pausedTotal += SystemClock.elapsedRealtime() - pausedAt; pausedAt = 0;
                recordingLine.setVisibility(View.VISIBLE);
            }
            int label = pausedAt == 0 ? R.string.audio_pause_recording : R.string.audio_resume_recording;
            pauseLabel.setText(label); ((View) pauseLabel.getParent()).setContentDescription(activity.getString(label));
            pauseIcon.setImageResource(pausedAt == 0 ? R.drawable.ic_audio_pause : R.drawable.ic_microphone);
            if (pulse != null) { if (pausedAt == 0) pulse.resume(); else pulse.pause(); }
            dot.setAlpha(pausedAt == 0 ? 1 : .35f);
        } catch (RuntimeException error) { finish(false); error(); }
    }
    private void finish(boolean shouldSend) {
        if (recorder == null) return;
        if (preview != null) preview.close();
        MediaRecorder current = recorder; recorder = null; handler.removeCallbacks(tick); handler.removeCallbacks(beginCapture);
        boolean valid = shouldSend && elapsed() >= 500;
        try { if (started != 0) current.stop(); } catch (RuntimeException error) { valid = false; } finally { current.release(); }
        started = 0;
        if (lockGuide != null) { lockGuide.dismiss(); lockGuide = null; }
        if (pulse != null) { pulse.cancel(); pulse = null; }
        if (panel != null) { input.removeView(panel); panel = null; }
        input.setKeepScreenOn(previousKeepScreenOn);
        for (int i = 0; i < input.getChildCount(); i++) input.getChildAt(i).setVisibility(View.VISIBLE);
        locked = false; releaseAction(); action.setImageResource(R.drawable.ic_microphone); action.setContentDescription(activity.getString(R.string.record_audio));
        java.io.File file = ChatAudio.file(activity, id);
        if (valid && file.length() > 7 && file.length() <= ChatMedia.MAX_BYTES) {
            SentMessageSound.recordingEnd(activity);
            ChatAudio.trim(file.getParentFile(), file); send.accept(id);
        } else {
            ChatAudio.delete(activity, id);
            android.widget.Toast.makeText(activity, shouldSend ? R.string.audio_hold_hint : R.string.audio_cancelled, android.widget.Toast.LENGTH_SHORT).show();
        }
    }
    private void resetAction() {
        if (action == null) return;
        clearActionAnimation(); restoreActionAppearance();
        action.setTranslationX(0); action.setTranslationY(0); action.setScaleX(1); action.setScaleY(1);
    }
    private void releaseAction() {
        if (action == null) return;
        clearActionAnimation(); restoreActionAppearance();
        action.animate().translationX(0).translationY(0).scaleX(1).scaleY(1).setDuration(150)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    private void clearActionAnimation() {
        action.animate().withEndAction(null).setListener(null);
        action.animate().cancel();
    }
    private void restoreActionAppearance() {
        action.setAlpha(1); action.setImageAlpha(255); action.setVisibility(View.VISIBLE);
        action.setImageTintList(android.content.res.ColorStateList.valueOf(activity.getColor(R.color.background)));
    }
    private void error() { android.widget.Toast.makeText(activity, R.string.audio_error, android.widget.Toast.LENGTH_LONG).show(); }
    @Override public void onPause(LifecycleOwner owner) { cancel(); resetAction(); }
    @Override public void onDestroy(LifecycleOwner owner) { cancel(); resetAction(); activity.getLifecycle().removeObserver(this); }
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
