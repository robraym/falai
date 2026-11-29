package br.com.falai;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.view.View;
import android.widget.*;
import java.io.*;

/** Private preview of a paused recording; never stops or replaces the original recording. */
final class RecordingPreview extends LinearLayout {
    private final ImageButton play;
    private final AudioWaveformView position;
    private final TextView duration;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private MediaPlayer player;
    private File snapshot;
    private int generation;
    private long total;
    private boolean prepared;
    private final Runnable tick = new Runnable() { public void run() {
        if (player == null || !prepared) return;
        try {
            position.setProgress(player.getCurrentPosition());
            if (player.isPlaying()) handler.postDelayed(this, 80);
        } catch (RuntimeException error) { fail(); }
    }};

    RecordingPreview(Context context) {
        super(context); setGravity(android.view.Gravity.CENTER_VERTICAL);
        play = Ui.icon(context, R.drawable.ic_audio_play, R.string.audio_play, v -> toggle());
        play.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        addView(play, new LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44)));
        position = new AudioWaveformView(context);
        addView(position, new LayoutParams(0, Ui.dp(context, 36), 1));
        duration = Ui.text(context, "0:00", 12, false);
        duration.setTextColor(context.getColor(R.color.text_primary));
        duration.setPadding(Ui.dp(context, 8), 0, 0, 0); addView(duration);
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user && prepared && player != null) {
                    try { player.seekTo(value); } catch (RuntimeException error) { fail(); }
                }
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        setVisibility(GONE);
    }

    void open(File recording, long elapsed) {
        close(); setVisibility(VISIBLE); total = elapsed;
        duration.setText(AudioMessageView.time(total)); position.setMax((int) Math.max(1, total));
        position.setProgress(0); position.setEnabled(false); play.setEnabled(false); play.setImageAlpha(100);
        final int request = generation;
        File cache = getContext().getCacheDir();
        com.google.android.gms.tasks.Tasks.call(ContactsRepository.IO, () -> {
            File copy = File.createTempFile("recording_preview_", ".aac", cache);
            try (InputStream input = new FileInputStream(recording); OutputStream output = new FileOutputStream(copy)) {
                byte[] buffer = new byte[8192]; int read, bytes = 0;
                while ((read = input.read(buffer)) != -1) {
                    bytes += read; if (bytes > ChatMedia.MAX_BYTES) throw new IOException("size");
                    output.write(buffer, 0, read);
                }
                if (bytes <= 7) throw new IOException("empty");
                return copy;
            } catch (Exception error) { copy.delete(); throw error; }
        }).addOnCompleteListener(task -> {
            if (request != generation || !isAttachedToWindow()) {
                if (task.isSuccessful()) task.getResult().delete();
                return;
            }
            if (!task.isSuccessful()) { fail(); return; }
            snapshot = task.getResult();
            try {
                MediaPlayer next = new MediaPlayer(); player = next;
                next.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                next.setDataSource(snapshot.getAbsolutePath());
                next.setOnPreparedListener(p -> {
                    if (p != player) return;
                    prepared = true; position.setEnabled(true); play.setEnabled(true); play.setImageAlpha(255);
                    position.load(snapshot, total);
                });
                next.setOnCompletionListener(p -> {
                    handler.removeCallbacks(tick); setPlaying(false); position.setProgress(0);
                });
                next.setOnErrorListener((p, what, extra) -> { if (p == player) fail(); return true; });
                next.prepareAsync();
            } catch (Exception error) { fail(); }
        });
    }

    private void toggle() {
        if (player == null || !prepared) return;
        try {
            if (player.isPlaying()) { player.pause(); handler.removeCallbacks(tick); setPlaying(false); }
            else { AudioMessageView.stopAll(); player.start(); setPlaying(true); handler.post(tick); }
        } catch (RuntimeException error) { fail(); }
    }

    private void setPlaying(boolean value) {
        play.setImageResource(value ? R.drawable.ic_audio_pause : R.drawable.ic_audio_play);
        play.setContentDescription(getContext().getString(value ? R.string.audio_pause : R.string.audio_play));
    }

    void close() {
        generation++; handler.removeCallbacks(tick); prepared = false;
        if (player != null) { player.release(); player = null; }
        if (snapshot != null) { snapshot.delete(); snapshot = null; }
        setPlaying(false); position.setEnabled(false); setVisibility(GONE);
    }

    private void fail() {
        close();
        Toast.makeText(getContext(), R.string.audio_preview_error, Toast.LENGTH_SHORT).show();
    }

    @Override protected void onDetachedFromWindow() { close(); super.onDetachedFromWindow(); }
}
