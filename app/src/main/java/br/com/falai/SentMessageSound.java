package br.com.falai;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;

/** Short, preloaded feedback for successful sends in the visible conversation. */
final class SentMessageSound {
    private static SoundPool pool;
    private static String visibleChat;
    private static int sound, recordingStart, recordingEnd;
    private static final java.util.Set<Integer> ready = new java.util.HashSet<>();
    private static final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static long sendAfter;

    static void resume(Context context, String chatId) {
        pause();
        visibleChat = chatId;
        try {
            SoundPool next = new SoundPool.Builder().setMaxStreams(2)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            pool = next;
            next.setOnLoadCompleteListener((loaded, id, status) -> {
                if (pool == loaded && status == 0) ready.add(id);
            });
            sound = next.load(context.getApplicationContext(), R.raw.message_sent, 1);
            recordingStart = next.load(context.getApplicationContext(), R.raw.recording_start, 1);
            recordingEnd = next.load(context.getApplicationContext(), R.raw.recording_end, 1);
        } catch (RuntimeException ignored) { pause(); }
    }

    static void play(Context context, String chatId) {
        if (chatId == null || !chatId.equals(visibleChat)) return;
        long delay = sendAfter - android.os.SystemClock.uptimeMillis();
        if (delay > 0) {
            SoundPool expected = pool;
            Context app = context.getApplicationContext();
            handler.postDelayed(() -> {
                if (pool == expected && chatId.equals(visibleChat)) playCue(app, sound);
            }, delay);
        } else playCue(context, sound);
    }

    static void recordingStart(Context context) { playCue(context, recordingStart); }
    static void recordingEnd(Context context) {
        playCue(context, recordingEnd);
        // Keep release feedback separate from a fast successful-send response.
        sendAfter = android.os.SystemClock.uptimeMillis() + 270;
    }

    private static void playCue(Context context, int cue) {
        if (pool == null || !ready.contains(cue)) return;
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        float volume = MessageSounds.volume(context);
        try { pool.play(cue, volume, volume, 1, 0, 1f); }
        catch (RuntimeException ignored) { }
    }

    static void pause() {
        handler.removeCallbacksAndMessages(null);
        sendAfter = 0;
        ready.clear();
        visibleChat = null;
        sound = recordingStart = recordingEnd = 0;
        if (pool != null) { pool.release(); pool = null; }
    }

    private SentMessageSound() { }
}
