package br.com.falai;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.*;
import androidx.work.*;
import java.io.File;

final class Transcription {
    static final String MODEL = "vosk-model-small-pt-0.3";
    private Transcription() { }
    static SharedPreferences preferences(Context context) { return context.getSharedPreferences("audio_transcription", Context.MODE_PRIVATE); }
    static boolean enabled(Context context, String owner) { return !owner.isEmpty() && preferences(context).getBoolean("enabled_" + owner, false); }
    static File model(Context context) { return new File(new File(context.getFilesDir(), "speech"), MODEL); }
    static boolean ready(Context context) { return SpeechModelFiles.installed(model(context)); }
    static String key(String owner, String id) { return "text_" + owner + "_" + id; }
    static void download(Context context) {
        SharedPreferences prefs = preferences(context);
        if (!"downloading".equals(prefs.getString("model_state", "")))
            prefs.edit().putString("model_state", "queued").putInt("model_progress", 0).remove("model_error").apply();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SpeechModelWorker.class)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresStorageNotLow(true).build()).build();
        WorkManager.getInstance(context).enqueueUniqueWork("speech-model", ExistingWorkPolicy.KEEP, request);
    }
    static void schedule(Context context, String owner, String id) {
        if (!enabled(context, owner) || !owner.equals(Backend.uid()) || !ready(context) || !ChatAudio.file(context, id).isFile()
                || preferences(context).contains(key(owner, id))) return;
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(AudioTranscriptionWorker.class)
                .setInputData(new Data.Builder().putString("owner", owner).putString("id", id).build())
                .setConstraints(new Constraints.Builder().setRequiresBatteryNotLow(true).build()).addTag("transcription_" + owner).build();
        WorkManager.getInstance(context).enqueueUniqueWork("transcription_" + owner + "_" + id, ExistingWorkPolicy.KEEP, request);
    }
    static void received(Context context, String owner, String id) {
        preferences(context).edit().putBoolean("received_" + owner + "_" + id, true).apply(); schedule(context, owner, id);
    }
    static void reschedule(Context context) {
        if (!Backend.ready()) return;
        String owner = Backend.uid(), prefix = "received_" + owner + "_";
        if (!enabled(context, owner)) return;
        for (String key : preferences(context).getAll().keySet()) if (key.startsWith(prefix)) {
            String id = key.substring(prefix.length()); if (id.matches("[a-f0-9-]{36}")) schedule(context, owner, id);
        }
    }
    static void remove(Context context, String id) {
        SharedPreferences prefs = preferences(context); SharedPreferences.Editor editor = prefs.edit();
        for (String key : prefs.getAll().keySet()) if (key.endsWith("_" + id)) editor.remove(key);
        editor.apply();
    }
    static void addSetting(MainActivity activity, LinearLayout parent) {
        String owner = Backend.uid(); SharedPreferences prefs = preferences(activity);
        LinearLayout row = Ui.optionRow(activity, R.drawable.ic_microphone, activity.getString(R.string.transcription_setting), "", false, null);
        activity.compactSettingsRow(row);
        LinearLayout labels = (LinearLayout) row.getChildAt(1); TextView summary = (TextView) labels.getChildAt(1);
        TextView title = (TextView) labels.getChildAt(0); title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        summary.setSingleLine(true); summary.setEllipsize(android.text.TextUtils.TruncateAt.END); summary.setTextSize(12);
        androidx.appcompat.widget.SwitchCompat toggle = new androidx.appcompat.widget.SwitchCompat(activity);
        toggle.setMinHeight(Ui.dp(activity, 48)); toggle.setChecked(enabled(activity, owner));
        toggle.setContentDescription(activity.getString(R.string.transcription_setting));
        row.addView(toggle, new LinearLayout.LayoutParams(-2, Ui.dp(activity, 48)));
        Runnable render = () -> {
            String state = prefs.getString("model_state", "");
            boolean detailedStatus = enabled(activity, owner) && !ready(activity);
            summary.setSingleLine(!detailedStatus); summary.setMaxLines(detailedStatus ? Integer.MAX_VALUE : 1);
            summary.setEllipsize(detailedStatus ? null : android.text.TextUtils.TruncateAt.END);
            if (!enabled(activity, owner)) summary.setText(R.string.transcription_off_summary);
            else if (ready(activity)) summary.setText(R.string.transcription_on_summary);
            else summary.setText(modelStatus(activity));
        };
        toggle.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean("enabled_" + owner, checked).apply();
            if (checked && !ready(activity)) download(activity);
            if (checked && ready(activity)) reschedule(activity);
            if (!checked) WorkManager.getInstance(activity).cancelAllWorkByTag("transcription_" + owner);
            if (!checked && prefs.getAll().entrySet().stream().noneMatch(entry -> entry.getKey().startsWith("enabled_") && Boolean.TRUE.equals(entry.getValue())))
                WorkManager.getInstance(activity).cancelUniqueWork("speech-model");
            render.run();
        });
        row.setOnClickListener(view -> { if (enabled(activity, owner) && !ready(activity) && "failed".equals(prefs.getString("model_state", ""))) { download(activity); } else toggle.setChecked(!toggle.isChecked()); });
        SharedPreferences.OnSharedPreferenceChangeListener listener = (p, key) -> render.run();
        row.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) { prefs.registerOnSharedPreferenceChangeListener(listener); render.run(); }
            public void onViewDetachedFromWindow(View view) { prefs.unregisterOnSharedPreferenceChangeListener(listener); }
        });
        parent.addView(row); render.run();
    }
    static final class Text extends androidx.appcompat.widget.AppCompatTextView implements SharedPreferences.OnSharedPreferenceChangeListener {
        private final String owner, id;
        Text(Context context, String id) {
            super(context); this.id = id; owner = Backend.uid(); setTextSize(13); setTextColor(context.getColor(R.color.text_secondary));
            setSingleLine(false); setMaxLines(Integer.MAX_VALUE); setEllipsize(null);
            setHorizontallyScrolling(false); setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
            setPadding(Ui.dp(context, 4), Ui.dp(context, 5), Ui.dp(context, 4), Ui.dp(context, 3)); setTextIsSelectable(true);
            setOnClickListener(view -> {
                SharedPreferences p = preferences(getContext()); String stateKey = "state_" + owner + "_" + id;
                if (enabled(getContext(), owner) && !ready(getContext())) { download(getContext()); refresh(); return; }
                if ("failed".equals(p.getString(stateKey, ""))) { p.edit().remove(stateKey).apply(); schedule(getContext(), owner, id); }
            });
        }
        private void refresh() {
            if (!owner.equals(Backend.uid()) || !enabled(getContext(), owner)) { setVisibility(GONE); return; }
            SharedPreferences p = preferences(getContext()); String text = p.getString(key(owner, id), null);
            setVisibility(VISIBLE);
            if (text != null) setText(getContext().getString(R.string.transcription_result, text.isEmpty() ? getContext().getString(R.string.transcription_no_speech) : text));
            else if (!ready(getContext())) setText(modelStatus(getContext()));
            else {
                String state = p.getString("state_" + owner + "_" + id, "");
                setText("failed".equals(state) ? R.string.transcription_failed : R.string.transcription_processing);
                if (!"failed".equals(state)) schedule(getContext(), owner, id);
            }
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow(); SharedPreferences prefs = preferences(getContext()); prefs.registerOnSharedPreferenceChangeListener(this);
            if (enabled(getContext(), owner) && !ready(getContext()) && !"failed".equals(prefs.getString("model_state", ""))) download(getContext());
            refresh();
        }
        @Override protected void onDetachedFromWindow() { preferences(getContext()).unregisterOnSharedPreferenceChangeListener(this); super.onDetachedFromWindow(); }
        @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) { refresh(); }
    }
    private static String modelStatus(Context context) {
        SharedPreferences prefs = preferences(context); String state = prefs.getString("model_state", "");
        if ("failed".equals(state)) {
            String reason = prefs.getString("model_error", "");
            return context.getString("space".equals(reason) ? R.string.transcription_model_space
                    : "native".equals(reason) ? R.string.transcription_model_native : R.string.transcription_model_failed);
        }
        if ("installing".equals(state)) return context.getString(R.string.transcription_installing);
        if ("downloading".equals(state)) return context.getString(R.string.transcription_download, prefs.getInt("model_progress", 0));
        return context.getString(R.string.transcription_model_queued);
    }
}
