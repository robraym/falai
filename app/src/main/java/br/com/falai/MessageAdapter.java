package br.com.falai;

import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.DiffUtil;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

final class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.Holder> {
    static final long OUTGOING_GROWTH_MS = 500;
    static final class Notice {
        final String key, text, details; final long time;
        final Runnable action;
        String audioChat, audioId;
        String photoId;
        Notice photo(String id) { photoId = id; return this; }
        long audioDuration;
        Notice audio(String chat, String id, long duration) { audioChat = chat; audioId = id; audioDuration = duration; return this; }
        Notice(String key, String text, String details, long time, Runnable action) { this.key = key; this.text = text; this.details = details; this.time = time; this.action = action; }
        boolean same(Notice other) { return other != null && time == other.time && text.equals(other.text) && details.equals(other.details)
                && java.util.Objects.equals(photoId, other.photoId)
                && java.util.Objects.equals(audioId, other.audioId) && audioDuration == other.audioDuration; }
    }
    private static final class Item {
        final DocumentSnapshot message; final Notice notice;
        final DocumentSnapshot original;
        Item(DocumentSnapshot message, Notice notice, DocumentSnapshot original) {
            this.message = message; this.notice = notice; this.original = original;
        }
        String key() { return message != null ? "message:" + message.getId() : notice.key.startsWith("outgoing:") ? "message:" + notice.key.substring("outgoing:".length()) : notice.key; }
        Timestamp time() { return message != null ? message.getTimestamp("createdAt") : new Timestamp(new java.util.Date(notice.time)); }
    }
    private final List<DocumentSnapshot> messages = new ArrayList<>();
    private final List<Notice> notices = new ArrayList<>();
    private final List<Notice> outgoing = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();
    private final java.util.Set<String> animateOutgoing = new java.util.HashSet<>();
    private final java.util.Map<String, String> reactionAnimations = new java.util.HashMap<>();
    private final java.util.Map<String, Long> reactionAnimationTimes = new java.util.HashMap<>();
    void expectReactionAnimation(String messageId, String emoji) {
        reactionAnimations.put(messageId, emoji); reactionAnimationTimes.put(messageId, android.os.SystemClock.elapsedRealtime());
    }
    void cancelReactionAnimation(String messageId, String emoji) {
        if (java.util.Objects.equals(reactionAnimations.get(messageId), emoji)) {
            reactionAnimations.remove(messageId); reactionAnimationTimes.remove(messageId);
        }
    }
    private String editingId;
    private final java.util.Set<String> pendingDeletions = new java.util.HashSet<>();
    void setPendingDeletions(java.util.Set<String> ids) {
        java.util.Set<String> changed = new java.util.HashSet<>(pendingDeletions); changed.addAll(ids);
        java.util.Set<String> unchanged = new java.util.HashSet<>(pendingDeletions); unchanged.retainAll(ids); changed.removeAll(unchanged);
        pendingDeletions.clear(); pendingDeletions.addAll(ids);
        for (int i = 0; i < items.size(); i++) if (items.get(i).message != null && changed.contains(items.get(i).message.getId())) notifyItemChanged(i);
    }
    void setEditing(String id) {
        if (java.util.Objects.equals(editingId, id)) return;
        editingId = id;
        notifyItemRangeChanged(0, items.size(), "selection");
    }
    private final java.util.Set<String> selected = new java.util.HashSet<>();
    void setSelected(java.util.Set<String> ids) {
        java.util.Set<String> changed = new java.util.HashSet<>(selected); changed.addAll(ids);
        java.util.Set<String> unchanged = new java.util.HashSet<>(selected); unchanged.retainAll(ids); changed.removeAll(unchanged);
        selected.clear(); selected.addAll(ids);
        for (int i = 0; i < items.size(); i++) if (items.get(i).message != null && changed.contains(items.get(i).message.getId())) notifyItemChanged(i, "selection");
    }
    private void selectionBackground(Holder holder, int position) {
        DocumentSnapshot doc = items.get(position).message;
        holder.itemView.setAlpha(editingId == null || (doc != null && editingId.equals(doc.getId())) ? 1f : 0.3f);
        boolean active = doc != null && selected.contains(doc.getId());
        holder.itemView.setForeground(active ? new android.graphics.drawable.ColorDrawable(
                androidx.core.graphics.ColorUtils.setAlphaComponent(Appearance.primary(holder.itemView.getContext()),
                        Appearance.dark(holder.itemView.getContext()) ? 80 : 64)) : null);
    }
    void animateNewOutgoing(String id) { animateOutgoing.add(id); }
    private boolean includeNotices = true;
    private final String uid;
    private final java.util.function.Consumer<DocumentSnapshot> actions;
    private final java.util.function.Function<String, DocumentSnapshot> findMessage;
    private final java.util.function.Supplier<String> contactName;
    private final java.util.function.Consumer<String> openQuote;
    private final java.util.function.Consumer<DocumentSnapshot> openPhoto;
    MessageAdapter(String uid, java.util.function.Consumer<DocumentSnapshot> actions,
            java.util.function.Function<String, DocumentSnapshot> findMessage,
            java.util.function.Supplier<String> contactName, java.util.function.Consumer<String> openQuote,
            java.util.function.Consumer<DocumentSnapshot> openPhoto) {
        this.uid = uid; this.actions = actions; this.findMessage = findMessage;
        this.contactName = contactName; this.openQuote = openQuote; this.openPhoto = openPhoto;
    }
    void submit(List<DocumentSnapshot> docs) {
        submit(docs, includeNotices);
    }
    void setNotices(List<Notice> values) { notices.clear(); notices.addAll(values); submit(new ArrayList<>(messages)); }
    void setOutgoing(List<Notice> values) { outgoing.clear(); outgoing.addAll(values); }
    void submit(List<DocumentSnapshot> docs, boolean includeNotices) {
        this.includeNotices = includeNotices;
        List<Item> before = new ArrayList<>(items), next = new ArrayList<>();
        for (DocumentSnapshot doc : docs) {
            String id = doc.getString("reply.messageId");
            next.add(new Item(doc, null, id == null ? null : findMessage.apply(id)));
        }
        if (includeNotices) for (Notice notice : notices) next.add(new Item(null, notice, null));
        if (includeNotices) for (Notice notice : outgoing) next.add(new Item(null, notice, null));
        next.sort(java.util.Comparator.comparing(Item::time, java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()))
                .thenComparingInt(item -> item.notice == null ? 1 : 0).thenComparing(Item::key));
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            public int getOldListSize() { return before.size(); }
            public int getNewListSize() { return next.size(); }
            public boolean areItemsTheSame(int oldPosition, int newPosition) { return before.get(oldPosition).key().equals(next.get(newPosition).key()); }
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                Item old = before.get(oldPosition), value = next.get(newPosition);
                if (old.notice != null || value.notice != null) return old.notice != null && old.notice.same(value.notice);
                return java.util.Objects.equals(old.message.getData(), value.message.getData())
                        && java.util.Objects.equals(old.original, value.original)
                        && startsDay(before, oldPosition) == startsDay(next, newPosition);
            }
            @Override public Object getChangePayload(int oldPosition, int newPosition) {
                Item old = before.get(oldPosition), value = next.get(newPosition);
                if (old.notice != null && old.notice.key.startsWith("outgoing:")
                        && (old.notice.details.isEmpty() || old.notice.details.equals("Aguardando envio") || old.notice.details.equals("Enviada ✓"))
                        && value.message != null && value.message.getString("reply.messageId") == null
                        && value.message.get("reactions") == null && value.message.getString("kind") == null
                        && java.util.Objects.equals(old.notice.text, value.message.getString("text"))
                        && GifCatalog.index(old.notice.text) < 0 && AnimatedEmoji.index(old.notice.text) < 0
                        && !startsDay(next, newPosition)) return "outgoing-confirmed";
                return null;
            }
        });
        messages.clear(); messages.addAll(docs); items.clear(); items.addAll(next); diff.dispatchUpdatesTo(this);
    }
    static final class Holder extends RecyclerView.ViewHolder {
        android.view.View bubble, reactions;
        android.animation.ValueAnimator entrance;
        AnimatedEmojiView animated;
        LocalGifView gif;
        Holder(LinearLayout root) { super(root); }
        void setReplyOffset(float offset, boolean animate) {
            move(bubble, offset, animate);
            move(reactions, offset, animate);
        }
        private void move(android.view.View view, float offset, boolean animate) {
            if (view == null) return;
            view.animate().cancel();
            if (animate && view.getTranslationX() != offset) {
                view.animate().translationX(offset).setDuration(140).start();
            } else {
                view.setTranslationX(offset);
            }
        }
    }
    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        LinearLayout root = Ui.column(parent.getContext()); root.setLayoutParams(new RecyclerView.LayoutParams(-1, -2)); return new Holder(root);
    }
    @Override public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch("selection"::equals)) { selectionBackground(holder, position); return; }
        if (payloads.size() == 1 && "outgoing-confirmed".equals(payloads.get(0)) && holder.entrance == null) {
            LinearLayout root = (LinearLayout) holder.itemView;
            Item item = items.get(position);
            if (item.message != null && root.getChildCount() == 1 && root.getChildAt(0) instanceof LinearLayout) {
                LinearLayout bubble = (LinearLayout) root.getChildAt(0);
                if (bubble.getChildCount() == 1 && bubble.getChildAt(0) instanceof TextView) {
                    DocumentSnapshot doc = item.message; android.content.Context context = root.getContext();
                    Timestamp timestamp = doc.getTimestamp("createdAt");
                    String time = timestamp == null ? "" : android.text.format.DateFormat.getTimeFormat(context).format(timestamp.toDate());
                    int status = doc.getTimestamp("readAt") != null ? 3 : doc.getTimestamp("deliveredAt") != null ? 2 : 1;
                    String content = doc.getString("text");
                    android.text.SpannableStringBuilder text = MessageFormatting.display(content);
                    text.append("  \uFFFC");
                    text.setSpan(new MessageMetaSpan(context, time, status), text.length() - 1, text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    TextView label = (TextView) bubble.getChildAt(0); label.setText(text);
                    label.setContentDescription(content + " " + time + " " + context.getString(status == 3 ? R.string.message_read : status == 2 ? R.string.message_delivered : R.string.message_sent));
                    android.view.View.OnLongClickListener hold = view -> { actions.accept(doc); return true; };
                    label.setOnLongClickListener(hold); bubble.setOnLongClickListener(hold); root.setOnLongClickListener(hold); bubble.setOnClickListener(null);
                    holder.bubble = bubble; return;
                }
            }
        }
        onBindViewHolder(holder, position);
    }
    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
        selectionBackground(holder, position);
        LinearLayout root = (LinearLayout) holder.itemView; android.content.Context c = root.getContext(); root.removeAllViews();
        root.setOnLongClickListener(null);
        if (holder.entrance != null) { holder.entrance.cancel(); holder.entrance = null; }
        ViewGroup.LayoutParams rootSize = root.getLayoutParams(); rootSize.height = ViewGroup.LayoutParams.WRAP_CONTENT; root.setLayoutParams(rootSize);
        holder.bubble = null;
        holder.reactions = null;
        holder.animated = null;
        holder.gif = null;
        Item item = items.get(position);
        if (item.notice != null) {
            bindNotice(root, item.notice, holder);
            if (item.notice.key.startsWith("outgoing:") && animateOutgoing.remove(item.notice.key.substring("outgoing:".length()))) {
                android.view.View bubble = root.getChildCount() > 0 ? root.getChildAt(0) : null;
                if (bubble != null) {
                    boolean animate = android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled();
                    if (!animate) return;
                    bubble.setScaleX(.035f); bubble.setScaleY(.035f);
                    bubble.post(() -> {
                        if (bubble.getParent() != root || holder.getBindingAdapterPosition() == RecyclerView.NO_POSITION) return;
                        // Keep the measured row stable: relayout on every frame makes scrolling judder.
                        bubble.setPivotX(bubble.getWidth()); bubble.setPivotY(bubble.getHeight());
                        bubble.setScaleX(.035f); bubble.setScaleY(.035f);
                        android.animation.ValueAnimator animation = android.animation.ValueAnimator.ofFloat(0f, 1f);
                        holder.entrance = animation;
                        animation.setDuration(OUTGOING_GROWTH_MS);
                        animation.setInterpolator(new android.view.animation.PathInterpolator(.4f, 0f, .2f, 1f));
                        animation.addUpdateListener(value -> {
                            float fraction = (float) value.getAnimatedValue();
                            float scale = .035f + .965f * fraction;
                            bubble.setScaleX(scale); bubble.setScaleY(scale);
                        });
                        animation.addListener(new android.animation.AnimatorListenerAdapter() {
                            @Override public void onAnimationEnd(android.animation.Animator finished) {
                                if (holder.entrance != finished) return;
                                holder.entrance = null; bubble.setScaleX(1f); bubble.setScaleY(1f);
                                bubble.setTranslationY(0f); bubble.setAlpha(1f);
                            }
                        });
                        animation.start();
                    });
                }
            }
            return;
        }
        DocumentSnapshot doc = item.message; boolean mine = uid.equals(doc.getString("senderId"));
        root.setGravity(Gravity.START); root.setPadding(Ui.dp(c, 4), Ui.dp(c, 5), Ui.dp(c, 4), Ui.dp(c, 5));
        Timestamp timestamp = doc.getTimestamp("createdAt");
        if (timestamp != null && startsDay(items, position)) {
            TextView day = Ui.text(c, dayLabel(c, timestamp), 12, false);
            day.setGravity(Gravity.CENTER); day.setPadding(Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6));
            day.setBackground(Ui.shape(c, R.color.card, 8));
            LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(-2, -2);
            dateParams.gravity = Gravity.CENTER_HORIZONTAL; dateParams.topMargin = Ui.dp(c, 10); dateParams.bottomMargin = Ui.dp(c, 10);
            root.addView(day, dateParams);
        }
        LinearLayout bubble = Ui.column(c); bubble.setPadding(Ui.dp(c, mine ? 11 : 17), Ui.dp(c, 7), Ui.dp(c, mine ? 17 : 11), Ui.dp(c, 7)); bubble.setBackground(new MessageBubble(c, mine));
        holder.bubble = bubble;
        boolean deleted = pendingDeletions.contains(doc.getId()) || Boolean.TRUE.equals(doc.getBoolean("deletedForAll"));
        String replyId = doc.getString("reply.messageId");
        if (!deleted && replyId != null) {
            boolean quotedMine = uid.equals(doc.getString("reply.senderId"));
            String quoteBody = item.original == null ? doc.getString("reply.text") : item.original.getString("text");
            Timestamp expiry = doc.getTimestamp("reply.expiresAt");
            String label = expiry != null && expiry.toDate().getTime() <= System.currentTimeMillis()
                    ? c.getString(R.string.reply_unavailable)
                    : quoteText(c, doc.getString("reply.kind"), quoteBody, quotedMine, item.original);
            LinearLayout quote = quoteView(c, quotedMine ? c.getString(R.string.reply_you) : contactName.get(), label);
            quote.setOnClickListener(view -> openQuote.accept(replyId));
            quote.setOnLongClickListener(view -> { actions.accept(doc); return true; });
            LinearLayout.LayoutParams quoteParams = new LinearLayout.LayoutParams(-1, -2);
            quoteParams.bottomMargin = Ui.dp(c, 5);
            bubble.addView(quote, quoteParams);
        }
        String content = deleted ? c.getString(R.string.message_deleted) : doc.getString("text");
        if (!deleted && "nudge".equals(doc.getString("kind"))) content = c.getString(mine ? R.string.nudge_sent : R.string.nudge_received);
        boolean imageMessage = !deleted && "image".equals(doc.getString("kind"));
        if (imageMessage) content = "";
        TextView message = Ui.text(c, "", 16, false); message.setTextColor(c.getColor(deleted ? R.color.text_secondary : R.color.text_primary));
        message.setTypeface(android.graphics.Typeface.DEFAULT, deleted ? android.graphics.Typeface.ITALIC : android.graphics.Typeface.NORMAL);
        String time = timestamp == null ? "" : android.text.format.DateFormat.getTimeFormat(c).format(timestamp.toDate());
        if (!deleted && doc.getTimestamp("editedAt") != null) time = c.getString(R.string.message_edited) + " · " + time;
        android.text.SpannableStringBuilder text = MessageFormatting.display(content);
        if (!content.isEmpty()) text.append("  "); text.append("\uFFFC");
        int status = mine ? doc.getTimestamp("readAt") != null ? 3 : doc.getTimestamp("deliveredAt") != null ? 2 : 1 : 0;
        boolean largeMedia = false;
        if (!deleted && "audio".equals(doc.getString("kind"))) {
            largeMedia = true;
            bubble.setPadding(bubble.getPaddingLeft(), Ui.dp(c, 3), bubble.getPaddingRight(), Ui.dp(c, 3));
            Long duration = doc.getLong("durationMs");
            String chat = doc.getReference().getParent().getParent().getId();
            String senderName = mine && Backend.auth().getCurrentUser() != null ? Backend.auth().getCurrentUser().getDisplayName() : contactName.get();
            if (senderName == null) senderName = c.getString(R.string.app_name);
            AudioMessageView audio = new AudioMessageView(c, chat, doc.getString("mediaId"), mine, duration == null ? 0 : duration, doc.getString("senderId"), senderName, time, status);
            int audioWidth = Math.min(Ui.dp(c, 240), c.getResources().getDisplayMetrics().widthPixels - Ui.dp(c, 100));
            bubble.addView(audio, new LinearLayout.LayoutParams(audioWidth, -2));
            audio.setOnLongClickListener(view -> { actions.accept(doc); return true; });
            if (!mine) bubble.addView(new Transcription.Text(c, doc.getString("mediaId")), new LinearLayout.LayoutParams(audioWidth, -2));
        } else if (imageMessage) {
            largeMedia = true;
            bubble.setBackground(null);
            android.widget.ImageView photo = new android.widget.ImageView(c);
            int size = Math.min(Ui.dp(c, 224), c.getResources().getDisplayMetrics().widthPixels - Ui.dp(c, 100));
            photo.setLayoutParams(new LinearLayout.LayoutParams(size, Ui.dp(c, 224)));
            photo.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP); photo.setClipToOutline(true);
            photo.setBackground(Ui.shape(c, R.color.card, 14));
            String mediaId = doc.getString("mediaId");
            android.graphics.Bitmap bitmap = ChatMedia.preview(c, mediaId, 600);
            if (bitmap != null) photo.setImageBitmap(bitmap);
            else {
                photo.setImageResource(R.drawable.ic_photo);
                photo.setImageTintList(android.content.res.ColorStateList.valueOf(c.getColor(R.color.text_secondary)));
                photo.setContentDescription(c.getString(R.string.photo_tap_to_download));
            }
            photo.setOnClickListener(view -> openPhoto.accept(doc));
            photo.setOnLongClickListener(view -> { actions.accept(doc); return true; });
            bubble.addView(photo);
        } else if (!deleted && GifCatalog.index(content) >= 0) {
            largeMedia = true;
            bubble.setBackground(null);
            LocalGifView gif = new LocalGifView(c, GifCatalog.index(content)); holder.gif = gif;
            int size = Math.min(Ui.dp(c, 176), c.getResources().getDisplayMetrics().widthPixels - Ui.dp(c, 96));
            bubble.addView(gif, new LinearLayout.LayoutParams(size, size));
            gif.setOnLongClickListener(view -> { actions.accept(doc); return true; });
            content = GifCatalog.preview(c, content); text = new android.text.SpannableStringBuilder("\uFFFC"); message.setGravity(Gravity.END);
        } else if (!deleted && !"nudge".equals(doc.getString("kind")) && AnimatedEmoji.index(content) >= 0) {
            largeMedia = true;
            bubble.setBackground(null);
            AnimatedEmojiView animated = new AnimatedEmojiView(c, content);
            holder.animated = animated;
            animated.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int size = Ui.dp(c, 104 * Math.min(1.5f, c.getResources().getConfiguration().fontScale));
            bubble.addView(animated, new LinearLayout.LayoutParams(size, size));
            animated.setOnLongClickListener(view -> { actions.accept(doc); return true; });
            text = new android.text.SpannableStringBuilder("\uFFFC");
            message.setGravity(Gravity.END);
        }
        if (largeMedia) {
            if (!"audio".equals(doc.getString("kind"))) addMediaFooter(bubble, c, time, status, imageMessage, holder.animated != null);
        }
        else {
            text.setSpan(new MessageMetaSpan(c, time, status), text.length() - 1, text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (!deleted) MessageLinks.bind(message, text, () -> selected.isEmpty() && editingId == null);
            else message.setText(text);
            bubble.addView(message);
        }
        message.setContentDescription(content + " " + time + (mine ? " " + c.getString(status == 3 ? R.string.message_read : status == 2 ? R.string.message_delivered : R.string.message_sent) : ""));
        android.view.View.OnLongClickListener hold = view -> { actions.accept(doc); return true; };
        message.setOnLongClickListener(hold); bubble.setOnLongClickListener(hold); root.setOnLongClickListener(hold);
        LinearLayout.LayoutParams bubbleParams = new LinearLayout.LayoutParams(-2, -2);
        bubbleParams.gravity = mine ? Gravity.END : Gravity.START;
        if (mine) bubbleParams.leftMargin = Ui.dp(c, 40); else bubbleParams.rightMargin = Ui.dp(c, 40);
        root.addView(bubble, bubbleParams);
        if (!deleted && doc.get("reactions") instanceof java.util.Map) {
            java.util.Map<?, ?> reactions = (java.util.Map<?, ?>) doc.get("reactions");
            java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
            for (Object value : reactions.values()) {
                if (value instanceof String) counts.merge((String) value, 1, Integer::sum);
            }
            if (!counts.isEmpty()) {
                List<String> labels = new ArrayList<>();
                for (java.util.Map.Entry<String, Integer> reaction : counts.entrySet()) {
                    labels.add(reaction.getKey() + (reaction.getValue() > 1 ? " " + reaction.getValue() : ""));
                }
                String label = String.join("  ", labels);
                TextView badge = Ui.text(c, label, 13, false);
                holder.reactions = badge;
                badge.setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 8), Ui.dp(c, 3));
                badge.setShadowLayer(Ui.dp(c, 2), 0, Ui.dp(c, 1), 0x99000000);
                badge.setContentDescription(c.getString(R.string.message_reactions, label));
                badge.setOnClickListener(view -> actions.accept(doc));
                LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
                badgeParams.gravity = bubbleParams.gravity;
                badgeParams.setMarginStart(Ui.dp(c, mine ? 0 : 8));
                badgeParams.setMarginEnd(Ui.dp(c, mine ? 8 : 0));
                root.addView(badge, badgeParams);
                String expected = reactionAnimations.get(doc.getId());
                Long started = reactionAnimationTimes.get(doc.getId());
                if (expected != null && started != null && android.os.SystemClock.elapsedRealtime() - started > 10000) {
                    cancelReactionAnimation(doc.getId(), expected);
                } else if (expected != null && expected.equals(reactions.get(uid))) {
                    cancelReactionAnimation(doc.getId(), expected);
                    badge.post(() -> { if (badge.getParent() == root && badge.isAttachedToWindow()) ReactionBurst.play(badge); });
                }
            }
        }
    }
    private static void addMediaFooter(LinearLayout bubble, android.content.Context context, String time, int status,
            boolean photo, boolean emoji) {
        android.text.SpannableString metadata = new android.text.SpannableString("\u200B\uFFFC");
        metadata.setSpan(new MessageMetaSpan(context, time, status), 1, 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView footer = Ui.text(context, metadata, 11, false);
        footer.setIncludeFontPadding(false);
        footer.setLineSpacing(0, 1);
        footer.setGravity(Gravity.END); footer.setPadding(0, photo ? Ui.dp(context, 3) : 0, Ui.dp(context, 2), 0);
        footer.setContentDescription(time + (status == 0 ? "" : " " + context.getString(status == 3
                ? R.string.message_read : status == 2 ? R.string.message_delivered : R.string.message_sent)));
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        // Animated glyphs reserve extra space for motion; bring metadata into that empty edge.
        footerParams.topMargin = photo ? 0 : -Ui.dp(context, emoji ? 10 : 4);
        bubble.addView(footer, footerParams);
    }
    static String quoteText(android.content.Context context, String kind, String text, boolean mine, DocumentSnapshot original) {
        if (original != null && (HistoryRetention.expired(original) || Boolean.TRUE.equals(original.getBoolean("deletedForAll")))) {
            return context.getString(R.string.reply_unavailable);
        }
        if ("nudge".equals(kind)) return context.getString(mine ? R.string.nudge_sent : R.string.nudge_received);
        if ("image".equals(kind)) return context.getString(R.string.sent_photo);
        if ("audio".equals(kind)) return "🎤 " + context.getString(R.string.audio_play);
        return text == null || text.isEmpty() ? context.getString(R.string.reply_unavailable) : GifCatalog.preview(context, text);
    }
    static LinearLayout quoteView(android.content.Context context, String author, String excerpt) {
        LinearLayout quote = Ui.row(context);
        quote.setBackground(Ui.shape(context, R.color.action_green_soft, 8));
        quote.setPadding(Ui.dp(context, 6), Ui.dp(context, 5), Ui.dp(context, 8), Ui.dp(context, 5));
        android.view.View rule = new android.view.View(context);
        rule.setBackground(Ui.shape(context, R.color.action_green, 2));
        quote.addView(rule, new LinearLayout.LayoutParams(Ui.dp(context, 3), -1));
        LinearLayout copy = Ui.column(context);
        copy.setPadding(Ui.dp(context, 7), 0, 0, 0);
        TextView title = Ui.text(context, author, 12, true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView preview = Ui.text(context, MessageFormatting.display(excerpt), 12, false);
        preview.setMaxLines(2);
        preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(title);
        copy.addView(preview);
        quote.addView(copy);
        return quote;
    }
    private void bindNotice(LinearLayout root, Notice notice, Holder holder) {
        android.content.Context context = root.getContext(); root.setGravity(Gravity.CENTER_HORIZONTAL);
        if (notice.key.startsWith("outgoing:")) {
            root.setGravity(Gravity.END); root.setPadding(Ui.dp(context, 44), Ui.dp(context, 5), Ui.dp(context, 4), Ui.dp(context, 5));
            LinearLayout bubble = Ui.column(context); bubble.setPadding(Ui.dp(context, 11), Ui.dp(context, 7), Ui.dp(context, 17), Ui.dp(context, 7));
            bubble.setBackground(new MessageBubble(context, true));
            android.text.SpannableStringBuilder pendingText = MessageFormatting.display(notice.text);
            pendingText.append("  \uFFFC");
            String time = android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(notice.time));
            boolean waiting = notice.details.equals(context.getString(R.string.outgoing_waiting));
            int pendingStatus = waiting ? -1 : notice.details.equals("Enviada ✓") ? 1 : 0;
            boolean photoMessage = notice.photoId != null;
            boolean gifMessage = !photoMessage && GifCatalog.index(notice.text) >= 0;
            boolean emojiMessage = !photoMessage && !gifMessage && AnimatedEmoji.index(notice.text) >= 0;
            if (photoMessage || gifMessage || emojiMessage) {
                bubble.setBackground(null);
                if (photoMessage) {
                    android.widget.ImageView photo = new android.widget.ImageView(context);
                    int width = Math.min(Ui.dp(context, 224), context.getResources().getDisplayMetrics().widthPixels - Ui.dp(context, 100));
                    photo.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP); photo.setClipToOutline(true);
                    photo.setBackground(Ui.shape(context, R.color.card, 14));
                    photo.setImageBitmap(ChatMedia.preview(context, notice.photoId, 600));
                    photo.setContentDescription(context.getString(R.string.sent_photo));
                    photo.setOnClickListener(view -> PhotoViewerActivity.open(context, notice.photoId));
                    bubble.addView(photo, new LinearLayout.LayoutParams(width, Ui.dp(context, 224)));
                } else if (gifMessage) {
                    LocalGifView gif = new LocalGifView(context, GifCatalog.index(notice.text)); holder.gif = gif;
                    int size = Math.min(Ui.dp(context, 176), context.getResources().getDisplayMetrics().widthPixels - Ui.dp(context, 96));
                    bubble.addView(gif, new LinearLayout.LayoutParams(size, size));
                } else {
                    AnimatedEmojiView emoji = new AnimatedEmojiView(context, notice.text); holder.animated = emoji;
                    int size = Ui.dp(context, 104 * Math.min(1.5f, context.getResources().getConfiguration().fontScale));
                    bubble.addView(emoji, new LinearLayout.LayoutParams(size, size));
                }
                addMediaFooter(bubble, context, time, pendingStatus, photoMessage, emojiMessage);
                if (!notice.details.isEmpty() && !waiting && pendingStatus != 1) bubble.addView(Ui.text(context, notice.details, 12, false));
                bubble.setOnLongClickListener(view -> { notice.action.run(); return true; });
                root.addView(bubble, new LinearLayout.LayoutParams(-2, -2)); return;
            }
            if (notice.audioId != null) {
                String sender = Backend.auth().getCurrentUser() == null ? context.getString(R.string.app_name)
                        : Backend.auth().getCurrentUser().getDisplayName();
                AudioMessageView audio = new AudioMessageView(context, notice.audioChat, notice.audioId, true,
                        notice.audioDuration, uid, sender == null ? context.getString(R.string.app_name) : sender, time, pendingStatus);
                int width = Math.min(Ui.dp(context, 240), context.getResources().getDisplayMetrics().widthPixels - Ui.dp(context, 100));
                bubble.addView(audio, new LinearLayout.LayoutParams(width, -2));
                if (!notice.details.isEmpty() && !waiting && pendingStatus != 1) {
                    TextView state = Ui.text(context, notice.details, 12, false); state.setGravity(Gravity.END); bubble.addView(state);
                }
                audio.setOnLongClickListener(view -> { notice.action.run(); return true; });
                bubble.setOnClickListener(view -> notice.action.run());
                root.addView(bubble, new LinearLayout.LayoutParams(-2, -2)); return;
            }
            pendingText.setSpan(new MessageMetaSpan(context, time, pendingStatus, true), pendingText.length() - 1, pendingText.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView text = Ui.text(context, "", 16, false); text.setTextColor(context.getColor(R.color.text_primary));
            MessageLinks.bind(text, pendingText, () -> selected.isEmpty() && editingId == null); bubble.addView(text);
            TextView state = Ui.text(context, notice.details, 12, false); state.setGravity(Gravity.END);
            if (waiting) text.setContentDescription(notice.text + " " + time + " " + notice.details);
            if (!notice.details.isEmpty() && !waiting && pendingStatus != 1) bubble.addView(state);
            bubble.setOnClickListener(view -> notice.action.run());
            root.addView(bubble, new LinearLayout.LayoutParams(-2, -2)); return;
        }
        root.setPadding(Ui.dp(context, 20), Ui.dp(context, 8), Ui.dp(context, 20), Ui.dp(context, 8));
        TextView label = Ui.text(context, notice.text, 12, false); label.setGravity(Gravity.CENTER);
        label.setMaxWidth(Math.min(Ui.dp(context, 400), context.getResources().getDisplayMetrics().widthPixels - Ui.dp(context, 64)));
        label.setPadding(Ui.dp(context, 12), Ui.dp(context, 8), Ui.dp(context, 12), Ui.dp(context, 8));
        label.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Appearance.ripple(context)), Ui.shape(context, R.color.card, 10), null));
        android.graphics.drawable.Drawable clock = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_history_duration);
        if (clock != null) {
            clock = clock.mutate(); clock.setTint(context.getColor(R.color.text_secondary)); clock.setBounds(0, 0, Ui.dp(context, 14), Ui.dp(context, 14));
            label.setCompoundDrawablesRelative(clock, null, null, null); label.setCompoundDrawablePadding(Ui.dp(context, 6));
        }
        label.setFocusable(true); label.setOnClickListener(view -> notice.action.run());
        root.addView(label, new LinearLayout.LayoutParams(-2, -2));
    }
    private static boolean startsDay(List<Item> docs, int position) {
        int previousPosition = position - 1;
        while (previousPosition >= 0 && docs.get(previousPosition).message == null) previousPosition--;
        if (previousPosition < 0) return true;
        Timestamp current = docs.get(position).message.getTimestamp("createdAt"), previous = docs.get(previousPosition).message.getTimestamp("createdAt");
        if (current == null || previous == null) return current != previous;
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance(); a.setTime(current.toDate()); b.setTime(previous.toDate());
        return !sameDay(a, b);
    }
    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.ERA) == b.get(Calendar.ERA) && a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
    private static String dayLabel(android.content.Context context, Timestamp timestamp) {
        Calendar day = Calendar.getInstance(), today = Calendar.getInstance(); day.setTime(timestamp.toDate());
        if (sameDay(day, today)) return context.getString(R.string.day_today);
        today.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(day, today)) return context.getString(R.string.day_yesterday);
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(timestamp.toDate());
    }
    @Override public int getItemCount() { return items.size(); }
    @Override public void onViewAttachedToWindow(@NonNull Holder holder) {
        super.onViewAttachedToWindow(holder);
        if (holder.animated != null) holder.animated.setPlaybackAllowed(true);
        if (holder.gif != null) holder.gif.setPlaybackAllowed(true);
    }
    @Override public void onViewDetachedFromWindow(@NonNull Holder holder) {
        if (holder.animated != null) holder.animated.setPlaybackAllowed(false);
        if (holder.gif != null) holder.gif.setPlaybackAllowed(false);
        super.onViewDetachedFromWindow(holder);
    }
    @Override public void onViewRecycled(@NonNull Holder holder) {
        if (holder.animated != null) holder.animated.setPlaybackAllowed(false);
        if (holder.gif != null) holder.gif.setPlaybackAllowed(false);
        super.onViewRecycled(holder);
    }
    boolean scrollToMessage(RecyclerView list, String id) {
        for (int position = 0; position < items.size(); position++) {
            DocumentSnapshot doc = items.get(position).message;
            if (doc != null && id.equals(doc.getId())) {
                list.scrollToPosition(position);
                return true;
            }
        }
        return false;
    }
    DocumentSnapshot at(int position) { return position >= 0 && position < items.size() ? items.get(position).message : null; }
    int findPosition(String messageId) {
        for (int index = 0; index < items.size(); index++) if (items.get(index).message != null && items.get(index).message.getId().equals(messageId)) return index;
        return -1;
    }
}
