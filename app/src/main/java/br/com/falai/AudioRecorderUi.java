package br.com.falai;

import android.media.MediaRecorder;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.lifecycle.*;

/** Tap-to-record panel with pause, preview, discard and explicit send. */
final class AudioRecorderUi implements DefaultLifecycleObserver {
    private final ChatActivity activity;
    private final java.util.function.Consumer<String> send;
    private MediaRecorder recorder;
    private String id;
    private long started;
    private long pausedAt, pausedTotal;
    private boolean locked;
    private LinearLayout composerRow;
    private android.graphics.drawable.Drawable composerBackground;
    private android.view.ViewGroup.LayoutParams actionParams;
    private int actionIndex;
    private boolean previousKeepScreenOn;
    private LinearLayout input, panel;
    private ImageButton action;
    private TextView timer;
    private LinearLayout lockedControls;
    private LinearLayout recordingLine;
    private RecordingPreview preview;
    private TextView pauseLabel;
    private ImageView pauseIcon;
    private VoiceWaveView wave;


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
        if (pausedAt == 0 && started != 0) try { wave.sample(recorder.getMaxAmplitude() / 32768f); } catch (RuntimeException ignored) { }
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
    // A tap starts hands-free recording; a second tap on Send finishes it.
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
        composerRow = (LinearLayout) input.getParent();
        previousKeepScreenOn = composerRow.getKeepScreenOn(); composerRow.setKeepScreenOn(true);
        composerBackground = composerRow.getBackground();
        actionParams = action.getLayoutParams(); actionIndex = composerRow.indexOfChild(action);
        composerRow.removeView(action); input.setVisibility(View.GONE);
        composerRow.setBackgroundColor(activity.getColor(R.color.recording_surface));
        panel = Ui.column(activity);
        panel.setPadding(Ui.dp(activity, 4), Ui.dp(activity, 4), Ui.dp(activity, 4), Ui.dp(activity, 4));
        LinearLayout top = Ui.row(activity); recordingLine = top;
        timer = Ui.text(activity, "0:00", 14, false);
        timer.setTextColor(activity.getColor(R.color.text_primary));
        top.addView(timer, new LinearLayout.LayoutParams(0, Ui.dp(activity, 40), 1));
        timer.setGravity(Gravity.CENTER_VERTICAL);
        wave = new VoiceWaveView(activity);
        top.addView(wave, new LinearLayout.LayoutParams(Ui.dp(activity, 120), Ui.dp(activity, 32)));
        panel.addView(top, new LinearLayout.LayoutParams(-1, -2));
        preview = new RecordingPreview(activity); panel.addView(preview, new LinearLayout.LayoutParams(-1, -2));
        lockedControls = Ui.row(activity); lockedControls.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton discard = Ui.icon(activity, R.drawable.ic_recording_delete, R.string.cancel, v -> finish(false));
        android.graphics.drawable.GradientDrawable deleteSurface = new android.graphics.drawable.GradientDrawable();
        deleteSurface.setColor(0x18F45272); deleteSurface.setCornerRadius(Ui.dp(activity, 24));
        discard.setBackground(new android.graphics.drawable.InsetDrawable(deleteSurface, Ui.dp(activity, 6)));
        discard.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFF45272));
        lockedControls.addView(discard, new LinearLayout.LayoutParams(Ui.dp(activity, 48), Ui.dp(activity, 48)));
        LinearLayout pause = Ui.row(activity); pause.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable pauseSurface = new android.graphics.drawable.GradientDrawable();
        pauseSurface.setColor(activity.getColor(R.color.recording_pause_surface)); pauseSurface.setCornerRadius(Ui.dp(activity, 24));
        pause.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Appearance.ripple(activity)), pauseSurface, null));
        pause.setFocusable(true); pause.setOnClickListener(v -> togglePause());
        pauseIcon = new ImageView(activity); pauseIcon.setImageResource(R.drawable.ic_audio_pause);
        pauseIcon.setImageTintList(android.content.res.ColorStateList.valueOf(activity.getColor(R.color.text_primary)));
        pause.addView(pauseIcon, new LinearLayout.LayoutParams(Ui.dp(activity, 18), Ui.dp(activity, 18)));
        pauseLabel = Ui.text(activity, activity.getString(R.string.audio_pause_recording), 14, false);
        pauseLabel.setTextColor(activity.getColor(R.color.text_primary)); pauseLabel.setPadding(Ui.dp(activity, 6), 0, 0, 0);
        pause.addView(pauseLabel); pause.setContentDescription(activity.getString(R.string.audio_pause_recording));
        LinearLayout.LayoutParams pauseParams = new LinearLayout.LayoutParams(0, Ui.dp(activity, 44), 1);
        pauseParams.setMargins(Ui.dp(activity, 6), 0, Ui.dp(activity, 12), 0);
        lockedControls.addView(pause, pauseParams);
        lockedControls.addView(action, new LinearLayout.LayoutParams(Ui.dp(activity, 48), Ui.dp(activity, 48)));
        panel.addView(lockedControls, new LinearLayout.LayoutParams(-1, -2));
        composerRow.addView(panel, new LinearLayout.LayoutParams(0, -2, 1));
        resetAction(); action.setImageResource(R.drawable.ic_send);
        action.setContentDescription(activity.getString(R.string.send));
    }
    void cancel() { finish(false); }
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

        } catch (RuntimeException error) { finish(false); error(); }
    }
    private void finish(boolean shouldSend) {
        if (recorder == null) return;
        if (preview != null) preview.close();
        MediaRecorder current = recorder; recorder = null; handler.removeCallbacks(tick); handler.removeCallbacks(beginCapture);
        long duration = elapsed();
        boolean valid = shouldSend && duration >= 500;
        try { if (started != 0) current.stop(); } catch (RuntimeException error) { valid = false; } finally { current.release(); }
        started = 0;
        if (panel != null) {
            if (action.getParent() instanceof ViewGroup) ((ViewGroup) action.getParent()).removeView(action);
            composerRow.removeView(panel); panel = null;
            composerRow.addView(action, Math.min(actionIndex, composerRow.getChildCount()), actionParams);
            composerRow.setBackground(composerBackground); input.setVisibility(View.VISIBLE);
            composerRow.setKeepScreenOn(previousKeepScreenOn);
        }
        locked = false; resetAction(); action.setImageResource(R.drawable.ic_microphone); action.setContentDescription(activity.getString(R.string.record_audio));
        java.io.File file = ChatAudio.file(activity, id);
        if (valid && file.length() > 7 && file.length() <= ChatMedia.MAX_BYTES) {
            ChatAudio.rememberDuration(activity, id, duration);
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
        VoiceWaveView(android.content.Context context) { super(context); paint.setColor(context.getColor(R.color.text_secondary)); paint.setStrokeCap(android.graphics.Paint.Cap.ROUND); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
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
