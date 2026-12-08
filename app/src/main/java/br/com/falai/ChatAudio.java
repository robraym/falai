package br.com.falai;

import android.content.Context;
import java.io.*;

final class ChatAudio {
    private static final java.util.Map<String, com.google.android.gms.tasks.Task<Void>> transfers = new java.util.HashMap<>();
    private ChatAudio() { }
    static long recordedDuration(Context context, String id) {
        return context.getSharedPreferences("recorded_audio", Context.MODE_PRIVATE).getLong(id, 0);
    }
    static void rememberDuration(Context context, String id, long duration) {
        context.getSharedPreferences("recorded_audio", Context.MODE_PRIVATE).edit().putLong(id, duration).apply();
    }
    static synchronized com.google.android.gms.tasks.Task<Void> fetch(Context context, String chat, String id) {
        Context app = context.getApplicationContext(); String owner = Backend.uid(), key = owner + ":" + chat + ":" + id;
        if (transfers.containsKey(key)) return transfers.get(key);
        com.google.android.gms.tasks.Task<Void> task = file(app, id).isFile() ? com.google.android.gms.tasks.Tasks.forResult(null)
                : Backend.downloadChatMedia(chat, id).onSuccessTask(bytes -> com.google.android.gms.tasks.Tasks.call(ContactsRepository.IO, () -> {
                    if (!owner.equals(Backend.uid())) throw new java.io.IOException("account-changed"); save(app, id, bytes); return (Void) null;
                }));
        task = task.onSuccessTask(ignored -> {
            if (!owner.equals(Backend.uid())) return com.google.android.gms.tasks.Tasks.forException(new java.io.IOException("account-changed"));
            Transcription.received(app, owner, id);
            return Backend.call("deleteChatMedia", Backend.data("chatId", chat, "messageId", id)).continueWith(done -> (Void) null);
        });
        transfers.put(key, task); task.addOnCompleteListener(done -> { synchronized (ChatAudio.class) { transfers.remove(key); } }); return task;
    }
    static File file(Context context, String id) {
        if (id == null || !id.matches("[a-f0-9-]{36}")) throw new IllegalArgumentException("invalid-id");
        return new File(new File(context.getFilesDir(), "chat_audio"), id + ".aac");
    }
    static byte[] read(Context context, String id) throws Exception {
        File file = file(context, id);
        if (!file.isFile() || file.length() > ChatMedia.MAX_BYTES) throw new IOException("invalid-audio");
        try (InputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) != -1) { if (output.size() + count > ChatMedia.MAX_BYTES) throw new IOException("invalid-audio"); output.write(buffer, 0, count); }
            return output.toByteArray();
        }
    }
    static synchronized void save(Context context, String id, byte[] bytes) throws Exception {
        if (bytes.length < 7 || bytes.length > ChatMedia.MAX_BYTES || (bytes[0] & 255) != 255 || (bytes[1] & 246) != 240) throw new IOException("invalid-audio");
        File file = file(context, id), folder = file.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("storage-unavailable");
        File temp = new File(folder, id + ".part");
        try (FileOutputStream output = new FileOutputStream(temp)) { output.write(bytes); output.getFD().sync(); }
        if (!temp.renameTo(file)) { temp.delete(); throw new IOException("storage-unavailable"); }
        trim(folder, file);
    }
    static void delete(Context context, String id) { if (id != null && id.matches("[a-f0-9-]{36}")) {
        file(context, id).delete(); Transcription.remove(context, id);
        context.getSharedPreferences("recorded_audio", Context.MODE_PRIVATE).edit().remove(id).apply();
    } }
    static void trim(File folder, File keep) {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".aac")); if (files == null) return;
        long size = 0; for (File f : files) size += f.length();
        java.util.Arrays.sort(files, java.util.Comparator.comparingLong(File::lastModified));
        for (File f : files) { if (size <= 30L * 1024 * 1024) break; long bytes = f.length(); if (!f.equals(keep) && f.delete()) { size -= bytes; Transcription.remove(FalaiApplication.instance, f.getName().replace(".aac", "")); } }
    }
}
