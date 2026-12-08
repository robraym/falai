package br.com.falai;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import java.util.UUID;

/** Keeps the draft and idempotency identifier across Activity recreation. */
public final class ChatViewModel extends AndroidViewModel {
    final MutableLiveData<Integer> changes = new MutableLiveData<>(0);
    String chatId, draft = "", pendingId, pendingText, pendingKind;
    android.os.Bundle reply;
    boolean busy, failed;
    boolean nudgeBusy;
    String nudgeId;
    int nudgeNotice, sendError;
    java.util.function.Consumer<String> onNewOutgoing;
    private String owner;
    public ChatViewModel(@NonNull Application application) { super(application); }
    void init(String chatId) { if (this.chatId == null) { this.chatId = chatId; owner = Backend.uid();
        ChatDrafts.Draft saved = ChatDrafts.read(getApplication(), owner, chatId);
        if (saved != null) { draft = saved.text; reply = saved.reply; }
        if (!owner.isEmpty() && !OutgoingQueue.items(getApplication(), owner, chatId).isEmpty()) OutgoingQueue.schedule(getApplication(), owner, chatId);
    } }
    void saveDraft() { ChatDrafts.save(getApplication(), owner, chatId, draft, reply); }
    void setDraft(String text) { draft = text; saveDraft(); }
    void changed() { saveDraft(); changes.setValue(changes.getValue() + 1); }
    void sendText() {
        if (busy || pendingId != null) return;
        java.util.regex.Matcher gifs = java.util.regex.Pattern.compile("\\[GIF:[a-z_]+\\]").matcher(draft);
        java.util.List<String> parts = new java.util.ArrayList<>(); int cursor = 0;
        while (gifs.find()) {
            if (GifCatalog.index(gifs.group()) < 0) continue;
            String text = draft.substring(cursor, gifs.start()).trim(); if (!text.isEmpty()) parts.add(text);
            parts.add(gifs.group()); cursor = gifs.end();
        }
        if (cursor > 0) {
            String tail = draft.substring(cursor).trim(); if (!tail.isEmpty()) parts.add(tail);
            // Each selected GIF remains a standalone animated message, never a literal identifier.
            for (int i = 0; i < parts.size(); i++) {
                String id = UUID.randomUUID().toString();
                if (onNewOutgoing != null) onNewOutgoing.accept(id);
                String replyId = i == 0 && reply != null ? reply.getString("id") : null;
                if (!OutgoingQueue.add(getApplication(), owner, chatId, id, parts.get(i), null, replyId)) {
                    draft = String.join(" ", parts.subList(i, parts.size())); sendError = R.string.error_send; changed(); return;
                }
            }
            draft = ""; reply = null; sendError = 0; changed(); return;
        }
        pendingId = UUID.randomUUID().toString(); pendingText = draft.trim(); sendError = 0;
        if (onNewOutgoing != null) onNewOutgoing.accept(pendingId);
        send();
    }
    void retry() { if (!busy && pendingId != null) send(); }
    void sendGif(String value) {
        if (busy || pendingId != null || GifCatalog.index(value) < 0) return;
        pendingId = UUID.randomUUID().toString(); pendingText = value; sendError = 0;
        if (onNewOutgoing != null) onNewOutgoing.accept(pendingId);
        send();
    }
    void sendPhoto(String messageId) {
        if (busy || pendingId != null || messageId == null || !messageId.matches("[a-f0-9-]{36}")) return;
        pendingId = messageId; pendingKind = "image"; pendingText = "📷 Foto"; sendError = 0;
        if (onNewOutgoing != null) onNewOutgoing.accept(pendingId);
        send();
    }
    void preparePhoto(android.net.Uri uri) {
        if (busy || pendingId != null || uri == null) return;
        pendingId = UUID.randomUUID().toString(); pendingKind = "image"; pendingText = "📷 Foto";
        String id = pendingId; busy = true; failed = false; sendError = 0; changed();
        com.google.android.gms.tasks.Tasks.call(ContactsRepository.IO, () -> ChatMedia.prepare(getApplication(), uri, id))
                .addOnCompleteListener(task -> {
                    busy = false;
                    if (task.isSuccessful()) {
                        if (onNewOutgoing != null) onNewOutgoing.accept(pendingId);
                        send();
                    } else {
                        pendingId = null; pendingKind = null; pendingText = null; failed = false;
                        nudgeNotice = R.string.photo_prepare_error; changed();
                    }
                });
    }
    void sendAudio(String id) {
        if (busy || pendingId != null) return;
        pendingId = id; pendingKind = "audio"; pendingText = "🎤 Áudio"; sendError = 0;
        if (onNewOutgoing != null) onNewOutgoing.accept(id);
        send();
    }
    private void send() {
        if (!owner.equals(Backend.uid())) { failed = true; changed(); return; }
        String replyId = reply == null ? null : reply.getString("id");
        if (!OutgoingQueue.add(getApplication(), owner, chatId, pendingId, pendingText, pendingKind, replyId)) {
            failed = true; sendError = R.string.error_send; changed(); return;
        }
        if (pendingKind == null && java.util.Objects.equals(pendingText, draft.trim())) draft = "";
        reply = null;
        clearPending(false);
        /* The worker sends the persisted message when connectivity is available. */
    }
    private void sendDirectLegacy() {
        busy = true; failed = false; changed();
        final String messageId = pendingId, text = pendingText, kind = pendingKind;
        final android.os.Bundle replyTo = reply == null ? null : new android.os.Bundle(reply);
        java.util.Map<String, Object> data = Backend.data("chatId", chatId, "messageId", messageId);
        boolean media = "image".equals(kind) || "audio".equals(kind);
        if (media) { data.put("kind", kind); data.put("mediaId", messageId); }
        else data.put("text", text);
        if (replyTo != null) data.put("replyToId", replyTo.getString("id"));
        com.google.android.gms.tasks.Task<?> sendTask = media
                ? com.google.android.gms.tasks.Tasks.call(ContactsRepository.IO, () -> "audio".equals(kind) ? ChatAudio.read(getApplication(), messageId) : ChatMedia.read(getApplication(), messageId))
                    .onSuccessTask(bytes -> Backend.uploadChatMedia(chatId, messageId, bytes, "audio".equals(kind) ? "audio/aac" : "image/jpeg"))
                    .onSuccessTask(ignored -> Backend.call("sendMessage", data))
                : Backend.call("sendMessage", data);
        sendTask
                .addOnCompleteListener(task -> {
                    busy = false;
                    if (task.isSuccessful()) {
                        if (owner.equals(Backend.uid())) SentMessageSound.play(getApplication(), chatId);
                        if (!media && GifCatalog.index(text) < 0) draft = "";
                        reply = null; clearPending(false);
                    }
                    else {
                        failed = true; Exception error = task.getException();
                        sendError = media && error instanceof Backend.ApiException
                                && "resource-exhausted".equals(((Backend.ApiException) error).code)
                                ? ("audio".equals(kind) ? R.string.audio_daily_limit : R.string.photo_daily_limit) : R.string.error_send;
                        changed();
                    }
                });
    }
    void discard() {
        if (busy) return;
        clearPending(true);
    }
    private void clearPending(boolean deletePhoto) {
        if (deletePhoto && "image".equals(pendingKind)) ChatMedia.delete(getApplication(), pendingId);
        if (deletePhoto && "audio".equals(pendingKind)) ChatAudio.delete(getApplication(), pendingId);
        pendingId = null; pendingText = null; pendingKind = null; failed = false; sendError = 0; changed();
    }
    void sendNudge() {
        if (nudgeBusy || !owner.equals(Backend.uid())) return;
        if (nudgeId == null) nudgeId = UUID.randomUUID().toString();
        nudgeBusy = true; changed();
        Backend.call("sendNudge", Backend.data("chatId", chatId, "messageId", nudgeId)).addOnCompleteListener(task -> {
            nudgeBusy = false;
            if (task.isSuccessful()) { nudgeId = null; nudgeNotice = R.string.nudge_sent; }
            else {
                Exception error = task.getException();
                boolean limited = error instanceof Backend.ApiException && ("nudge-cooldown".equals(((Backend.ApiException) error).code) || "resource-exhausted".equals(((Backend.ApiException) error).code));
                nudgeNotice = limited ? R.string.nudge_wait : R.string.nudge_error;
            }
            changed();
        });
    }
}
