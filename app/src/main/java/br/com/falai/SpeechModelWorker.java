package br.com.falai;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.zip.*;

/** Pinned, verified language model downloaded once; extracted only inside private app storage. */
public final class SpeechModelWorker extends Worker {
    private static final String SHA256 = "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7";
    public SpeechModelWorker(@NonNull Context context, @NonNull WorkerParameters params) { super(context, params); }
    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        if (Transcription.ready(context)) return Result.success();
        File root = new File(context.getFilesDir(), "speech"), zip = new File(root, "model.zip"), stage = new File(root, "install");
        try {
            if (!root.isDirectory() && !root.mkdirs()) throw new IOException();
            if (root.getUsableSpace() < 150L * 1024 * 1024) throw new IOException("space");
            clearStage(root, stage); stage.mkdirs();
            state("downloading", 0);
            HttpURLConnection connection = (HttpURLConnection) new URL("https://alphacephei.com/vosk/models/" + Transcription.MODEL + ".zip").openConnection();
            connection.setConnectTimeout(20000); connection.setReadTimeout(30000); connection.setInstanceFollowRedirects(false);
            MessageDigest digest = MessageDigest.getInstance("SHA-256"); long size = 0;
            try {
                if (connection.getResponseCode() != 200) throw new IOException("download");
                try (InputStream input = connection.getInputStream(); OutputStream output = new FileOutputStream(zip)) {
                    byte[] buffer = new byte[32768]; int count, previous = -1;
                    while ((count = input.read(buffer)) != -1) {
                        if (isStopped() || (size += count) > 40L * 1024 * 1024) throw new IOException("cancelled-or-too-large");
                        output.write(buffer, 0, count); digest.update(buffer, 0, count);
                        int percent = (int) Math.min(99, size * 100 / 32453112);
                        if (percent != previous) { previous = percent; state("downloading", percent); }
                    }
                }
            } finally { connection.disconnect(); }
            StringBuilder checksum = new StringBuilder(); for (byte value : digest.digest()) checksum.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            if (!SHA256.contentEquals(checksum)) throw new IOException("checksum");
            state("installing", 100);
            String prefix = stage.getCanonicalPath() + File.separator; long extracted = 0; int entries = 0;
            try (ZipInputStream input = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
                ZipEntry entry; byte[] buffer = new byte[32768];
                while ((entry = input.getNextEntry()) != null) {
                    if (isStopped() || ++entries > 5000) throw new IOException("invalid-model");
                    File target = new File(stage, entry.getName());
                    if (!target.getCanonicalPath().startsWith(prefix)) throw new IOException("invalid-path");
                    if (entry.isDirectory()) { target.mkdirs(); continue; }
                    if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs()) throw new IOException();
                    try (OutputStream output = new FileOutputStream(target)) { int count;
                        while ((count = input.read(buffer)) != -1) { if ((extracted += count) > 180L * 1024 * 1024) throw new IOException("invalid-size"); output.write(buffer, 0, count); }
                    }
                }
            }
            File model = new File(stage, Transcription.MODEL);
            try (org.vosk.Model verified = new org.vosk.Model(model.getAbsolutePath())) { }
            File installed = Transcription.model(context);
            if (installed.exists()) clearStage(root, installed);
            if (!model.renameTo(installed)) throw new IOException("install");
            if (!new File(installed, ".verified").createNewFile()) throw new IOException("marker");
            state("ready", 100); Transcription.reschedule(context); return Result.success();
        } catch (Exception | LinkageError error) {
            android.util.Log.w("SpeechModel", "Language model installation failed", error);
            Transcription.preferences(context).edit().putString("model_error", error instanceof LinkageError ? "native" : "space".equals(error.getMessage()) ? "space" : "download").apply();
            state("failed", 0); return Result.failure();
        }
        finally { zip.delete(); try { clearStage(root, stage); } catch (IOException ignored) { } }
    }
    private void state(String state, int progress) { Transcription.preferences(getApplicationContext()).edit().putString("model_state", state).putInt("model_progress", progress).apply(); }
    private static void clearStage(File root, File target) throws IOException {
        if (!target.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) throw new IOException("invalid-path");
        File[] children = target.listFiles(); if (children != null) for (File child : children) clearStage(root, child);
        if (target.exists() && !target.delete()) throw new IOException("cleanup");
    }
}
