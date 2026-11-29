package br.com.falai;

import android.content.Context;
import android.media.*;
import androidx.annotation.NonNull;
import androidx.work.*;
import java.nio.*;
import org.vosk.Model;
import org.vosk.Recognizer;

/** Serial offline recognition with bounded decode time; no audio or text network requests. */
public final class AudioTranscriptionWorker extends Worker {
    private static final Object ENGINE = new Object();
    public AudioTranscriptionWorker(@NonNull Context context, @NonNull WorkerParameters params) { super(context, params); }
    @NonNull @Override public Result doWork() {
        synchronized (ENGINE) {
            Context context = getApplicationContext(); String owner = getInputData().getString("owner"), id = getInputData().getString("id");
            if (owner == null || id == null || !allowed(owner) || !Transcription.ready(context) || !ChatAudio.file(context, id).isFile()) return Result.success();
            if (Transcription.preferences(context).contains(Transcription.key(owner, id))) return Result.success();
            try (Model model = new Model(Transcription.model(context).getAbsolutePath()); Recognizer recognizer = new Recognizer(model, 16000)) {
                org.vosk.LibVosk.setLogLevel(org.vosk.LogLevel.WARNINGS);
                String text = decode(context, id, owner, recognizer);
                if (allowed(owner) && ChatAudio.file(context, id).isFile()) Transcription.preferences(context).edit()
                        .putString(Transcription.key(owner, id), text).remove("state_" + owner + "_" + id).apply();
                return Result.success();
            } catch (Exception | LinkageError error) {
                if (allowed(owner)) Transcription.preferences(context).edit().putString("state_" + owner + "_" + id, "failed").apply();
                return Result.failure();
            }
        }
    }
    private boolean allowed(String owner) { return !isStopped() && Backend.ready() && owner.equals(Backend.uid()) && Transcription.enabled(getApplicationContext(), owner); }
    private String decode(Context context, String id, String owner, Recognizer recognizer) throws Exception {
        MediaExtractor extractor = new MediaExtractor(); MediaCodec codec = null;
        StringBuilder text = new StringBuilder();
        try {
            extractor.setDataSource(ChatAudio.file(context, id).getAbsolutePath());
            int track = -1; for (int i = 0; i < extractor.getTrackCount(); i++) if (extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("audio/")) { track = i; break; }
            if (track < 0) throw new java.io.IOException("missing-audio");
            extractor.selectTrack(track); MediaFormat format = extractor.getTrackFormat(track);
            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)); codec.configure(format, null, null, 0); codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo(); boolean inputDone = false, done = false;
            long deadline = android.os.SystemClock.elapsedRealtime() + 180000, frames = 0;
            double nextOutput = 0; float previous = 0;
            byte[] pcm = new byte[4096]; int used = 0;
            while (!done) {
                if (!allowed(owner) || !ChatAudio.file(context, id).isFile() || android.os.SystemClock.elapsedRealtime() >= deadline) throw new java.io.IOException("cancelled");
                if (!inputDone) {
                    int input = codec.dequeueInputBuffer(5000);
                    if (input >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(input); buffer.clear(); int count = extractor.readSampleData(buffer, 0);
                        if (count < 0) { codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true; }
                        else { codec.queueInputBuffer(input, 0, count, extractor.getSampleTime(), 0); extractor.advance(); }
                    }
                }
                int output = codec.dequeueOutputBuffer(info, 5000);
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat decoded = codec.getOutputFormat(); rate = decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (decoded.containsKey(MediaFormat.KEY_PCM_ENCODING) && decoded.getInteger(MediaFormat.KEY_PCM_ENCODING) != android.media.AudioFormat.ENCODING_PCM_16BIT) throw new java.io.IOException("unsupported-pcm");
                    if (rate < 8000 || rate > 96000 || channels < 1 || channels > 2) throw new java.io.IOException("invalid-pcm");
                } else if (output >= 0) {
                    ByteBuffer buffer = codec.getOutputBuffer(output);
                    if (buffer != null) {
                        buffer.position(info.offset); buffer.limit(info.offset + info.size); buffer.order(ByteOrder.LITTLE_ENDIAN);
                        while (buffer.remaining() >= channels * 2) {
                            float value = 0; for (int i = 0; i < channels; i++) value += buffer.getShort(); value /= channels;
                            while (nextOutput <= frames) {
                                float fraction = frames == 0 ? 1 : (float) (nextOutput - (frames - 1));
                                short sample = (short) (previous + (value - previous) * fraction);
                                pcm[used++] = (byte) sample; pcm[used++] = (byte) (sample >> 8);
                                if (used == pcm.length) { if (recognizer.acceptWaveForm(pcm, used)) append(text, recognizer.getResult()); used = 0; }
                                nextOutput += rate / 16000.0;
                            }
                            previous = value; frames++;
                            if (frames > rate * 121L) throw new java.io.IOException("audio-too-long");
                        }
                    }
                    done = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0; codec.releaseOutputBuffer(output, false);
                }
            }
            if (used > 0 && recognizer.acceptWaveForm(pcm, used)) append(text, recognizer.getResult());
            append(text, recognizer.getFinalResult()); return text.toString().trim();
        } finally { if (codec != null) { try { codec.stop(); } catch (RuntimeException ignored) { } codec.release(); } extractor.release(); }
    }
    private static void append(StringBuilder target, String json) throws Exception {
        String part = new org.json.JSONObject(json).optString("text", "").trim();
        if (!part.isEmpty() && target.length() < 16000) { if (target.length() > 0) target.append(' '); target.append(part); }
    }
}
