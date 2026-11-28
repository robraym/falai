package br.com.falai;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;
import com.google.android.gms.tasks.Tasks;

/** External entry point: validates input, keeps URI grants here and asks for a destination. */
public final class ShareActivity extends FalaiActivity {
    private LinearLayout content;
    private String photoId, sharedText;
    private boolean preparing;
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) photoId = state.getString("photoId");
    }
    @Override protected void onResume() {
        super.onResume();
        LinearLayout root = Ui.root(this);
        root.addView(Ui.backHeading(this, getString(R.string.share_choose), view -> finish()));
        ScrollView scroll = new ScrollView(this); content = Ui.column(this); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (!Backend.ready()) { content.addView(Ui.text(this, getString(R.string.not_ready_body), 16, false)); return; }
        if (Backend.uid().isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.share_login), 16, false));
            content.addView(Ui.button(this, R.string.app_name, view -> startActivity(new Intent(this, MainActivity.class)))); return;
        }
        try {
            if (!Intent.ACTION_SEND.equals(getIntent().getAction())) { invalid(); return; }
            String type = getIntent().getType();
            if (type != null && type.startsWith("image/")) {
                if (photoId == null) photoId = java.util.UUID.randomUUID().toString();
                if (!ChatMedia.file(this, photoId).isFile()) {
                    Uri uri = getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
                    if (uri == null || !"content".equals(uri.getScheme())) { invalid(); return; }
                    content.addView(Ui.text(this, getString(R.string.photo_saving), 16, false));
                    if (!preparing) {
                        preparing = true;
                        Tasks.call(ContactsRepository.IO, () -> ChatMedia.prepare(getApplicationContext(), uri, photoId))
                                .addOnCompleteListener(this, task -> { preparing = false; if (task.isSuccessful()) destinations(); else invalid(); });
                    }
                    return;
                }
            } else if ("text/plain".equals(type)) {
                CharSequence text = getIntent().getCharSequenceExtra(Intent.EXTRA_TEXT);
                if (text == null || text.toString().trim().isEmpty() || text.length() > 4000) { invalid(); return; }
                sharedText = text.toString();
            } else { invalid(); return; }
            destinations();
        } catch (RuntimeException error) { invalid(); }
    }
    private void destinations() {
        String owner = Backend.uid();
        content.removeAllViews(); content.addView(Ui.text(this, getString(R.string.loading), 16, false));
        Backend.db().collection("chats").whereArrayContains("members", owner)
                .orderBy("updatedAt", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(100).get()
                .addOnCompleteListener(this, task -> {
                    if (isFinishing() || !owner.equals(Backend.uid())) return;
                    content.removeAllViews();
                    if (!task.isSuccessful()) { content.addView(Ui.text(this, getString(R.string.error_connection), 16, false)); content.addView(Ui.button(this, R.string.retry, v -> destinations())); return; }
                    if (task.getResult().isEmpty()) content.addView(Ui.text(this, getString(R.string.share_empty), 16, false));
                    for (com.google.firebase.firestore.DocumentSnapshot chat : task.getResult()) {
                        Object members = chat.get("members"); if (!(members instanceof java.util.List)) continue;
                        for (Object member : (java.util.List<?>) members) if (member instanceof String && !owner.equals(member)) {
                            String uid = (String) member;
                            String name = chat.getString("names." + uid); if (name == null) name = getString(R.string.app_name);
                            final String selectedName = name;
                            LinearLayout row = Ui.contactRow(this, name, "", "", uid);
                            row.setOnClickListener(view -> {
                                Intent open = new Intent(this, ChatActivity.class).putExtra("chatId", chat.getId()).putExtra("name", selectedName)
                                        .putExtra("sharedText", sharedText).putExtra("sharedPhoto", photoId);
                                startActivity(open); finish();
                            }); content.addView(row);
                        }
                    }
                });
    }
    private void invalid() { Toast.makeText(this, R.string.share_invalid, Toast.LENGTH_LONG).show(); finish(); }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putString("photoId", photoId); }
}
