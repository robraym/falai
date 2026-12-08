package br.com.falai;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Resolves only summaries whose latest message is hidden from the current participant. */
final class ChatPreviewResolver {
    static final class Result {
        final DocumentSnapshot message;
        Result(DocumentSnapshot message) { this.message = message; }
    }
    private final Map<String, Result> cache;
    private final Map<String, Request> requests = new HashMap<>();
    private final Runnable changed;
    private final String owner;
    private boolean closed;

    ChatPreviewResolver(String owner, Map<String, Result> cache, Runnable changed) {
        this.owner = owner; this.cache = cache; this.changed = changed;
    }

    Result resolve(DocumentSnapshot chat, Timestamp cutoff, long localCutoff) {
        String key = chat.getId() + ":" + chat.getString("lastMessageId") + ":" + chat.getTimestamp("updatedAt") + ":" + cutoff + ":" + localCutoff;
        Request previous = requests.get(chat.getId());
        if (previous == null || !previous.key.equals(key)) {
            if (previous != null) previous.close();
            cache.keySet().removeIf(cached -> cached.startsWith(chat.getId() + ":") && !cached.equals(key));
            Request request = new Request(chat.getId(), key, cutoff, localCutoff);
            requests.put(chat.getId(), request);
            request.listen(null, 0);
        }
        return cache.get(key);
    }

    void retain(java.util.Set<String> needed) {
        requests.entrySet().removeIf(entry -> {
            if (needed.contains(entry.getKey())) return false;
            entry.getValue().close(); return true;
        });
    }
    void close() { closed = true; for (Request request : requests.values()) request.close(); requests.clear(); }

    static boolean visible(Map<String, Object> message, String owner, Timestamp cutoff, long localCutoff, long now) {
        if (message == null) return false;
        Object hidden = message.get("hiddenFor");
        Timestamp created = (Timestamp) message.get("createdAt"), expires = (Timestamp) message.get("expiresAt");
        return !(hidden instanceof List && ((List<?>) hidden).contains(owner))
                && created != null && (cutoff == null || created.compareTo(cutoff) > 0)
                && (localCutoff == 0 || created.toDate().getTime() > localCutoff)
                && (expires == null || expires.toDate().getTime() > now);
    }

    private final class Request {
        final String chatId, key;
        final Timestamp cutoff;
        final long localCutoff;
        final List<ListenerRegistration> listeners = new ArrayList<>();
        final Map<Integer, List<DocumentSnapshot>> pages = new HashMap<>();
        boolean stopped;
        Request(String chatId, String key, Timestamp cutoff, long localCutoff) {
            this.chatId = chatId; this.key = key; this.cutoff = cutoff; this.localCutoff = localCutoff;
        }
        void listen(DocumentSnapshot cursor, int page) {
            Query query = Backend.db().collection("chats").document(chatId).collection("messages").orderBy("createdAt", Query.Direction.DESCENDING);
            Timestamp lowerBound = cutoff;
            if (localCutoff != 0) {
                Timestamp local = new Timestamp(new java.util.Date(localCutoff));
                if (lowerBound == null || local.compareTo(lowerBound) > 0) lowerBound = local;
            }
            if (lowerBound != null) query = query.whereGreaterThan("createdAt", lowerBound);
            if (cursor != null) query = query.startAfter(cursor);
            listeners.add(query.limit(50).addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
                if (closed || stopped || error != null || snapshot == null || !owner.equals(Backend.uid())) return;
                pages.put(page, snapshot.getDocuments());
                DocumentSnapshot latest = null;
                for (List<DocumentSnapshot> documents : pages.values()) for (DocumentSnapshot doc : documents) {
                    if (visible(doc.getData(), owner, cutoff, localCutoff, System.currentTimeMillis())
                            && (latest == null || doc.getTimestamp("createdAt").compareTo(latest.getTimestamp("createdAt")) > 0
                            || (doc.getTimestamp("createdAt").equals(latest.getTimestamp("createdAt")) && doc.getId().compareTo(latest.getId()) > 0))) latest = doc;
                }
                if (latest != null || (!snapshot.getMetadata().isFromCache() && snapshot.size() < 50)) {
                    Result before = cache.get(key);
                    if (before == null || !same(before.message, latest)) {
                        cache.put(key, new Result(latest)); changed.run();
                    }
                }
                if (latest == null && snapshot.size() == 50 && !pages.containsKey(page + 1)) {
                    pages.put(page + 1, java.util.Collections.emptyList());
                    listen(snapshot.getDocuments().get(49), page + 1);
                }
            }));
        }
        void close() { stopped = true; for (ListenerRegistration listener : listeners) listener.remove(); listeners.clear(); }
    }
    private static boolean same(DocumentSnapshot first, DocumentSnapshot second) {
        return first == null ? second == null : second != null && first.getId().equals(second.getId()) && Objects.equals(first.getData(), second.getData());
    }
}
