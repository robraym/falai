package br.com.falai;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;

/** Full screen update surface; download and installation remain owned by the controller. */
final class AppUpdateDialog extends SettingsPage {
    final TextView message, detail;
    final ProgressBar progress;
    private final FalaiActivity activity;
    private final TextView available, percentage, transferSize;
    private final AppVersionArtwork artwork;
    private final LinearLayout progressGroup;
    private final Button primary, close, cancel;
    private TextView notificationWarning;

    AppUpdateDialog(FalaiActivity activity) {
        super(activity, R.string.app_update);
        this.activity = activity;
        TextView heading = findViewById(R.id.page_title);
        heading.setSingleLine(true); heading.setHorizontallyScrolling(false); heading.setEllipsize(null);
        heading.getLayoutParams().width = LinearLayout.LayoutParams.MATCH_PARENT;
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                heading, 1, 23, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout root = body;
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout contents = Ui.column(activity);
        contents.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 24));
        LinearLayout hero = Ui.column(activity); contents.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        hero.setOrientation(LinearLayout.VERTICAL); hero.setGravity(Gravity.CENTER);
        hero.setPadding(Ui.dp(activity, 20), Ui.dp(activity, 20), Ui.dp(activity, 20), Ui.dp(activity, 12));
        artwork = new AppVersionArtwork(activity);
        hero.addView(artwork, new LinearLayout.LayoutParams(-1, -2));
        message = centered(18, false);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message.setPadding(0, Ui.dp(activity, 14), 0, 0); hero.addView(message);
        available = centered(13, false); available.setPadding(0, Ui.dp(activity, 10), 0, 0);
        available.setVisibility(View.GONE); hero.addView(available);
        progressGroup = Ui.column(activity); progressGroup.setPadding(0, Ui.dp(activity, 24), 0, 0);
        percentage = centered(18, false); percentage.setTextColor(Appearance.primary(activity)); progressGroup.addView(percentage);
        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(Appearance.primary(activity)));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(Appearance.soft(activity)));
        progress.setIndeterminateTintList(ColorStateList.valueOf(Appearance.primary(activity)));
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(-1, Ui.dp(activity, 4)); bar.topMargin = Ui.dp(activity, 10);
        progressGroup.addView(progress, bar);
        transferSize = centered(12, false); transferSize.setPadding(0, Ui.dp(activity, 8), 0, 0); progressGroup.addView(transferSize);
        hero.addView(progressGroup, new LinearLayout.LayoutParams(-1, -2)); progressGroup.setVisibility(View.GONE);
        detail = centered(12, false); detail.setPadding(0, Ui.dp(activity, 14), 0, 0); hero.addView(detail);
        LinearLayout actions = Ui.column(activity); actions.setGravity(Gravity.CENTER_HORIZONTAL);
        actions.setPadding(Ui.dp(activity, 20), Ui.dp(activity, 8), Ui.dp(activity, 20), Ui.dp(activity, 20));
        primary = action(R.string.check_apk_update, true);
        close = action(R.string.sound_close, false);
        cancel = action(R.string.cancel_apk_download, false);
        actions.addView(primary, new LinearLayout.LayoutParams(-2, -2));
        actions.addView(close, new LinearLayout.LayoutParams(-2, -2));
        actions.addView(cancel, new LinearLayout.LayoutParams(-2, -2));
        close.setVisibility(View.GONE);
        close.setOnClickListener(view -> dismiss()); cancel.setOnClickListener(view -> dismiss());
        contents.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        contents.addView(new View(activity), new LinearLayout.LayoutParams(-1, 0, 1));
        addUpdateNotices(contents);
        LinearLayout history = Ui.optionRow(activity, R.drawable.ic_history_duration,
                activity.getString(R.string.release_history), activity.getString(R.string.release_history_summary),
                false, view -> ReleaseHistory.show(activity, false));
        history.setMinimumHeight(Ui.dp(activity, 64));
        history.setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6));
        LinearLayout historyLabels = (LinearLayout) history.getChildAt(1);
        ((TextView) historyLabels.getChildAt(0)).setTextColor(activity.getColor(R.color.text_primary));
        ((TextView) historyLabels.getChildAt(1)).setTextSize(12);
        contents.addView(history, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(contents, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }
    private void addUpdateNotices(LinearLayout root) {
        androidx.appcompat.widget.SwitchCompat updates = new androidx.appcompat.widget.SwitchCompat(activity);
        updates.setChecked(UpdateNotice.enabled(activity)); updates.setMinHeight(Ui.dp(activity, 48));
        updates.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Appearance.primary(activity), activity.getColor(R.color.text_secondary)}));
        updates.setContentDescription(activity.getString(R.string.apk_update_notifications));
        LinearLayout setting = Ui.optionRow(activity, R.drawable.ic_app_update, activity.getString(R.string.apk_update_notifications),
                activity.getString(R.string.apk_update_notifications_summary), false, null);
        setting.setMinimumHeight(Ui.dp(activity, 64));
        setting.setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6));
        LinearLayout labels = (LinearLayout) setting.getChildAt(1);
        TextView noticeTitle = (TextView) labels.getChildAt(0);
        noticeTitle.setTextColor(activity.getColor(R.color.text_primary));
        noticeTitle.setSingleLine(true); noticeTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                noticeTitle, 12, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        ((TextView) labels.getChildAt(1)).setTextSize(12);
        for (int i = 0; i < labels.getChildCount(); i++) {
            TextView label = (TextView) labels.getChildAt(i);
            if (i != 0) { label.setMaxLines(Integer.MAX_VALUE); label.setEllipsize(null); }
        }
        setting.addView(updates, new LinearLayout.LayoutParams(-2, Ui.dp(activity, 48)));
        updates.setOnCheckedChangeListener((button, checked) -> { UpdateNotice.setEnabled(activity, checked); refreshNotificationWarning(); });
        setting.setOnClickListener(view -> updates.setChecked(!updates.isChecked()));
        root.addView(setting);
        notificationWarning = Ui.text(activity, activity.getString(R.string.apk_update_notifications_blocked), 12, false);
        notificationWarning.setTextColor(Appearance.primary(activity));
        notificationWarning.setPadding(Ui.dp(activity, 54), 0, Ui.dp(activity, 8), Ui.dp(activity, 8));
        notificationWarning.setFocusable(true);
        notificationWarning.setOnClickListener(view -> {
            android.content.Intent intent = new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
            if (android.os.Build.VERSION.SDK_INT >= 26) activity.startActivity(intent);
            else activity.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + activity.getPackageName())));
        });
        root.addView(notificationWarning, new LinearLayout.LayoutParams(-1, -2));
        refreshNotificationWarning();
    }
    private void refreshNotificationWarning() {
        if (notificationWarning != null) notificationWarning.setVisibility(UpdateNotice.enabled(activity) && UpdateNotice.notificationsBlocked(activity) ? View.VISIBLE : View.GONE);
    }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) refreshNotificationWarning();
    }
    private TextView centered(int size, boolean bold) {
        TextView text = Ui.text(activity, "", size, bold); text.setGravity(Gravity.CENTER); return text;
    }
    private Button action(int label, boolean filled) {
        Button button = new androidx.appcompat.widget.AppCompatButton(activity);
        button.setText(label); button.setAllCaps(false); button.setTextSize(16);
        button.setStateListAnimator(null);
        button.setElevation(0); button.setTranslationZ(0);
        button.setMinHeight(Ui.dp(activity, 48)); button.setMinimumHeight(Ui.dp(activity, 48));
        button.setPadding(Ui.dp(activity, 24), Ui.dp(activity, 12), Ui.dp(activity, 24), Ui.dp(activity, 12));
        button.setBackgroundTintList(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(Appearance.ripple(activity)),
                filled ? Ui.shape(activity, Appearance.dark(activity) ? R.color.action_green_soft : R.color.action_green, 28) : new ColorDrawable(Color.TRANSPARENT), null));
        button.setTextColor(filled ? Color.WHITE : activity.getColor(R.color.text_secondary));
        return button;
    }
    Button getButton(int which) { return which == AlertDialog.BUTTON_POSITIVE ? primary : which == AlertDialog.BUTTON_NEGATIVE ? cancel : close; }
    void setMessage(CharSequence text) {
        boolean upToDate = activity.getString(R.string.apk_up_to_date).contentEquals(text == null ? "" : text);
        message.setSingleLine(upToDate);
        if (upToDate) {
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(message, 10, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        } else {
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeWithDefaults(message, androidx.core.widget.TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE);
            message.setTextSize(18);
        }
        message.setText(text); message.setVisibility(text == null || text.length() == 0 ? View.GONE : View.VISIBLE);
    }
    void setInstalledDetails(String text) { artwork.setVersion(text); }
    void setAvailableDetails(String text) {
        available.setText(text);
        available.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }
    void setProgressState(boolean indeterminate, int percent, CharSequence size) {
        progressGroup.setVisibility(View.VISIBLE); progress.setIndeterminate(indeterminate); progress.setProgress(percent);
        percentage.setText(indeterminate ? "" : activity.getString(R.string.apk_update_percent, percent));
        percentage.setVisibility(indeterminate ? View.GONE : View.VISIBLE);
        transferSize.setText(size); transferSize.setVisibility(size == null || size.length() == 0 ? View.GONE : View.VISIBLE);
    }
    void hideProgress() { progressGroup.setVisibility(View.GONE); }

}
