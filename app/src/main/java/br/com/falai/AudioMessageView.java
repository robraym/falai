package br.com.falai;

import android.content.Context;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.widget.*;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;

final class AudioMessageView extends LinearLayout {
    private static AudioMessageView playing;
    static void stopAll() { if (playing != null) playing.stop(); }
    private final String chat, id, owner;
    private final boolean mine;
    private final long duration;
    private final ImageButton button;
    private final TextView label;
    private final ProgressBar spinner;
    private final AudioWaveformView progress;
    private MediaPlayer player;
    private boolean loading, wantPlay, prepared;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() {
        if (player == null) return;
        try { progress.setProgress(player.getCurrentPosition()); label.setText(time(player.getCurrentPosition())); }
        catch (IllegalStateException ignored) { return; }
        handler.postDelayed(this, 300);
    }};
    AudioMessageView(Context context, String chat, String id, boolean mine, long duration, String senderId, String senderName, String sentTime, int receiptStatus) {
        super(context); this.chat = chat; this.id = id; this.mine = mine; this.duration = duration; owner = Backend.uid();
        setGravity(Gravity.CENTER_VERTICAL);
        button = new ImageButton(context); button.setImageResource(R.drawable.ic_audio_play);
        button.setImageTintList(android.content.res.ColorStateList.valueOf(context.getColor(R.color.text_secondary)));
        button.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Appearance.ripple(context)), null, Ui.shape(context, R.color.card, 24)));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER); button.setPadding(Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8));
        button.setContentDescription(context.getString(R.string.audio_play));
        FrameLayout control = new FrameLayout(context);
        control.addView(button, new FrameLayout.LayoutParams(-1, -1));
        spinner = new ProgressBar(context); spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Appearance.primary(context)));
        spinner.setVisibility(GONE); control.addView(spinner, new FrameLayout.LayoutParams(Ui.dp(context, 24), Ui.dp(context, 24), Gravity.CENTER));
        addView(control, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48)));
        LinearLayout column = Ui.column(context); progress = new AudioWaveformView(context); progress.setMax((int) duration); progress.setEnabled(false); column.addView(progress, new LayoutParams(-1, Ui.dp(context, 24)));
        LinearLayout footer = Ui.row(context); footer.setGravity(Gravity.BOTTOM);
        label = Ui.text(context, time(duration), 11, false); label.setSingleLine(true); label.setIncludeFontPadding(false); label.setLineSpacing(0, 1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        footer.addView(label, new LayoutParams(0, -2, 1));
        android.text.SpannableString metadata = new android.text.SpannableString("\u200B\uFFFC");
        metadata.setSpan(new MessageMetaSpan(context, sentTime, receiptStatus), 1, 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView sent = Ui.text(context, metadata, 11, false); sent.setIncludeFontPadding(false); sent.setLineSpacing(0, 1);
        sent.setContentDescription(sentTime + (receiptStatus == 0 ? "" : " " + context.getString(receiptStatus == 3 ? R.string.message_read : receiptStatus == 2 ? R.string.message_delivered : R.string.message_sent)));
        footer.addView(sent, new LayoutParams(-2, -2));
        column.addView(footer, new LayoutParams(-1, -2)); addView(column, new LayoutParams(0, -2, 1));
        FrameLayout portrait = new FrameLayout(context);
        AvatarView avatar = new AvatarView(context); avatar.load(senderId, senderName); avatar.setContentDescription(senderName);
        portrait.addView(avatar, new FrameLayout.LayoutParams(Ui.dp(context, 36), Ui.dp(context, 36), Gravity.CENTER));
        ImageView microphone = new ImageView(context); microphone.setImageResource(R.drawable.ic_microphone);
        microphone.setImageTintList(android.content.res.ColorStateList.valueOf(Appearance.primary(context)));
        microphone.setBackground(Ui.shape(context, R.color.card, 10)); microphone.setPadding(Ui.dp(context, 2), Ui.dp(context, 2), Ui.dp(context, 2), Ui.dp(context, 2));
        microphone.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        portrait.addView(microphone, new FrameLayout.LayoutParams(Ui.dp(context, 18), Ui.dp(context, 20), Gravity.BOTTOM | Gravity.END));
        LayoutParams portraitParams = new LayoutParams(Ui.dp(context, 46), Ui.dp(context, 48));
        if (mine) { portraitParams.setMarginEnd(Ui.dp(context, 4)); addView(portrait, 0, portraitParams); }
        else { portraitParams.setMarginStart(Ui.dp(context, 4)); addView(portrait, portraitParams); }
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) { if (user && player != null) player.seekTo(value); }
            public void onStartTrackingTouch(SeekBar bar) { } public void onStopTrackingTouch(SeekBar bar) { }
        });
        button.setOnClickListener(v -> {
            if (player != null && prepared) {
                if (player.isPlaying()) { player.pause(); handler.removeCallbacks(tick); setPlaying(false); }
                else { player.start(); setPlaying(true); handler.post(tick); }
            } else if (player == null) { wantPlay = true; load(); }
        });
    }
    static String time(long ms) { long seconds = Math.max(0, ms / 1000); return String.format(java.util.Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60); }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); load(); }
    private void load() {
        if (loading || !owner.equals(Backend.uid())) return;
        if (ChatAudio.file(getContext(), id).isFile()) { progress.load(ChatAudio.file(getContext(), id), duration); if (wantPlay) play(); return; }
        if (mine) { if (wantPlay) error(); return; }
        loading = true; showBusy(true);
        ChatAudio.fetch(getContext(), chat, id).addOnCompleteListener(task -> {
            loading = false; if (!isAttachedToWindow() || !owner.equals(Backend.uid())) return;
            showBusy(false); setPlaying(false);
            if (task.isSuccessful()) { progress.load(ChatAudio.file(getContext(), id), duration); if (!mine) Transcription.schedule(getContext(), owner, id); if (wantPlay) play(); }
            else { label.setText(R.string.audio_unavailable); if (wantPlay) error(); }
        });
    }
    private void play() {
        if (playing != null) playing.stop(); playing = this; wantPlay = false;
        try {
            prepared = false; showBusy(true);
            player = new MediaPlayer();
            player.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(ChatAudio.file(getContext(), id).getAbsolutePath());
            player.setOnPreparedListener(p -> { prepared = true; showBusy(false); progress.setMax(p.getDuration()); progress.setEnabled(true); p.start(); setPlaying(true); handler.post(tick); });
            player.setOnCompletionListener(p -> stop()); player.setOnErrorListener((p, what, extra) -> { stop(); error(); return true; }); player.prepareAsync();
        } catch (Exception error) { stop(); error(); }
    }
    private void stop() {
        handler.removeCallbacks(tick); if (player != null) { player.release(); player = null; }
        if (playing == this) playing = null; wantPlay = false; prepared = false; showBusy(false); setPlaying(false); progress.setEnabled(false); progress.setProgress(0); label.setText(time(duration));
    }
    private void setPlaying(boolean value) {
        button.setImageResource(value ? R.drawable.ic_audio_pause : R.drawable.ic_audio_play);
        button.setContentDescription(getContext().getString(value ? R.string.audio_pause : R.string.audio_play));
    }
    private void showBusy(boolean value) {
        spinner.setVisibility(value ? VISIBLE : GONE); button.setImageAlpha(value ? 0 : 255); button.setEnabled(!value);
        if (value) button.setContentDescription(getContext().getString(R.string.audio_loading));
    }
    private void error() { Toast.makeText(getContext(), R.string.audio_error, Toast.LENGTH_LONG).show(); }
    @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); if (visibility != VISIBLE && button != null) stop(); }
}
