package br.com.falai;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ChatActivity extends FalaiActivity {
    private static final String[] REACTIONS = {"👍", "❤️", "😂", "😮", "😢", "🙏"};
    private static final int[] REACTION_NAMES = {R.string.reaction_like, R.string.reaction_love,
            R.string.reaction_laugh, R.string.reaction_surprised, R.string.reaction_sad, R.string.reaction_thanks};
    static volatile String visibleChat;
    private String chatId, name, otherUid = "";
    private ChatViewModel model;
    private EditText composer;
    private LinearLayout composerRow, retryRow, replyPreview;
    private LinearLayout deletionUndoHost;
    private java.util.Set<String> pendingDeletionIds = new java.util.HashSet<>();
    private final android.os.Handler deletionHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshDeletionUndo = this::refreshPendingDeletions;
    private LinearLayout emojiPanelHost;
    private android.widget.ImageButton emojiButton;
    private android.widget.ImageButton sendButton;
    private ActivityResultLauncher<String> audioPermission;
    private AudioRecorderUi audioRecorder;
    private TextView status, title, searchSummary;
    private EditText messageSearch;
    private LinearLayout chatHeader;
    private final java.util.List<View> normalHeader = new ArrayList<>();
    private final java.util.LinkedHashSet<String> selectedMessages = new java.util.LinkedHashSet<>();
    private boolean deletingSelection;
    private android.widget.PopupWindow quickReactions;
    private String quickReactionKey;
    private String editingMessageId;
    private Bundle editToRestore;
    private boolean savingEdit;
    private LinearLayout inputBar;
    private final Map<View, Integer> editHiddenViews = new HashMap<>();
    private android.graphics.drawable.Drawable messageBackgroundBeforeEdit;

    private String messageQuery = "";
    private ChatPresence presence;
    private AvatarView avatar;
    private android.widget.ImageView timerIndicator;
    private RetentionNoticeController retentionNotice;
    private Button older;
    private RecyclerView messages;
    private LinearLayoutManager layoutManager;
    private MessageAdapter adapter;
    private ChatScrollController messageScroll;
    private ActivityResultLauncher<String> photoPicker;
    private ActivityResultLauncher<android.net.Uri> cameraCapture;
    private ActivityResultLauncher<String> cameraPermission;
    private android.net.Uri pendingCameraUri;
    private ListenerRegistration listener;
    private ListenerRegistration chatListener;
    private final Map<String, DocumentSnapshot> loaded = new HashMap<>();
    private DocumentSnapshot oldest;
    private boolean loadingOlder, historyExhausted;
    private boolean chatReady;
    private boolean selfChat;
    private boolean clearingChat;
    private boolean sharedHandled;
    private boolean outgoingReceiverRegistered;
    private final java.util.Set<String> animatingOutgoing = new java.util.HashSet<>();
    private com.google.firebase.Timestamp clearedBefore;
    private long localHistoryCutoff;
    private int timerHours;
    private DocumentSnapshot historyCursor;
    private DocumentSnapshot liveHistoryEnd;
    private final java.util.Set<String> reacting = new java.util.HashSet<>();
    private final java.util.Set<String> downloadingPhotos = new java.util.HashSet<>();
    private com.google.firebase.Timestamp timerFormatSince, listenerFormatSince;
    private final java.util.Set<String> deliveryQueued = new java.util.HashSet<>(), readQueued = new java.util.HashSet<>();
    static void open(Context context, String id, String name) {
        open(context, id, name, false);
    }
    static void open(Context context, String id, String name, boolean self) {
        context.startActivity(new Intent(context, ChatActivity.class).putExtra("chatId", id).putExtra("name", name).putExtra("selfChat", self));
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        audioPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted && model != null && audioRecorder != null) recordAudio();
            else if (!granted) toast(R.string.audio_permission);
        });
        sharedHandled = state != null && state.getBoolean("sharedHandled", false);
        photoPicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null && model != null) model.preparePhoto(uri);
        });
        cameraCapture = registerForActivityResult(new ActivityResultContracts.TakePicture(), captured -> {
            android.net.Uri uri = pendingCameraUri; pendingCameraUri = null;
            if (captured && uri != null && model != null) model.preparePhoto(uri);
        });
        cameraPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted) launchCamera(); else toast(R.string.camera_permission_denied);
        });
        chatId = getIntent().getStringExtra("chatId"); name = getIntent().getStringExtra("name");
        selfChat = getIntent().getBooleanExtra("selfChat", false);
        if (!Backend.ready() || Backend.uid().isEmpty() || chatId == null || !chatId.matches("[a-f0-9]{64}")) { finish(); return; }
        if (name == null) name = getString(R.string.app_name);
        model = new ViewModelProvider(this).get(ChatViewModel.class);
        boolean freshModel = model.chatId == null; model.init(chatId);
        audioRecorder = new AudioRecorderUi(this, id -> model.sendAudio(id));
        if (freshModel && state != null) {
            model.draft = state.getString("draft", ""); model.pendingId = state.getString("pendingId");
            model.pendingText = state.getString("pendingText"); model.pendingKind = state.getString("pendingKind"); model.failed = model.pendingId != null;
            model.reply = state.getBundle("reply");
            String cameraUri = state.getString("pendingCameraUri");
            if (cameraUri != null) pendingCameraUri = android.net.Uri.parse(cameraUri);
        }
        if (state != null && pendingCameraUri == null) {
            String cameraUri = state.getString("pendingCameraUri");
            if (cameraUri != null) pendingCameraUri = android.net.Uri.parse(cameraUri);
        }
        LinearLayout root = Ui.root(this);
        root.setClipToPadding(false);
        NavigationSurface.attachCard(root);
        LinearLayout header = Ui.row(this); header.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        android.widget.ImageButton back = headerIcon(R.drawable.ic_back, R.string.back, v -> leave());
        back.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        header.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 48)));
        FrameLayout portrait = new FrameLayout(this);
        avatar = new AvatarView(this); avatar.load("", name); avatar.setContentDescription(getString(R.string.profile)); avatar.setOnClickListener(v -> contactInfo());
        portrait.addView(avatar, new FrameLayout.LayoutParams(-1, -1));
        timerIndicator = new android.widget.ImageView(this); timerIndicator.setImageResource(R.drawable.ic_history_duration);
        timerIndicator.setImageTintList(android.content.res.ColorStateList.valueOf(Appearance.primary(this)));
        timerIndicator.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2));
        timerIndicator.setBackground(Ui.shape(this, R.color.background, 10));
        timerIndicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); timerIndicator.setVisibility(View.GONE);
        portrait.addView(timerIndicator, new FrameLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18), Gravity.BOTTOM | Gravity.END));
        header.addView(portrait, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        title = new ProfileNameView(this); title.setText(selfChat ? getString(R.string.self_name, name) : name); title.setTextSize(20); title.setTypeface(null, android.graphics.Typeface.BOLD); title.setTextColor(getColor(R.color.text_primary)); title.setPadding(Ui.dp(this, 10), 0, 0, 0); title.setMaxLines(1); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setOnClickListener(v -> contactInfo()); title.setFocusable(true);
        LinearLayout heading = Ui.column(this); heading.addView(title);
        TextView availability = Ui.text(this, "", 12, false); availability.setPadding(Ui.dp(this, 10), 0, 0, 0); heading.addView(availability);
        presence = new ChatPresence(this, chatId, availability);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(headerIcon(R.drawable.ic_more, R.string.chat_options, this::showChatOptions));
        chatHeader = header;
        for (int i = 0; i < header.getChildCount(); i++) normalHeader.add(header.getChildAt(i));
        header.setBackground(new SoftGlowBackground(this));
        root.addView(header);
        // Cover the entire header, including the status bar and side insets.
        header.getViewTreeObserver().addOnPreDrawListener(() -> {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) header.getLayoutParams();
            int left = root.getPaddingLeft(), right = root.getPaddingRight(), top = root.getPaddingTop();
            if (params.leftMargin == -left && params.rightMargin == -right && params.topMargin == -top) return true;
            params.leftMargin = -left; params.rightMargin = -right; params.topMargin = -top;
            int side = getResources().getDimensionPixelSize(R.dimen.navigation_side_padding);
            header.setPadding(Math.max(0, left - side), top + Ui.dp(this, 12), Math.max(0, right - side), Ui.dp(this, 12));
            header.setLayoutParams(params); return false;
        });
        header.post(() -> {
            android.graphics.Rect touch = new android.graphics.Rect(); back.getHitRect(touch);
            touch.inset(-Ui.dp(this, 4), 0);
            header.setTouchDelegate(new android.view.TouchDelegate(touch, back));
        });
        messageSearch = (EditText) getLayoutInflater().inflate(R.layout.view_inline_search, root, false);
        messageSearch.setHint(R.string.search_messages);
        messageSearch.setVisibility(View.GONE);
        root.addView(messageSearch);
        root.setFocusableInTouchMode(true); root.requestFocus();
        messageSearch.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(messageSearch.getWindowToken(), 0);
            root.requestFocus(); return true;
        });
        searchSummary = Ui.text(this, "", 12, false); searchSummary.setVisibility(View.GONE); root.addView(searchSummary);
        older = Ui.button(this, R.string.older_messages, v -> loadOlder()); older.setVisibility(View.GONE); root.addView(older);
        messages = new RecyclerView(this) {
            @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                int save = canvas.save();
                canvas.clipRect(0, 0, getWidth(), getHeight());
                super.dispatchDraw(canvas);
                canvas.restoreToCount(save);
            }
        };
        messages.setClipChildren(true); messages.setClipToPadding(true);
        messages.setItemAnimator(null);
        layoutManager = new LinearLayoutManager(this); layoutManager.setStackFromEnd(true);
        messages.setLayoutManager(layoutManager); adapter = new MessageAdapter(Backend.uid(), this::messageActions,
                loaded::get, () -> name, this::jumpToMessage, this::openPhoto); messages.setAdapter(adapter);
        model.onNewOutgoing = id -> {
            animatingOutgoing.add(id);
            adapter.animateNewOutgoing(id);
            messages.postDelayed(() -> {
                animatingOutgoing.remove(id);
                if (!isFinishing() && !isDestroyed()) renderMessages();
            }, MessageAdapter.OUTGOING_GROWTH_MS + 250);
        };
        messageScroll = new ChatScrollController(messages, layoutManager);
        messages.addOnItemTouchListener(new SwipeToReply(messages, adapter, doc -> editingMessageId == null && selectedMessages.isEmpty() && canReply(doc), this::beginReply));
        android.view.GestureDetector selectionTaps = new android.view.GestureDetector(this, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(android.view.MotionEvent event) { return true; }
            @Override public boolean onSingleTapUp(android.view.MotionEvent event) {
                if (event.getEventTime() - event.getDownTime() >= android.view.ViewConfiguration.getLongPressTimeout()) return true;
                View row = messages.findChildViewUnder(event.getX(), event.getY());
                if (row != null) {
                    DocumentSnapshot doc = adapter.at(messages.getChildAdapterPosition(row));
                    if (doc != null) messageActions(doc);
                }
                return true;
            }
        });
        selectionTaps.setIsLongpressEnabled(false);
        messages.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            @Override public boolean onInterceptTouchEvent(RecyclerView list, android.view.MotionEvent event) {
                return !selectedMessages.isEmpty() && selectionTaps.onTouchEvent(event) && event.getActionMasked() == android.view.MotionEvent.ACTION_UP;
            }
        });
        retentionNotice = new RetentionNoticeController(this, notices -> {
            adapter.setNotices(notices);
            messages.post(this::acknowledgeVisible);
        }, this::chooseChatTimer);
        messages.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView view, int dx, int dy) { acknowledgeVisible(); updateQuickReactions(); }
        });
        messages.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> updateQuickReactions());
        root.addView(messages, new LinearLayout.LayoutParams(-1, 0, 1));
        status = Ui.text(this, getString(R.string.loading), 13, false); status.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6)); root.addView(status);
        retryRow = Ui.row(this);
        retryRow.addView(Ui.button(this, R.string.retry, v -> model.retry()), new LinearLayout.LayoutParams(0, -2, 1));
        retryRow.addView(Ui.button(this, R.string.discard, v -> model.discard()), new LinearLayout.LayoutParams(0, -2, 1));
        retryRow.setVisibility(View.GONE); root.addView(retryRow);
        replyPreview = Ui.row(this);
        replyPreview.setGravity(Gravity.CENTER_VERTICAL);
        replyPreview.setVisibility(View.GONE);
        root.addView(replyPreview);
        deletionUndoHost = Ui.column(this); root.addView(deletionUndoHost);
        composerRow = Ui.row(this); composerRow.setGravity(Gravity.BOTTOM); composerRow.setBaselineAligned(false);
        composerRow.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        inputBar = Ui.row(this); inputBar.setGravity(Gravity.BOTTOM); inputBar.setBaselineAligned(false);
        inputBar.setBackground(Ui.shape(this, R.color.card, 24));
        composerRow.addView(inputBar, new LinearLayout.LayoutParams(0, -2, 1));
        inputBar.addView(new View(this), new LinearLayout.LayoutParams(Ui.dp(this, 6), 1));
        android.widget.ImageButton photoButton = Ui.icon(this, R.drawable.ic_photo, R.string.send_photo, v -> choosePhoto());
        photoButton.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.text_secondary)));
        photoButton.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Appearance.ripple(this)),
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT), null));
        compactComposerIcon(photoButton);
        inputBar.addView(photoButton);
        android.widget.ImageButton cameraButton = Ui.icon(this, R.drawable.ic_camera, R.string.take_photo, v -> takePhoto());
        cameraButton.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.text_secondary)));
        cameraButton.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Appearance.ripple(this)),
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT), null));
        compactComposerIcon(cameraButton);
        inputBar.addView(cameraButton);
        emojiButton = Ui.icon(this, R.drawable.ic_emoji, R.string.emoji, v -> emoji());
        emojiButton.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.text_secondary)));
        emojiButton.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Appearance.ripple(this)), Ui.shape(this, R.color.card, 24), null));
        compactComposerIcon(emojiButton);
        inputBar.addView(emojiButton);
        // Separate the icon group from the text field.
        inputBar.addView(new View(this), new LinearLayout.LayoutParams(Ui.dp(this, 6), 1));
        composer = Ui.input(this, R.string.message_hint); composer.setSingleLine(false); composer.setMaxLines(5);
        MessageFormatting.enableSelection(composer);
        composer.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        composer.setBackgroundColor(android.graphics.Color.TRANSPARENT); composer.setMinHeight(Ui.dp(this, 48));
        composer.setGravity(Gravity.CENTER_VERTICAL | Gravity.START); composer.setPadding(Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12));
        composer.setText(model.draft); GifDraftSpan.apply(this, composer.getText());
        composer.setSelection(composer.length());
        inputBar.addView(composer, new LinearLayout.LayoutParams(0, -2, 1));
        sendButton = new ComposerActionButton(this);
        sendButton.setOnClickListener(v -> {
            if (editingMessageId != null) { saveMessageEdit(); return; }
            if (audioRecorder.recording()) { audioRecorder.click(); return; }
            model.draft = composer.getText().toString();
            if (model.draft.trim().isEmpty()) { recordAudio(); return; }
            if (model.draft.trim().length() > 4000) { composer.setError(getString(R.string.message_too_long)); return; }
            presence.stopTyping(); model.sendText();
        });
        sendButton.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.background)));
        sendButton.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33000000), Ui.shape(this, R.color.action_green, 24), null));
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)); sendParams.leftMargin = Ui.dp(this, 4);
        composerRow.addView(sendButton, sendParams); root.addView(composerRow);
        audioRecorder.attach(inputBar, sendButton);
        emojiPanelHost = Ui.column(this); emojiPanelHost.setVisibility(View.GONE);
        root.addView(emojiPanelHost, new LinearLayout.LayoutParams(-1, -2));
        composer.setOnClickListener(view -> closeEmojiPanel());
        composer.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { if (editingMessageId == null) { model.setDraft(s.toString()); presence.changed(s.length() > 0); } updateComposerAction(); }
            public void afterTextChanged(android.text.Editable s) { GifDraftSpan.apply(ChatActivity.this, s); }
        });
        model.changes.observe(this, ignored -> { updateSendState(); if (messageScroll != null) renderMessages(); });
        androidx.core.content.ContextCompat.registerReceiver(this, outgoingReceiver,
                new android.content.IntentFilter("br.com.falai.OUTGOING_CHANGED"), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        outgoingReceiverRegistered = true;
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { leave(); }
        });
        EditText search = messageSearch;
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { messageQuery = s.toString(); renderMessages(); }
            public void afterTextChanged(android.text.Editable s) { }
        });
        if (state != null) {
            search.setText(state.getString("messageQuery", ""));
            if (state.getBoolean("messageSearchOpen", false) || !messageQuery.isEmpty()) messageSearch.setVisibility(View.VISIBLE);
            editToRestore = state.getBundle("messageEdit");
        }
        root.post(this::confirmSharedContent);
    }
    private void confirmSharedContent() {
        if (sharedHandled || isFinishing() || isDestroyed()) return;
        String photo = getIntent().getStringExtra("sharedPhoto"), text = getIntent().getStringExtra("sharedText");
        if (photo == null && text == null) return;
        LinearLayout preview = Ui.column(this);
        preview.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
        if (photo != null) {
            android.graphics.Bitmap bitmap = ChatMedia.preview(this, photo, 600);
            if (bitmap == null) { sharedHandled = true; toast(R.string.share_invalid); return; }
            android.widget.ImageView image = new android.widget.ImageView(this); image.setImageBitmap(bitmap);
            image.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            preview.addView(image, new LinearLayout.LayoutParams(-1, Ui.dp(this, 240)));
        } else preview.addView(Ui.text(this, text, 16, false));
        android.widget.ScrollView scroll = new android.widget.ScrollView(this); scroll.addView(preview);
        AlertDialog confirm = new AlertDialog.Builder(this).setTitle(getString(R.string.share_confirm, name)).setView(scroll)
                .setNegativeButton(R.string.cancel, (d, w) -> { sharedHandled = true; if (photo != null) ChatMedia.delete(this, photo); })
                .setPositiveButton(R.string.send, (d, w) -> {
                    sharedHandled = true;
                    if (photo != null) model.sendPhoto(photo);
                    else { model.draft = text; model.sendText(); }
                }).create();
        confirm.setOnCancelListener(d -> { sharedHandled = true; if (photo != null) ChatMedia.delete(this, photo); });
        confirm.show();
    }
    private void compactComposerIcon(android.widget.ImageButton button) {
        button.setMinimumWidth(0);
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(Ui.dp(this, 3), Ui.dp(this, 12), Ui.dp(this, 3), Ui.dp(this, 12));
        button.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 48)));
    }
    @Override protected void onStart() {
        super.onStart(); if (model == null) return;
        loadingOlder = false; older.setEnabled(true);
        if (Backend.uid().isEmpty()) { finish(); return; }
        chatReady = false;
        chatListener = Backend.db().collection("chats").document(chatId).addSnapshotListener(this, MetadataChanges.INCLUDE, (doc, error) -> {
            if (error != null || doc == null || (!doc.exists() && !doc.getMetadata().isFromCache())) {
                showLoadError("Conversation metadata", error);
                return;
            }
            if (!doc.exists()) return;
            @SuppressWarnings("unchecked") List<String> members = (List<String>) doc.get("members");
            if (members == null || !members.contains(Backend.uid())) { showLoadError("Conversation membership", null); return; }
            selfChat = members.size() == 2 && members.get(0).equals(Backend.uid()) && members.get(1).equals(Backend.uid());
            com.google.firebase.Timestamp previousCutoff = clearedBefore;
            boolean initial = !chatReady;
            clearedBefore = (com.google.firebase.Timestamp) doc.get("clearedBefore." + Backend.uid()); chatReady = true;
            Long hours = doc.getLong("timerHours"); timerHours = hours == null ? 0 : hours.intValue();
            timerIndicator.setVisibility(timerHours > 0 ? View.VISIBLE : View.GONE);
            timerFormatSince = doc.getTimestamp("timerFormatSince");
            if (listener == null || !java.util.Objects.equals(listenerFormatSince, timerFormatSince)) startMessageListener();
            for (String member : members) if (!member.equals(Backend.uid())) { otherUid = member; avatar.load(member, name); presence.listen(member); }
            if (selfChat) { otherUid = Backend.uid(); }
            @SuppressWarnings("unchecked") Map<String, String> names = (Map<String, String>) doc.get("names");
            String fallbackName = names != null && names.get(otherUid) != null ? names.get(otherUid) : name;
            retentionNotice.bind(doc, name);
            if (selfChat) { ((ProfileNameView) title).bindSelf(otherUid, fallbackName, resolved -> {
                name = resolved; avatar.load(otherUid, resolved); retentionNotice.setContactName(resolved);
            }); }
            else ((ProfileNameView) title).bind(otherUid, fallbackName, resolved -> {
                name = resolved; avatar.load(otherUid, resolved); retentionNotice.setContactName(resolved);
            });
            if (initial || !java.util.Objects.equals(previousCutoff, clearedBefore)) {
                merge(java.util.Collections.emptyList());
            }
        });
    }
    private void startMessageListener() {
        if (listener != null) listener.remove(); listenerFormatSince = timerFormatSince;
        Query history = liveHistoryEnd == null ? query().limit(50) : query().endAt(liveHistoryEnd);
        listener = history.addSnapshotListener(this, (snapshot, error) -> {
            if (error != null) { showLoadError("Message history", error); return; }
            if (snapshot == null) return;
            merge(snapshot.getDocuments());
            older.setVisibility(!historyExhausted && (snapshot.size() >= 50 || loaded.size() > 50) ? View.VISIBLE : View.GONE);
            if (!model.busy && !model.failed) { status.setText(R.string.new_conversation); status.setVisibility(loaded.isEmpty() ? View.VISIBLE : View.GONE); }
        });
    }
    private void showLoadError(String source, com.google.firebase.firestore.FirebaseFirestoreException error) {
        if (error != null) android.util.Log.w("ChatActivity", source + ": " + error.getCode());
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.error_chat_loading);
    }
    @Override protected void onResume() { super.onResume(); visibleChat = chatId; ChatNotifications.cancel(this, chatId); SentMessageSound.resume(this, chatId); if (presence != null) presence.resume(); if (messageScroll != null) messageScroll.requestAlignment(); if (messages != null) { messages.post(this::acknowledgeVisible); refreshPendingDeletions(); } }
    @Override public void onWindowFocusChanged(boolean focused) { super.onWindowFocusChanged(focused); if (focused && messages != null) messages.post(this::acknowledgeVisible); }
    @Override protected void onPause() { if (model != null) model.saveDraft(); dismissQuickReactions(); SentMessageSound.pause(); AudioMessageView.stopAll(); visibleChat = null; if (presence != null) presence.pause(); super.onPause(); }
    @Override protected void onStop() { deletionHandler.removeCallbacks(refreshDeletionUndo); if (listener != null) { listener.remove(); listener = null; } if (chatListener != null) { chatListener.remove(); chatListener = null; } super.onStop(); }
    private Query query() {
        Query query = Backend.db().collection("chats").document(chatId).collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .orderBy(com.google.firebase.firestore.FieldPath.documentId(), Query.Direction.DESCENDING);
        if (timerFormatSince != null) query = query.where(com.google.firebase.firestore.Filter.or(
            com.google.firebase.firestore.Filter.lessThan("createdAt", timerFormatSince),
            com.google.firebase.firestore.Filter.equalTo("expired", false)));
        long cutoff = HistoryRetention.cutoff(this);
        return cutoff > 0 ? query.whereGreaterThan("createdAt", new com.google.firebase.Timestamp(new java.util.Date(cutoff))) : query;
    }
    private void contactInfo() {
        if (otherUid.isEmpty()) { toast(R.string.loading); return; }
        ContactProfileDialog.show(this, otherUid, name);
    }
    private void chooseChatTimer() {
        if (!chatReady) { toast(R.string.loading); return; }
        MessageTimerDialog.show(this, chatId, timerHours, () -> { });
    }
    private android.widget.ImageButton headerIcon(int drawable, int description, View.OnClickListener action) {
        android.widget.ImageButton button = Ui.icon(this, drawable, description, action);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Appearance.ripple(this)), null,
                Ui.shape(this, R.color.card, 24)));
        button.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.text_primary)));
        return button;
    }
    private void showChatOptions(View anchor) {
        if (!chatReady) { toast(R.string.loading); return; }
        androidx.appcompat.widget.PopupMenu menu = new androidx.appcompat.widget.PopupMenu(this, anchor);
        menu.getMenu().add(0, 4, 0, R.string.search_hint);
        menu.getMenu().add(0, 1, 1, R.string.chat_timer_title);
        if (!selfChat) menu.getMenu().add(0, 2, 2, R.string.nudge_action).setEnabled(!model.nudgeBusy);
        menu.getMenu().add(0, 3, 3, R.string.clear_chat).setEnabled(!clearingChat);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) chooseChatTimer();
            else if (item.getItemId() == 2) new AlertDialog.Builder(this)
                    .setTitle(R.string.nudge_action).setMessage(getString(R.string.nudge_question, name))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.nudge_action, (dialog, which) -> model.sendNudge()).show();
            else if (item.getItemId() == 3) confirmClearChat();
            else if (item.getItemId() == 4) {
                messageSearch.setVisibility(View.VISIBLE); messageSearch.requestFocus();
                messageSearch.post(() -> {
                    if (!isFinishing() && !isDestroyed() && messageSearch.getVisibility() == View.VISIBLE)
                        ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                                .showSoftInput(messageSearch, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                });
            }
            else return false;
            return true;
        });
        menu.show();
    }
    private void confirmClearChat() {
        if (clearingChat) return;
        new AlertDialog.Builder(this).setTitle(R.string.clear_chat).setMessage(R.string.clear_chat_question)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear_chat, (dialog, which) -> {
                    if (clearingChat) return;
                    clearingChat = true;
                    String owner = Backend.uid();
                    Backend.call("clearConversation", Backend.data("chatId", chatId)).addOnCompleteListener(result -> {
                        clearingChat = false;
                        if (isFinishing() || isDestroyed() || !owner.equals(Backend.uid())) return;
                        if (result.isSuccessful()) { for (DocumentSnapshot message : loaded.values()) { if ("image".equals(message.getString("kind"))) ChatMedia.delete(this, message.getString("mediaId")); if ("audio".equals(message.getString("kind"))) ChatAudio.delete(this, message.getString("mediaId")); } toast(R.string.chat_cleared); }
                        else Toast.makeText(this, Backend.error(this, result.getException()), Toast.LENGTH_LONG).show();
                    });
                }).show();
    }
    private void merge(List<DocumentSnapshot> docs) {
        localHistoryCutoff = HistoryRetention.cutoff(this);
        for (DocumentSnapshot doc : docs) if (doc.getTimestamp("createdAt") != null && (historyCursor == null
            || doc.getTimestamp("createdAt").compareTo(historyCursor.getTimestamp("createdAt")) < 0
            || (doc.getTimestamp("createdAt").equals(historyCursor.getTimestamp("createdAt")) && doc.getId().compareTo(historyCursor.getId()) < 0))) historyCursor = doc;
        if (clearedBefore != null) for (DocumentSnapshot doc : docs) if (doc.getTimestamp("createdAt") != null && doc.getTimestamp("createdAt").compareTo(clearedBefore) <= 0) historyExhausted = true;
        List<String> delivered = new ArrayList<>();
        for (DocumentSnapshot doc : docs) if (!Backend.uid().equals(doc.getString("senderId")) && doc.getTimestamp("deliveredAt") == null && deliveryQueued.add(doc.getId())) delivered.add(doc.getId());
        ReceiptWorker.schedule(chatId, delivered, false);
        for (DocumentSnapshot doc : docs) {
            if ("audio".equals(doc.getString("kind")) && (!visible(doc) || HistoryRetention.expired(doc) || Boolean.TRUE.equals(doc.getBoolean("deletedForAll")))) ChatAudio.delete(this, doc.getString("mediaId"));
            if ("image".equals(doc.getString("kind")) && (HistoryRetention.expired(doc)
                    || Boolean.TRUE.equals(doc.getBoolean("deletedForAll"))
                    || (doc.get("hiddenFor") instanceof List && ((List<?>) doc.get("hiddenFor")).contains(Backend.uid())))) {
                ChatMedia.delete(this, doc.getString("mediaId"));
            }
            if ("image".equals(doc.getString("kind")) && visible(doc)) {
                downloadPhoto(doc, false);
            }
            if (visible(doc)) loaded.put(doc.getId(), doc); else loaded.remove(doc.getId());
        }
        loaded.values().removeIf(doc -> !visible(doc));
        List<DocumentSnapshot> sorted = new ArrayList<>(loaded.values());
        sorted.sort(Comparator.comparing((DocumentSnapshot doc) -> doc.getTimestamp("createdAt")).thenComparing(DocumentSnapshot::getId));
        oldest = historyCursor; renderMessages();
        messages.post(this::acknowledgeVisible);
    }
    private void renderMessages() {
        refreshPendingDeletions();
        if (editToRestore != null && loaded.containsKey(editToRestore.getString("id"))) {
            Bundle saved = editToRestore; editToRestore = null;
            DocumentSnapshot doc = loaded.get(saved.getString("id"));
            if (visible(doc) && canEditMessage(doc)) {
                editSelectedMessage(doc);
                composer.setText(saved.getString("text", "")); composer.setSelection(composer.length());
            }
        }
        if (editingMessageId != null && !savingEdit) {
            DocumentSnapshot doc = loaded.get(editingMessageId);
            if (doc == null || !visible(doc) || !canEditMessage(doc)) cancelMessageEdit();
        }
        if (!selectedMessages.isEmpty()) {
            selectedMessages.removeIf(id -> !loaded.containsKey(id) || !visible(loaded.get(id)));
            updateSelectionHeader();
        }
        List<DocumentSnapshot> result = new ArrayList<>(loaded.values());
        result.removeIf(doc -> animatingOutgoing.contains(doc.getId()));
        String needle = searchable(messageQuery.trim());
        messageScroll.search(!needle.isEmpty());
        result.removeIf(doc -> HistoryRetention.expired(doc) || (!needle.isEmpty() && (Boolean.TRUE.equals(doc.getBoolean("deletedForAll")) || !searchable(doc.getString("text")).contains(needle))));
        result.sort(Comparator.comparing((DocumentSnapshot doc) -> doc.getTimestamp("createdAt")).thenComparing(DocumentSnapshot::getId));
        java.util.List<MessageAdapter.Notice> pending = new java.util.ArrayList<>();
        for (org.json.JSONObject item : OutgoingQueue.items(this, Backend.uid(), chatId)) {
            String id = item.optString("id");
            if (loaded.containsKey(id) && !animatingOutgoing.contains(id)) { OutgoingQueue.remove(this, Backend.uid(), id); continue; }
            boolean limited = "failed".equals(item.optString("state")) && "resource-exhausted".equals(item.optString("error"));
            int limitText = "audio".equals(item.optString("kind")) ? R.string.audio_daily_limit : "image".equals(item.optString("kind")) ? R.string.photo_daily_limit : R.string.message_daily_limit;
            String state = limited ? getString(limitText) : "failed".equals(item.optString("state")) ? "Não foi possível enviar" : animatingOutgoing.contains(id) ? "" : "sent".equals(item.optString("state")) ? "Enviada ✓" : hasInternet() ? "" : getString(R.string.outgoing_waiting);
            MessageAdapter.Notice notice = new MessageAdapter.Notice("outgoing:" + id, item.optString("text"), state, item.optLong("time"), () -> {
                if (!"failed".equals(item.optString("state"))) return;
                new AlertDialog.Builder(this).setMessage(limited ? limitText : R.string.error_send)
                        .setPositiveButton(R.string.retry, (dialog, which) -> OutgoingQueue.retry(this, Backend.uid(), item))
                        .setNegativeButton(R.string.discard, (dialog, which) -> OutgoingQueue.remove(this, Backend.uid(), id)).show();
            });
            if ("audio".equals(item.optString("kind"))) notice.audio(chatId, id, ChatAudio.recordedDuration(this, id));
            if ("image".equals(item.optString("kind"))) notice.photo(id);
            pending.add(notice);
        }
        adapter.setOutgoing(pending);
        adapter.submit(result, needle.isEmpty()); searchSummary.setVisibility(needle.isEmpty() ? View.GONE : View.VISIBLE);
        searchSummary.setText(getString(R.string.search_loaded_results, result.size()));
        messages.post(this::acknowledgeVisible);
    }
    private static String searchable(String text) {
        return java.text.Normalizer.normalize(text == null ? "" : text, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(java.util.Locale.ROOT);
    }
    private boolean hasInternet() {
        android.net.ConnectivityManager manager = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (manager == null) return false;
        android.net.Network network = manager.getActiveNetwork();
        android.net.NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
        return capabilities != null && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    @Override protected void onDestroy() {
        deletionHandler.removeCallbacks(refreshDeletionUndo);
        if (model != null) model.onNewOutgoing = null;
        if (outgoingReceiverRegistered) unregisterReceiver(outgoingReceiver);
        if (messageScroll != null) messageScroll.close();
        if (presence != null) presence.pause();
        super.onDestroy();
    }
    private final android.content.BroadcastReceiver outgoingReceiver = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, android.content.Intent intent) {
            if (messageScroll != null && adapter != null) renderMessages();
        }
    };
    private boolean visible(DocumentSnapshot doc) {
        @SuppressWarnings("unchecked") List<String> hidden = (List<String>) doc.get("hiddenFor");
        com.google.firebase.Timestamp created = doc.getTimestamp("createdAt");
        return (hidden == null || !hidden.contains(Backend.uid()))
            && !HistoryRetention.expired(doc)
            && (localHistoryCutoff == 0 || (created != null && created.toDate().getTime() > localHistoryCutoff))
            && (clearedBefore == null || (created != null && created.compareTo(clearedBefore) > 0));
    }
    @Override protected void onHistoryRetentionChanged() {
        if (model != null && messages != null && chatReady) {
            merge(java.util.Collections.emptyList());
            if (oldest == null) older.setVisibility(View.GONE);
            updateSendState();
        }
    }
    private void messageActions(DocumentSnapshot doc) {
        if (pendingDeletionIds.contains(doc.getId()) || editingMessageId != null || deletingSelection || HistoryRetention.expired(doc) || !visible(doc)) return;
        if (selectedMessages.isEmpty()) { closeEmojiPanel(); AudioMessageView.stopAll(); }
        if (!selectedMessages.remove(doc.getId())) selectedMessages.add(doc.getId());
        updateSelectionHeader();
    }
    private List<DocumentSnapshot> selectedDocuments() {
        List<DocumentSnapshot> docs = new ArrayList<>();
        for (String id : selectedMessages) {
            DocumentSnapshot doc = loaded.get(id);
            if (doc != null && visible(doc) && !HistoryRetention.expired(doc)) docs.add(doc);
        }
        docs.sort(Comparator.comparing((DocumentSnapshot doc) -> doc.getTimestamp("createdAt"), Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(DocumentSnapshot::getId));
        return docs;
    }
    private void clearMessageSelection() { selectedMessages.clear(); updateSelectionHeader(); }
    private boolean canEditMessage(DocumentSnapshot doc) {
        if (pendingDeletionIds.contains(doc.getId())) return false;
        String kind = doc.getString("kind");
        return Backend.uid().equals(doc.getString("senderId")) && canCopyMessage(doc)
                && !"nudge".equals(kind) && !"image".equals(kind) && !"audio".equals(kind);
    }
    private void selectionButton(int icon, int label, View.OnClickListener action) {
        android.widget.ImageButton button = headerIcon(icon, label, action);
        button.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.message_selection_text)));
        button.setPadding(Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12));
        button.setEnabled(!deletingSelection);
        chatHeader.addView(button, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 48)));
    }
    private void updateSelectionHeader() {
        if (chatHeader == null || adapter == null) return;
        if (selectedMessages.size() != 1 || deletingSelection) dismissQuickReactions();
        messages.post(this::updateQuickReactions);
        adapter.setSelected(selectedMessages);
        chatHeader.removeAllViews();
        chatHeader.setTouchDelegate(null);
        if (selectedMessages.isEmpty()) {
            chatHeader.setBackground(new SoftGlowBackground(this));
            for (View view : normalHeader) chatHeader.addView(view); return;
        }
        chatHeader.setBackgroundColor(getColor(R.color.message_selection_toolbar));
        selectionButton(R.drawable.ic_back, R.string.cancel, view -> clearMessageSelection());
        TextView count = Ui.text(this, String.valueOf(selectedMessages.size()), 20, true);
        count.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.NORMAL);
        count.setTextColor(getColor(R.color.message_selection_text));
        count.setSingleLine(true); count.setContentDescription(getString(R.string.selected_messages_count, selectedMessages.size()));
        chatHeader.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        List<DocumentSnapshot> docs = selectedDocuments();
        if (docs.size() == 1 && canReply(docs.get(0))) selectionButton(R.drawable.ic_message_reply, R.string.reply_message, view -> {
            DocumentSnapshot doc = docs.get(0); clearMessageSelection(); beginReply(doc);
        });
        if (!docs.isEmpty() && docs.stream().noneMatch(doc -> Boolean.TRUE.equals(doc.getBoolean("deletedForAll")))) {
            selectionButton(R.drawable.ic_emoji, R.string.react_message, view -> {
                List<DocumentSnapshot> targets = selectedDocuments();
                if (targets.isEmpty()) return;
                String reaction = currentReaction(targets.get(0));
                for (DocumentSnapshot target : targets) if (!java.util.Objects.equals(reaction, currentReaction(target))) { reaction = null; break; }
                LinearLayout picker = Ui.row(this); picker.setGravity(Gravity.CENTER);
                picker.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14));
                AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.Theme_Falai_SelectionDialog)
                        .setView(picker).setNegativeButton(R.string.cancel, null);
                if (targets.stream().anyMatch(doc -> currentReaction(doc) != null))
                    builder.setNeutralButton(R.string.remove_reaction, (dialog, which) -> reactToSelection(targets, null));
                AlertDialog dialog = builder.create();
                clearMessageSelection();
                populateReactionPicker(picker, reaction, dialog::dismiss, emoji -> reactToSelection(targets, emoji));
                dialog.show();
            });
        }
        if (docs.size() == 1 && canEditMessage(docs.get(0))) {
            DocumentSnapshot selected = docs.get(0);
            selectionButton(R.drawable.ic_edit, R.string.edit_message, view -> {
                DocumentSnapshot doc = loaded.get(selected.getId());
                if (doc == null || !visible(doc) || !canEditMessage(doc)) { toast(R.string.selection_changed); return; }
                clearMessageSelection(); editSelectedMessage(doc);
            });
        }
        if (!docs.isEmpty() && docs.stream().allMatch(this::canCopyMessage)) selectionButton(R.drawable.ic_message_copy, R.string.copy_message, view -> {
            List<String> text = new ArrayList<>(); for (DocumentSnapshot doc : selectedDocuments()) if (canCopyMessage(doc)) text.add(doc.getString("text"));
            android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
            if (clipboard != null && !text.isEmpty()) {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.app_name), android.text.TextUtils.join("\n", text)));
                if (android.os.Build.VERSION.SDK_INT < 33) toast(R.string.message_copied);
            }
            clearMessageSelection();
        });
        if (!docs.isEmpty() && docs.stream().noneMatch(doc -> Boolean.TRUE.equals(doc.getBoolean("deletedForAll"))))
            selectionButton(R.drawable.ic_message_share, R.string.share_content, view -> shareSelectedMessages());
        selectionButton(R.drawable.ic_recording_delete, R.string.delete_selected_messages, view -> deleteSelectedMessages());
    }

    private void deleteSelectedMessages() {
        List<DocumentSnapshot> docs = selectedDocuments();
        if (deletingSelection || docs.isEmpty()) return;
        boolean allMine = docs.stream().allMatch(doc -> Backend.uid().equals(doc.getString("senderId")) && !Boolean.TRUE.equals(doc.getBoolean("deletedForAll")));
        LinearLayout content = Ui.column(this);
        content.setPadding(Ui.dp(this, 24), Ui.dp(this, 24), Ui.dp(this, 12), Ui.dp(this, 8));
        TextView question = Ui.text(this, getResources().getQuantityString(R.plurals.delete_messages_question, docs.size(), docs.size()), 16, false);
        question.setTextColor(getColor(R.color.message_selection_text));
        question.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.NORMAL);
        question.setPadding(0, 0, Ui.dp(this, 12), Ui.dp(this, 16));
        content.addView(question, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.Theme_Falai_SelectionDialog).setView(content).create();
        if (allMine) deleteConfirmationAction(content, R.string.delete_for_all, () -> {
            dialog.dismiss(); performSelectedDeletion(docs, "all");
        });
        deleteConfirmationAction(content, R.string.delete_for_me, () -> {
            dialog.dismiss(); performSelectedDeletion(docs, "self");
        });
        deleteConfirmationAction(content, R.string.cancel, dialog::dismiss);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(
                Math.min(Ui.dp(this, 400), getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 48)), -2);
    }
    private void deleteConfirmationAction(LinearLayout content, int label, Runnable action) {
        TextView button = Ui.text(this, getString(label), 14, false);
        button.setTextColor(getColor(R.color.message_selection_accent));
        button.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        button.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        button.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        button.setMinHeight(Ui.dp(this, 48)); button.setFocusable(true); button.setClickable(true);
        button.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x2000A884), null, Ui.shape(this, R.color.message_selection_dialog, 8)));
        button.setOnClickListener(view -> action.run());
        content.addView(button, new LinearLayout.LayoutParams(-1, -2));
    }
    private void refreshPendingDeletions() {
        if (deletionUndoHost == null || adapter == null || !Backend.ready() || Backend.uid().isEmpty()) return;
        if (!getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return;
        deletionHandler.removeCallbacks(refreshDeletionUndo);
        String owner = Backend.uid();
        if (PendingDeletion.reconcile(this, owner, chatId, loaded) > 0) toast(R.string.selection_partial_failure);
        pendingDeletionIds = PendingDeletion.pendingIds(this, owner, chatId);
        adapter.setPendingDeletions(pendingDeletionIds);
        deletionUndoHost.removeAllViews();
        long now = System.currentTimeMillis(), nextDeadline = Long.MAX_VALUE;
        for (org.json.JSONObject job : PendingDeletion.items(this, owner, chatId)) {
            long deadline = job.optLong("deadline");
            if (!"pending".equals(job.optString("status")) || deadline <= now) continue;
            org.json.JSONArray targets = job.optJSONArray("targets");
            if (targets == null || targets.length() == 0) continue;
            nextDeadline = Math.min(nextDeadline, deadline);
            LinearLayout bar = Ui.row(this); bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
            bar.setBackground(Ui.shape(this, R.color.message_selection_dialog, 16));
            TextView label = Ui.text(this, getResources().getQuantityString(R.plurals.undo_delete_notice, targets.length(), targets.length()), 14, false);
            label.setTextColor(getColor(R.color.message_selection_text));
            bar.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            TextView undo = Ui.text(this, getString(R.string.undo_delete), 14, true);
            undo.setTextColor(getColor(R.color.message_selection_accent));
            undo.setGravity(Gravity.CENTER); undo.setMinHeight(Ui.dp(this, 48));
            undo.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
            undo.setFocusable(true); undo.setContentDescription(getString(R.string.undo_delete_description));
            undo.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Appearance.ripple(this)), null, Ui.shape(this, R.color.message_selection_dialog, 12)));
            String jobId = job.optString("id");
            undo.setOnClickListener(view -> {
                if (!PendingDeletion.undo(this, owner, jobId, System.currentTimeMillis())) toast(R.string.undo_delete_expired);
                refreshPendingDeletions();
            });
            bar.addView(undo, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = Ui.dp(this, 4); params.bottomMargin = Ui.dp(this, 4);
            deletionUndoHost.addView(bar, params);
        }
        deletionUndoHost.setVisibility(deletionUndoHost.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        if (nextDeadline != Long.MAX_VALUE) deletionHandler.postDelayed(refreshDeletionUndo, Math.max(1, nextDeadline - now + 1));
    }
    private void performSelectedDeletion(List<DocumentSnapshot> docs, String scope) {
        if (deletingSelection) return;
                for (DocumentSnapshot doc : docs) {
                    DocumentSnapshot current = loaded.get(doc.getId());
                    if (current == null || pendingDeletionIds.contains(doc.getId()) || !visible(current) || HistoryRetention.expired(current)
                            || ("all".equals(scope) && (!Backend.uid().equals(current.getString("senderId")) || Boolean.TRUE.equals(current.getBoolean("deletedForAll"))))) {
                        toast(R.string.selection_changed); return;
                    }
                }
                if ("all".equals(scope)) {
                    if (PendingDeletion.stage(this, Backend.uid(), chatId, docs) == null) { toast(R.string.selection_partial_failure); return; }
                    AudioMessageView.stopAll(); clearMessageSelection(); refreshPendingDeletions(); return;
                }
                deletingSelection = true; updateSelectionHeader();
                String owner = Backend.uid(); java.util.Set<String> failed = new java.util.LinkedHashSet<>();
                com.google.android.gms.tasks.Task<Void> chain = com.google.android.gms.tasks.Tasks.forResult(null);
                for (DocumentSnapshot doc : docs) chain = chain.continueWithTask(ignored -> {
                    if (!owner.equals(Backend.uid())) { failed.add(doc.getId()); return com.google.android.gms.tasks.Tasks.forResult(null); }
                    return Backend.call("deleteMessage", Backend.data("chatId", chatId, "messageId", doc.getId(), "scope", scope)).continueWith(done -> {
                        if (!done.isSuccessful()) failed.add(doc.getId());
                        else if ("audio".equals(doc.getString("kind"))) ChatAudio.delete(this, doc.getString("mediaId"));
                        else if ("image".equals(doc.getString("kind"))) ChatMedia.delete(this, doc.getString("mediaId"));
                        return (Void) null;
                    });
                });
                chain.addOnCompleteListener(this, done -> {
                    deletingSelection = false; selectedMessages.clear();
                    if (owner.equals(Backend.uid())) selectedMessages.addAll(failed);
                    updateSelectionHeader(); if (!failed.isEmpty()) toast(R.string.selection_partial_failure);
                });
    }
    private void shareSelectedMessages() {
        List<DocumentSnapshot> docs = selectedDocuments();
        if (docs.isEmpty()) return;
        if (docs.size() == 1) { clearMessageSelection(); shareMessage(docs.get(0)); return; }
        com.google.android.gms.tasks.Tasks.call(ContactsRepository.IO, () -> {
            ArrayList<android.net.Uri> streams = new ArrayList<>(); List<String> texts = new ArrayList<>();
            java.util.Set<String> types = new java.util.HashSet<>();
            for (DocumentSnapshot doc : docs) {
                if (HistoryRetention.expired(doc) || Boolean.TRUE.equals(doc.getBoolean("deletedForAll"))) throw new java.io.IOException("expired");
                String content = doc.getString("text"), kind = doc.getString("kind"); int gif = GifCatalog.index(content);
                java.io.File file = null;
                if ("audio".equals(kind)) { file = ChatAudio.file(this, doc.getString("mediaId")); types.add("audio/aac"); }
                else if ("image".equals(kind)) { file = ChatMedia.file(this, doc.getString("mediaId")); types.add("image/jpeg"); }
                else if (gif >= 0) {
                    java.io.File folder = new java.io.File(getCacheDir(), "shared");
                    if (!folder.isDirectory() && !folder.mkdirs()) throw new java.io.IOException("storage");
                    file = new java.io.File(folder, "animation-" + gif + ".gif");
                    try (java.io.InputStream input = getResources().openRawResource(GifCatalog.FILES[gif]); java.io.FileOutputStream output = new java.io.FileOutputStream(file)) {
                        byte[] buffer = new byte[8192]; int count; while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                    } types.add("image/gif");
                } else if (content != null) texts.add(content);
                if (file != null) {
                    if (!file.isFile()) throw new java.io.IOException("media-missing");
                    streams.add(androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".chatmedia", file));
                } else if ("image".equals(kind) || "audio".equals(kind)) throw new java.io.IOException("media-missing");
            }
            Intent share = new Intent(streams.isEmpty() ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
            String type = streams.isEmpty() ? "text/plain" : types.size() == 1 ? types.iterator().next() : types.stream().allMatch(t -> t.startsWith("image/")) ? "image/*" : "*/*";
            share.setType(type);
            if (!texts.isEmpty()) share.putExtra(Intent.EXTRA_TEXT, android.text.TextUtils.join("\n", texts));
            if (!streams.isEmpty()) {
                share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                android.content.ClipData clip = android.content.ClipData.newRawUri("media", streams.get(0));
                for (int i = 1; i < streams.size(); i++) clip.addItem(new android.content.ClipData.Item(streams.get(i)));
                share.setClipData(clip);
            }
            return share;
        }).addOnCompleteListener(this, task -> {
            if (!task.isSuccessful()) { toast(R.string.share_photo_download); return; }
            for (DocumentSnapshot doc : docs) if (!loaded.containsKey(doc.getId()) || !visible(loaded.get(doc.getId())) || HistoryRetention.expired(loaded.get(doc.getId())) || Boolean.TRUE.equals(loaded.get(doc.getId()).getBoolean("deletedForAll"))) { toast(R.string.selection_changed); return; }
            clearMessageSelection(); startActivity(Intent.createChooser(task.getResult(), getString(R.string.share_content)));
        });
    }
    private void editSelectedMessage(DocumentSnapshot doc) {
        if (model.busy || model.pendingId != null || !canEditMessage(doc)) return;
        closeEmojiPanel(); presence.stopTyping(); AudioMessageView.stopAll();
        editingMessageId = doc.getId();
        replyPreview.setVisibility(View.GONE);
        editHiddenViews.clear();
        for (int i = 0; i < inputBar.getChildCount(); i++) {
            View child = inputBar.getChildAt(i);
            if (child != composer && child != emojiButton) {
                editHiddenViews.put(child, child.getVisibility()); child.setVisibility(View.GONE);
            }
        }
        chatHeader.removeAllViews(); chatHeader.setTouchDelegate(null);
        chatHeader.setBackgroundColor(getColor(R.color.message_selection_toolbar));
        selectionButton(R.drawable.ic_back, R.string.cancel, view -> cancelMessageEdit());
        TextView heading = Ui.text(this, getString(R.string.edit_message_title), 20, false);
        heading.setTextColor(getColor(R.color.message_selection_text));
        chatHeader.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        messageBackgroundBeforeEdit = messages.getBackground();
        messages.setBackgroundColor(0x88000000);
        adapter.setEditing(editingMessageId);
        composer.setText(doc.getString("text")); composer.setSelection(composer.length());
        composer.requestFocus(); updateComposerAction();
        composer.post(() -> ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .showSoftInput(composer, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
    }
    private void cancelMessageEdit() {
        if (savingEdit) return;
        editToRestore = null;
        editingMessageId = null;
        closeEmojiPanel();
        for (Map.Entry<View, Integer> entry : editHiddenViews.entrySet()) entry.getKey().setVisibility(entry.getValue());
        editHiddenViews.clear();
        messages.setBackground(messageBackgroundBeforeEdit); adapter.setEditing(null);
        composer.setError(null); composer.setText(model.draft); composer.setSelection(composer.length());
        updateSelectionHeader(); updateSendState();
    }
    private void saveMessageEdit() {
        if (savingEdit || editingMessageId == null) return;
        DocumentSnapshot doc = loaded.get(editingMessageId);
        if (doc == null || !visible(doc) || !canEditMessage(doc)) {
            cancelMessageEdit(); toast(R.string.selection_changed); return;
        }
        String text = composer.getText().toString().trim();
        if (text.isEmpty()) return;
        if (text.length() > 4000) { composer.setError(getString(R.string.message_too_long)); return; }
        if (text.equals(doc.getString("text"))) { cancelMessageEdit(); return; }
        savingEdit = true; updateSendState();
        Backend.call("editMessage", Backend.data("chatId", chatId, "messageId", editingMessageId, "text", text))
                .addOnCompleteListener(this, task -> {
                    savingEdit = false;
                    if (task.isSuccessful()) cancelMessageEdit();
                    else { updateSendState(); Toast.makeText(this, Backend.error(this, task.getException()), Toast.LENGTH_LONG).show(); }
                });
    }
    private boolean canCopyMessage(DocumentSnapshot doc) {
        if (pendingDeletionIds.contains(doc.getId())) return false;
        if (HistoryRetention.expired(doc) || Boolean.TRUE.equals(doc.getBoolean("deletedForAll"))) return false;
        String kind = doc.getString("kind"), content = doc.getString("text");
        return (kind == null || kind.isEmpty() || "message".equals(kind))
                && content != null && !content.trim().isEmpty() && GifCatalog.index(content) < 0;
    }
    private void copyMessage(DocumentSnapshot selected) {
        DocumentSnapshot current = loaded.get(selected.getId());
        if (current == null || !canCopyMessage(current)) return;
        android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.app_name), current.getString("text")));
        // Android 13+ already confirms a clipboard copy with its system overlay.
        if (android.os.Build.VERSION.SDK_INT < 33) toast(R.string.message_copied);
    }
    private void shareMessage(DocumentSnapshot doc) {
        if (HistoryRetention.expired(doc) || Boolean.TRUE.equals(doc.getBoolean("deletedForAll"))) return;
        String content = doc.getString("text");
        int gif = GifCatalog.index(content);
        boolean photo = "image".equals(doc.getString("kind"));
        boolean audio = "audio".equals(doc.getString("kind"));
        if (!photo && !audio && gif < 0) {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content), getString(R.string.share_content))); return;
        }
        com.google.android.gms.tasks.Tasks.call(ContactsRepository.IO, () -> {
            java.io.File file;
            if (photo || audio) {
                file = audio ? ChatAudio.file(getApplicationContext(), doc.getString("mediaId")) : ChatMedia.file(getApplicationContext(), doc.getString("mediaId"));
                if (file == null || !file.isFile()) throw new java.io.IOException("photo-unavailable");
            } else {
                java.io.File folder = new java.io.File(getCacheDir(), "shared");
                if (!folder.isDirectory() && !folder.mkdirs()) throw new java.io.IOException("storage-unavailable");
                file = new java.io.File(folder, "animation-" + gif + ".gif");
                try (java.io.InputStream input = getResources().openRawResource(GifCatalog.FILES[gif]);
                     java.io.FileOutputStream output = new java.io.FileOutputStream(file)) {
                    byte[] buffer = new byte[8192]; int count; while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                }
            }
            return androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".chatmedia", file);
        }).addOnCompleteListener(this, task -> {
            if (!task.isSuccessful()) { toast(R.string.share_photo_download); return; }
            if (HistoryRetention.expired(doc)) return;
            android.net.Uri uri = task.getResult();
            Intent share = new Intent(Intent.ACTION_SEND).setType(audio ? "audio/aac" : photo ? "image/jpeg" : "image/gif")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(android.content.ClipData.newRawUri("media", uri));
            startActivity(Intent.createChooser(share, getString(R.string.share_content)));
        });
    }
    private void beginReply(DocumentSnapshot doc) {
        if (!canReply(doc)) return;
        Bundle reply = new Bundle();
        reply.putString("id", doc.getId());
        reply.putString("sender", doc.getString("senderId"));
        reply.putString("kind", doc.getString("kind"));
        if (doc.getTimestamp("expiresAt") == null) reply.putString("text", doc.getString("text"));
        model.reply = reply;
        model.changed();
        composer.requestFocus();
        composer.post(() -> ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .showSoftInput(composer, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
    }
    private boolean canReply(DocumentSnapshot doc) {
        return !pendingDeletionIds.contains(doc.getId()) && model.pendingId == null && !Boolean.TRUE.equals(doc.getBoolean("deletedForAll"))
                && !HistoryRetention.expired(doc);
    }
    private void renderReplyPreview() {
        replyPreview.removeAllViews();
        Bundle reply = model.reply;
        replyPreview.setVisibility(reply == null ? View.GONE : View.VISIBLE);
        if (reply == null) return;
        String id = reply.getString("id");
        DocumentSnapshot original = loaded.get(id);
        String text = original == null ? reply.getString("text") : original.getString("text");
        boolean mine = Backend.uid().equals(reply.getString("sender"));
        LinearLayout quote = MessageAdapter.quoteView(this, mine ? getString(R.string.reply_you) : name,
                MessageAdapter.quoteText(this, reply.getString("kind"), text, mine, original));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginStart(Ui.dp(this, 4));
        replyPreview.addView(quote, params);
        TextView close = Ui.text(this, "×", 24, true);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription(getString(R.string.cancel_reply));
        close.setEnabled(model.pendingId == null);
        close.setOnClickListener(view -> { model.reply = null; model.changed(); });
        replyPreview.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    }
    private void jumpToMessage(String id) {
        messageScroll.browseHistory();
        if (adapter.scrollToMessage(messages, id)) return;
        if (loaded.containsKey(id) && !messageQuery.isEmpty() && messageSearch != null) {
            messageSearch.setText("");
            if (adapter.scrollToMessage(messages, id)) return;
        }
        toast(older.getVisibility() == View.VISIBLE ? R.string.reply_load_older : R.string.reply_unavailable);
    }
    private String currentReaction(DocumentSnapshot doc) {
        Object values = doc.get("reactions");
        Object current = values instanceof java.util.Map ? ((java.util.Map<?, ?>) values).get(Backend.uid()) : null;
        return current instanceof String ? (String) current : null;
    }
    private void populateReactionPicker(LinearLayout picker, String current, Runnable close, java.util.function.Consumer<String> react) {
        for (int index = 0; index < REACTIONS.length; index++) {
            String emoji = REACTIONS[index];
            boolean selected = emoji.equals(current);
            TextView option = Ui.text(this, emoji, 23, false);
            option.setGravity(Gravity.CENTER);
            option.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(Appearance.ripple(this)),
                    Ui.shape(this, selected ? R.color.action_green_soft : R.color.message_selection_dialog, 24), null));
            option.setSelected(selected);
            option.setFocusable(true);
            option.setContentDescription(getString(REACTION_NAMES[index]));
            option.setOnClickListener(view -> {
                close.run();
                react.accept(selected ? null : emoji);
            });
            picker.addView(option, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        }
        TextView more = Ui.text(this, "+", 23, true);
        more.setGravity(Gravity.CENTER);
        more.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Appearance.ripple(this)),
                Ui.shape(this, R.color.action_green_soft, 24), null));
        more.setFocusable(true);
        more.setContentDescription(getString(R.string.more_reactions));
        more.setOnClickListener(view -> {
            close.run();
            EmojiPicker.show(this, emoji -> react.accept(emoji.equals(current) ? null : emoji));
        });
        picker.addView(more, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
    }
    private void reactToSelection(List<DocumentSnapshot> targets, String emoji) {
        for (DocumentSnapshot selected : targets) {
            DocumentSnapshot doc = loaded.get(selected.getId());
            if (doc == null || !visible(doc) || HistoryRetention.expired(doc) || Boolean.TRUE.equals(doc.getBoolean("deletedForAll"))) {
                toast(R.string.selection_changed); return;
            }
        }
        clearMessageSelection();
        for (DocumentSnapshot selected : targets) saveReaction(loaded.get(selected.getId()), emoji);
    }
    private void dismissQuickReactions() {
        if (quickReactions != null) quickReactions.dismiss();
        quickReactions = null; quickReactionKey = null;
    }
    private void updateQuickReactions() {
        if (messages == null || isFinishing() || isDestroyed() || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                || selectedMessages.size() != 1 || deletingSelection || editingMessageId != null) { dismissQuickReactions(); return; }
        List<DocumentSnapshot> docs = selectedDocuments();
        if (docs.size() != 1 || Boolean.TRUE.equals(docs.get(0).getBoolean("deletedForAll"))) { dismissQuickReactions(); return; }
        DocumentSnapshot doc = docs.get(0);
        RecyclerView.ViewHolder holder = messages.findViewHolderForAdapterPosition(adapter.findPosition(doc.getId()));
        if (holder == null || !holder.itemView.isShown()) { dismissQuickReactions(); return; }
        int[] row = new int[2], list = new int[2], header = new int[2];
        holder.itemView.getLocationInWindow(row); messages.getLocationInWindow(list); chatHeader.getLocationInWindow(header);
        int top = Math.max(list[1], header[1] + chatHeader.getHeight()) + Ui.dp(this, 4);
        int bottom = list[1] + messages.getHeight() - Ui.dp(this, 4);
        int height = Ui.dp(this, 56);
        if (row[1] + holder.itemView.getHeight() <= top || row[1] >= bottom || bottom - top < height) { dismissQuickReactions(); return; }
        int width = Math.min(Ui.dp(this, 344), messages.getWidth() - Ui.dp(this, 16));
        if (width <= 0) return;
        int x = list[0] + (Backend.uid().equals(doc.getString("senderId")) ? messages.getWidth() - width - Ui.dp(this, 8) : Ui.dp(this, 8));
        int y = row[1] - height - Ui.dp(this, 6);
        if (y < top) y = row[1] + holder.itemView.getHeight() + Ui.dp(this, 6);
        y = Math.max(top, Math.min(y, bottom - height));
        String current = currentReaction(doc), key = doc.getId() + ":" + current;
        if (quickReactions == null || !key.equals(quickReactionKey)) {
            dismissQuickReactions();
            LinearLayout picker = Ui.row(this); picker.setGravity(Gravity.CENTER);
            picker.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
            picker.setBackground(Ui.shape(this, R.color.message_selection_dialog, 28));
            populateReactionPicker(picker, current, this::clearMessageSelection, emoji -> reactToSelection(docs, emoji));
            quickReactions = new android.widget.PopupWindow(picker, width, height, false);
            quickReactions.setBackgroundDrawable(Ui.shape(this, R.color.message_selection_dialog, 28));
            quickReactions.setElevation(Ui.dp(this, 6));
            quickReactions.setInputMethodMode(android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED);
            quickReactions.setOutsideTouchable(false);
            quickReactionKey = key;
            quickReactions.showAtLocation(messages, Gravity.TOP | Gravity.LEFT, x, y);
        } else quickReactions.update(x, y, width, height);
    }
    private void saveReaction(DocumentSnapshot doc, String emoji) {
        if (!reacting.add(doc.getId())) return;
        if (emoji == null && currentReaction(doc) != null) {
            RecyclerView.ViewHolder holder = messages.findViewHolderForAdapterPosition(adapter.findPosition(doc.getId()));
            if (holder instanceof MessageAdapter.Holder && ((MessageAdapter.Holder) holder).reactions != null) {
                Object values = doc.get("reactions");
                boolean last = values instanceof java.util.Map && ((java.util.Map<?, ?>) values).size() == 1;
                ReactionBurst.remove(((MessageAdapter.Holder) holder).reactions, last);
            }
        }
        if (emoji != null && !emoji.equals(currentReaction(doc))) adapter.expectReactionAnimation(doc.getId(), emoji);
        Backend.call("setMessageReaction", Backend.data("chatId", chatId, "messageId", doc.getId(),
                "emoji", emoji == null ? org.json.JSONObject.NULL : emoji)).addOnCompleteListener(task -> {
            reacting.remove(doc.getId());
            if (!task.isSuccessful()) {
                adapter.cancelReactionAnimation(doc.getId(), emoji);
                if (emoji == null) {
                    RecyclerView.ViewHolder holder = messages.findViewHolderForAdapterPosition(adapter.findPosition(doc.getId()));
                    if (holder instanceof MessageAdapter.Holder && ((MessageAdapter.Holder) holder).reactions != null) {
                        View badge = ((MessageAdapter.Holder) holder).reactions;
                        badge.animate().cancel(); badge.setAlpha(1f); badge.setScaleX(1f); badge.setScaleY(1f);
                    }
                }
            }
            if (!task.isSuccessful() && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                Toast.makeText(this, Backend.error(this, task.getException()), Toast.LENGTH_LONG).show();
            }
        });
    }
    private void acknowledgeVisible() {
        if (!chatId.equals(visibleChat) || !hasWindowFocus() || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return;
        List<String> read = new ArrayList<>();
        int first = layoutManager.findFirstVisibleItemPosition(), last = layoutManager.findLastVisibleItemPosition();
        for (int position = Math.max(0, first); position <= last; position++) {
            DocumentSnapshot doc = adapter.at(position);
            if (doc != null && !HistoryRetention.expired(doc) && !Backend.uid().equals(doc.getString("senderId")) && doc.getTimestamp("readAt") == null && readQueued.add(doc.getId())) read.add(doc.getId());
        }
        ChatNotifications.cancel(this, chatId); ReceiptWorker.schedule(chatId, read, true);
    }
    private void loadOlder() {
        if (loadingOlder || oldest == null) return;
        messageScroll.browseHistory();
        loadingOlder = true; older.setEnabled(false);
        int before = adapter.getItemCount(), position = layoutManager.findFirstVisibleItemPosition();
        query().startAfter(oldest).limit(50).get().addOnCompleteListener(this, task -> {
            loadingOlder = false; older.setEnabled(true);
            if (!task.isSuccessful()) { toast(R.string.error_connection); return; }
            merge(task.getResult().getDocuments());
            if (historyCursor != null && !java.util.Objects.equals(historyCursor, liveHistoryEnd)) {
                liveHistoryEnd = historyCursor;
                startMessageListener();
            }
            layoutManager.scrollToPositionWithOffset(Math.max(0, position + adapter.getItemCount() - before), 0);
            historyExhausted = task.getResult().size() < 50; older.setVisibility(historyExhausted ? View.GONE : View.VISIBLE);
        });
    }
    private void updateSendState() {
        updateComposerAction();
        if (model.nudgeNotice != 0) { toast(model.nudgeNotice); model.nudgeNotice = 0; }
        Ui.enable(composerRow, !savingEdit && !model.busy && model.pendingId == null); retryRow.setVisibility(model.failed ? View.VISIBLE : View.GONE);
        Ui.enable(emojiPanelHost, !savingEdit && !model.busy && model.pendingId == null);
        if (editingMessageId == null) {
            if (!composer.getText().toString().equals(model.draft)) composer.setText(model.draft);
            renderReplyPreview();
        } else {
            replyPreview.setVisibility(View.GONE);
            sendButton.setEnabled(!savingEdit && !composer.getText().toString().trim().isEmpty());
        }
        if (model.busy) { status.setVisibility(View.VISIBLE); status.setText(R.string.sending); }
        else if (model.failed) { status.setVisibility(View.VISIBLE); status.setText(model.sendError == 0 ? R.string.error_send : model.sendError); }
        else { status.setVisibility(loaded.isEmpty() ? View.VISIBLE : View.GONE); status.setText(R.string.new_conversation); }
    }
    private void choosePhoto() {
        if (!chatReady || model.busy || model.pendingId != null) { toast(R.string.photo_wait); return; }
        closeEmojiPanel();
        photoPicker.launch("image/*");
    }
    private void updateComposerAction() {
        if (sendButton == null || composer == null) return;
        if (audioRecorder != null && audioRecorder.recording()) return;
        if (editingMessageId != null) {
            sendButton.setImageResource(R.drawable.ic_confirm_edit);
            sendButton.setContentDescription(getString(R.string.save));
            sendButton.setEnabled(!savingEdit && !composer.getText().toString().trim().isEmpty());
            return;
        }
        boolean empty = composer.getText().toString().trim().isEmpty();
        sendButton.setImageResource(empty ? R.drawable.ic_microphone : R.drawable.ic_send);
        sendButton.setContentDescription(getString(empty ? R.string.record_audio : R.string.send));
    }
    private void recordAudio() {
        if (!chatReady || model.busy || model.pendingId != null) { toast(R.string.photo_wait); return; }
        closeEmojiPanel(); presence.stopTyping();
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) audioRecorder.click();
        else audioPermission.launch(android.Manifest.permission.RECORD_AUDIO);
    }
    private void takePhoto() {
        if (!chatReady || model.busy || model.pendingId != null) { toast(R.string.photo_wait); return; }
        closeEmojiPanel();
        if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) launchCamera();
        else cameraPermission.launch(android.Manifest.permission.CAMERA);
    }
    private void launchCamera() {
        if (isFinishing() || isDestroyed() || model == null || model.busy || model.pendingId != null) return;
        java.io.File folder = new java.io.File(getCacheDir(), "camera");
        if (!folder.exists() && !folder.mkdirs()) { toast(R.string.photo_error); return; }
        java.io.File file = new java.io.File(folder, "photo-" + java.util.UUID.randomUUID() + ".jpg");
        pendingCameraUri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".chatmedia", file);
        cameraCapture.launch(pendingCameraUri);
    }
    private void openPhoto(DocumentSnapshot doc) {
        String id = doc.getString("mediaId");
        if (id == null) return;
        java.io.File local = ChatMedia.file(this, id);
        if (local != null && local.isFile()) {
            PhotoViewerActivity.open(this, id); return;
        }
        downloadPhoto(doc, true);
    }
    private void downloadPhoto(DocumentSnapshot doc, boolean showFeedback) {
        String id = doc.getString("mediaId");
        if (id == null || ChatMedia.file(this, id).isFile() || !downloadingPhotos.add(id)) return;
        if (showFeedback) toast(R.string.photo_downloading);
        String owner = Backend.uid();
        Backend.downloadChatMedia(chatId, id).onSuccessTask(bytes -> com.google.android.gms.tasks.Tasks.call(ContactsRepository.IO, () -> { ChatMedia.save(getApplicationContext(), id, bytes); return null; }))
                .addOnCompleteListener(this, task -> {
                    downloadingPhotos.remove(id);
                    if (!owner.equals(Backend.uid()) || isFinishing() || isDestroyed()) return;
                    if (!task.isSuccessful()) {
                        Exception error = task.getException();
                        int message = error instanceof Backend.ApiException && "not-found".equals(((Backend.ApiException) error).code)
                                ? R.string.photo_expired : R.string.photo_error;
                        if (showFeedback) Toast.makeText(this, getString(message), Toast.LENGTH_LONG).show();
                    }
                    int position = adapter.findPosition(doc.getId()); if (position >= 0) adapter.notifyItemChanged(position);
                });
    }
    private void emoji() {
        if (emojiPanelHost.getVisibility() == View.VISIBLE) {
            closeEmojiPanel(); composer.requestFocus();
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(composer, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            return;
        }
        ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(composer.getWindowToken(), 0);
        emojiPanelHost.removeAllViews();
        emojiPanelHost.addView(EmojiPicker.inline(this, value -> {
            int start = Math.max(0, composer.getSelectionStart()), end = Math.max(start, composer.getSelectionEnd());
            composer.getText().replace(start, end, value);
            composer.setSelection(start + value.length());
        }, this::closeEmojiPanel));
        emojiPanelHost.setVisibility(View.VISIBLE);
        emojiButton.setImageResource(R.drawable.ic_keyboard); emojiButton.setContentDescription(getString(R.string.keyboard));
    }
    private void closeEmojiPanel() {
        if (emojiPanelHost == null || emojiPanelHost.getVisibility() != View.VISIBLE) return;
        emojiPanelHost.setVisibility(View.GONE); emojiPanelHost.removeAllViews();
        emojiButton.setImageResource(R.drawable.ic_emoji); emojiButton.setContentDescription(getString(R.string.emoji));
    }
    private void leave() {
        editToRestore = null;
        if (editingMessageId != null) { cancelMessageEdit(); return; }
        if (!selectedMessages.isEmpty()) { clearMessageSelection(); return; }
        if (audioRecorder != null && audioRecorder.recording()) { audioRecorder.cancel(); return; }
        if (emojiPanelHost != null && emojiPanelHost.getVisibility() == View.VISIBLE) { closeEmojiPanel(); return; }
        if (messageSearch != null && messageSearch.getVisibility() == View.VISIBLE) {
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(messageSearch.getWindowToken(), 0);
            messageSearch.setText(""); messageSearch.setVisibility(View.GONE); messageSearch.clearFocus();
            return;
        }
        if (model.busy) { toast(R.string.sending); return; }
        if (model.pendingId != null) {
            new AlertDialog.Builder(this).setMessage(R.string.draft_discard).setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.discard, (dialog, which) -> { model.discard(); finish(); }).show();
        } else { model.saveDraft(); finish(); }
    }
    @Override protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out); if (model == null) return;
        out.putBoolean("sharedHandled", sharedHandled);
        out.putString("messageQuery", messageQuery); out.putString("draft", model.draft); out.putString("pendingId", model.pendingId); out.putString("pendingText", model.pendingText);
        out.putString("pendingKind", model.pendingKind);
        if (pendingCameraUri != null) out.putString("pendingCameraUri", pendingCameraUri.toString());
        out.putBundle("reply", model.reply);
        if (editingMessageId != null) {
            Bundle edit = new Bundle(); edit.putString("id", editingMessageId);
            edit.putString("text", composer.getText().toString()); out.putBundle("messageEdit", edit);
        } else if (editToRestore != null) out.putBundle("messageEdit", editToRestore);
        out.putBoolean("messageSearchOpen", messageSearch != null && messageSearch.getVisibility() == View.VISIBLE);
    }
    private void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
}
