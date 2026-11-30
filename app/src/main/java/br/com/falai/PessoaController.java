package br.com.falai;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import com.google.android.gms.tasks.Tasks;
import java.text.SimpleDateFormat;
import java.util.*;

/** Private administration surface. Every operation is also authorized by the Worker. */
final class PessoaController implements DefaultLifecycleObserver {
    static final String PROFILE_UID = "falai_system_fernando_pessoa";
    private static final String ADMIN = "robson.raymundo@gmail.com";
    private static final TimeZone ZONE = TimeZone.getTimeZone("America/Sao_Paulo");
    private final MainActivity activity;
    private final ActivityResultLauncher<String> picker;
    private SettingsPage page, usagePage;
    private String owner = "", botUid = "";
    private boolean busy;
    private Map<String, Object> settings = Collections.emptyMap();

    static boolean allowed() {
        return Backend.ready() && Backend.auth().getCurrentUser() != null
                && Backend.auth().getCurrentUser().isEmailVerified()
                && ADMIN.equalsIgnoreCase(Backend.auth().getCurrentUser().getEmail());
    }
    PessoaController(MainActivity activity) {
        this.activity = activity;
        picker = activity.registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null || busy || !current()) return;
            busy = true;
            ProfilePhotos.prepare(activity.getApplicationContext(), uri).onSuccessTask(photo -> {
                if (!current()) return Tasks.forException(new IllegalStateException("account-changed"));
                return Backend.call("setPessoaPhoto", Backend.data("photo", photo));
            }).addOnCompleteListener(activity, task -> {
                busy = false; if (!current()) return;
                if (task.isSuccessful()) AvatarView.invalidatePhoto(botUid); else error(task.getException());
                if (page != null && page.isShowing()) load();
            });
        });
        activity.getLifecycle().addObserver(this);
    }
    private boolean current() { return allowed() && owner.equals(Backend.uid()) && !activity.isFinishing() && !activity.isDestroyed(); }
    void show() {
        if (!allowed()) return;
        owner = Backend.uid();
        if (page != null) page.dismiss();
        page = new SettingsPage(activity, R.string.pessoa_title); page.show(); load();
    }
    private void load() {
        if (!current() || page == null || !page.isShowing()) return;
        SettingsPage requested = page;
        page.body.removeAllViews(); page.body.addView(new ProgressBar(activity));
        Backend.call("getPessoaSettings", Backend.data()).addOnCompleteListener(activity, task -> {
            if (!current() || page != requested || !requested.isShowing()) return;
            if (!task.isSuccessful()) {
                page.body.removeAllViews(); TextView message = Ui.text(activity, errorText(task.getException()), 15, false);
                message.setPadding(dp(12), dp(12), dp(12), dp(12)); page.body.addView(message);
                page.body.addView(Ui.button(activity, R.string.retry, v -> load())); return;
            }
            settings = task.getResult(); botUid = text(settings, "botUid"); loadRecipients(requested);
        });
    }
    private void loadRecipients(SettingsPage requested) {
        String token = text(settings, "recipientsNextPage");
        if (token.isEmpty()) { render(); return; }
        Backend.call("getPessoaRecipients", Backend.data("pageToken", token)).addOnCompleteListener(activity, task -> {
            if (!current() || page != requested || !requested.isShowing()) return;
            if (!task.isSuccessful()) {
                page.body.removeAllViews(); page.body.addView(Ui.text(activity, errorText(task.getException()), 15, false));
                page.body.addView(Ui.button(activity, R.string.retry, v -> load())); return;
            }
            Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
            for (Map<String, Object> recipient : list(settings, "recipients")) unique.put(text(recipient, "uid"), recipient);
            for (Map<String, Object> recipient : list(task.getResult(), "recipients")) unique.put(text(recipient, "uid"), recipient);
            settings.put("recipients", new ArrayList<>(unique.values()));
            settings.put("recipientsNextPage", text(task.getResult(), "recipientsNextPage"));
            loadRecipients(requested);
        });
    }
    private void render() {
        page.body.removeAllViews(); ScrollView scroll = new ScrollView(activity);
        LinearLayout body = Ui.column(activity); body.setPadding(dp(8), dp(8), dp(8), dp(16)); scroll.addView(body);
        page.body.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout identity = Ui.row(activity); identity.setGravity(Gravity.CENTER_VERTICAL);
        AvatarView photo = new AvatarView(activity); photo.load(botUid, activity.getString(R.string.pessoa_title));
        photo.setContentDescription(activity.getString(R.string.choose_photo)); photo.setFocusable(true);
        photo.setOnClickListener(v -> photoActions()); identity.addView(photo, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout name = Ui.column(activity); name.setPadding(dp(16), 0, 0, 0);
        TextView title = Ui.text(activity, activity.getString(R.string.pessoa_photo_title), 16, false);
        title.setTextColor(activity.getColor(R.color.text_primary)); name.addView(title);
        TextView edit = Ui.text(activity, activity.getString(R.string.pessoa_change_photo), 14, false);
        edit.setTextColor(Appearance.primary(activity)); edit.setPadding(0, dp(10), 0, dp(10));
        edit.setFocusable(true); edit.setOnClickListener(v -> photoActions()); name.addView(edit);
        identity.addView(name, new LinearLayout.LayoutParams(0, -2, 1)); body.addView(identity);
        String about = text(settings, "about");
        body.addView(option(R.drawable.ic_edit, activity.getString(R.string.profile_about),
                about.isEmpty() ? activity.getString(R.string.about_empty) : about, v -> editAbout()));
        androidx.appcompat.widget.SwitchCompat ai = new androidx.appcompat.widget.SwitchCompat(activity);
        ai.setText(R.string.pessoa_ai_title); ai.setTextColor(activity.getColor(R.color.text_primary));
        ai.setTextSize(16); ai.setPadding(0, dp(16), 0, dp(8)); ai.setMinHeight(dp(56));
        ai.setChecked(Boolean.TRUE.equals(settings.get("aiEnabled"))); body.addView(ai);
        String usageSummary = activity.getString(R.string.pessoa_usage_short, number(settings, "aiTotalUsed"), number(settings, "aiTotalLimit"), number(settings, "aiRemaining"));
        if (Boolean.TRUE.equals(settings.get("aiTotalReached"))) usageSummary = activity.getString(R.string.pessoa_usage_exhausted);
        body.addView(option(R.drawable.ic_history_duration, activity.getString(R.string.pessoa_usage_title), usageSummary, v -> showUsage()));
        body.addView(option(R.drawable.ic_chat, activity.getString(R.string.pessoa_catalog_title),
                activity.getString(R.string.pessoa_catalog_count, number(settings, "quoteCount")), v -> catalog()));
        ai.setOnCheckedChangeListener((button, checked) -> {
            if (busy || !current()) return;
            ai.setEnabled(false); mutate("setPessoaAi", Backend.data("enabled", checked), null);
        });
        LinearLayout heading = Ui.row(activity); heading.setGravity(Gravity.CENTER_VERTICAL); heading.setPadding(0, dp(12), 0, 0);
        TextView schedulesTitle = Ui.text(activity, activity.getString(R.string.pessoa_schedules_title), 16, false);
        schedulesTitle.setTextColor(activity.getColor(R.color.text_primary)); heading.addView(schedulesTitle, new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(action(R.string.pessoa_new_schedule, v -> editSchedule(null))); body.addView(heading);
        List<Map<String, Object>> schedules = list(settings, "schedules");
        if (schedules.isEmpty()) body.addView(Ui.text(activity, activity.getString(R.string.pessoa_no_schedules), 15, false));
        for (Map<String, Object> schedule : schedules) {
            String summary = scheduleCompactSummary(schedule);
            LinearLayout row = Ui.optionRow(activity, R.drawable.ic_history_duration, text(schedule, "recipientName"), summary, true, v -> scheduleActions(schedule));
            activity.compactSettingsRow(row);
            LinearLayout labels = (LinearLayout) row.getChildAt(1);
            TextView subtitle = (TextView) labels.getChildAt(1); subtitle.setMaxLines(3); subtitle.setEllipsize(null);
            body.addView(row);
        }
        body.addView(action(R.string.pessoa_how_it_works, v -> new AlertDialog.Builder(activity)
                .setTitle(R.string.pessoa_how_it_works)
                .setMessage(activity.getString(R.string.pessoa_explanation, number(settings, "quoteCount")) + "\n\n"
                        + activity.getString(R.string.pessoa_ai_summary, number(settings, "aiUserLimit"), number(settings, "aiTotalLimit"))
                        + "\n\n" + activity.getString(R.string.pessoa_provider_quota))
                .setPositiveButton(R.string.close, null).show()));
    }
    private LinearLayout option(int icon, String title, String summary, View.OnClickListener listener) {
        LinearLayout row = Ui.optionRow(activity, icon, title, summary, true, listener); activity.compactSettingsRow(row); return row;
    }
    private TextView action(int label, View.OnClickListener listener) {
        TextView action = Ui.text(activity, activity.getString(label), 14, false);
        action.setTextColor(Appearance.primary(activity)); action.setGravity(Gravity.CENTER_VERTICAL);
        action.setPadding(dp(8), dp(8), dp(8), dp(8)); action.setMinHeight(dp(48));
        action.setFocusable(true); action.setClickable(true); action.setOnClickListener(listener); return action;
    }
    private void showUsage() {
        if (!current()) return;
        if (usagePage != null) usagePage.dismiss();
        usagePage = new SettingsPage(activity, R.string.pessoa_usage_title);
        usagePage.setOnDismissListener(dialog -> { if (current() && page != null && page.isShowing()) render(); });
        usagePage.show(); renderUsage();
    }
    private void renderUsage() {
        if (!current() || usagePage == null || !usagePage.isShowing()) return;
        usagePage.body.removeAllViews(); ScrollView scroll = new ScrollView(activity);
        LinearLayout body = Ui.column(activity); body.setPadding(dp(8), dp(8), dp(8), dp(16)); scroll.addView(body);
        usagePage.body.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        TextView total = Ui.text(activity, activity.getString(R.string.pessoa_usage_short,
                number(settings, "aiTotalUsed"), number(settings, "aiTotalLimit"), number(settings, "aiRemaining")), 18, false);
        total.setTextColor(activity.getColor(R.color.text_primary)); body.addView(total);
        TextView reset = Ui.text(activity, activity.getString(R.string.pessoa_ai_reset, displayInstant(text(settings, "aiNextResetAt"))), 12, false);
        reset.setPadding(0, dp(8), 0, dp(8)); body.addView(reset);
        body.addView(action(R.string.pessoa_refresh_usage, v -> refreshUsage(v)));
        Map<String, Map<String, Object>> used = new LinkedHashMap<>(), people = new LinkedHashMap<>();
        for (Map<String, Object> user : list(settings, "aiUsers")) used.put(text(user, "uid"), user);
        for (Map<String, Object> recipient : list(settings, "recipients")) people.put(text(recipient, "uid"), recipient);
        for (Map<String, Object> user : used.values()) if (!people.containsKey(text(user, "uid"))) people.put(text(user, "uid"), user);
        int limit = number(settings, "aiUserLimit");
        for (Map<String, Object> person : people.values()) {
            Map<String, Object> consumption = used.get(text(person, "uid"));
            int spent = consumption == null ? 0 : number(consumption, "used");
            String summary = activity.getString(R.string.pessoa_usage_person, spent, limit, Math.min(number(settings, "aiRemaining"), Math.max(0, limit - spent)));
            if (consumption != null && number(consumption, "measuredAttempts") > 0) {
                Object neurons = consumption.get("measuredNeurons");
                String measured = String.format(Locale.getDefault(), "%.2f", neurons instanceof Number ? ((Number) neurons).doubleValue() : 0);
                summary += "\n" + activity.getString(R.string.pessoa_usage_measured, measured, number(consumption, "measuredAttempts"));
            }
            LinearLayout row = option(R.drawable.ic_profile, text(person, "name"), summary, null);
            TextView subtitle = (TextView) ((LinearLayout) row.getChildAt(1)).getChildAt(1);
            subtitle.setMaxLines(Integer.MAX_VALUE); subtitle.setEllipsize(null); body.addView(row);
        }
        TextView note = Ui.text(activity, activity.getString(R.string.pessoa_usage_note), 12, false);
        note.setPadding(0, dp(16), 0, dp(8)); body.addView(note);
    }
    private void refreshUsage(View action) {
        if (!current() || usagePage == null || !usagePage.isShowing()) return;
        SettingsPage requested = usagePage; action.setEnabled(false);
        Backend.call("getPessoaAiUsage", Backend.data()).addOnCompleteListener(activity, task -> {
            if (!current() || usagePage != requested || !requested.isShowing()) return;
            action.setEnabled(true);
            if (task.isSuccessful()) { settings.putAll(task.getResult()); renderUsage(); }
            else error(task.getException());
        });
    }
    private void catalog() {
        List<Map<String, Object>> quotes = list(settings, "quotes");
        String[] lines = new String[quotes.size()];
        for (int i = 0; i < lines.length; i++) {
            Map<String, Object> quote = quotes.get(i); lines[i] = text(quote, "text");
            if (!text(quote, "voice").isEmpty() && !"Fernando Pessoa".equals(text(quote, "voice"))) lines[i] += " — " + text(quote, "voice");
        }
        new AlertDialog.Builder(activity).setTitle(R.string.pessoa_view_quotes).setItems(lines, (dialog, which) -> {
            Map<String, Object> quote = quotes.get(which);
            new AlertDialog.Builder(activity).setTitle(text(quote, "poem"))
                    .setMessage(text(quote, "text") + "\n\n" + text(quote, "voice") + "\n" + text(quote, "source"))
                    .setPositiveButton(R.string.close, null).show();
        }).setNegativeButton(R.string.close, null).show();
    }
    private String scheduleSummary(Map<String, Object> schedule) {
        String status = text(schedule, "status");
        int state = "active".equals(status) ? R.string.pessoa_active : "exhausted".equals(status) ? R.string.pessoa_exhausted
                : "finished".equals(status) ? R.string.pessoa_finished : R.string.pessoa_paused;
        String result = activity.getString(state) + " · " + text(schedule, "time") + "\n";
        result += "once".equals(text(schedule, "mode")) ? displayDate(text(schedule, "date")) : daysLabel(days(schedule));
        if (!text(schedule, "nextAt").isEmpty()) result += "\n" + activity.getString(R.string.pessoa_next, displayInstant(text(schedule, "nextAt")));
        if (!text(schedule, "lastSentAt").isEmpty()) result += "\n" + activity.getString(R.string.pessoa_last, displayInstant(text(schedule, "lastSentAt")));
        return result + "\n" + activity.getString(R.string.pessoa_remaining, number(schedule, "remaining"));
    }
    private String scheduleCompactSummary(Map<String, Object> schedule) {
        String status = text(schedule, "status");
        int state = "active".equals(status) ? R.string.pessoa_active : "exhausted".equals(status) ? R.string.pessoa_exhausted
                : "finished".equals(status) ? R.string.pessoa_finished : R.string.pessoa_paused;
        String frequency = "once".equals(text(schedule, "mode")) ? displayDate(text(schedule, "date")) : daysLabel(days(schedule));
        return activity.getString(state) + " · " + text(schedule, "time") + "\n" + frequency;
    }
    private void scheduleActions(Map<String, Object> schedule) {
        new AlertDialog.Builder(activity).setTitle(text(schedule, "recipientName"))
                .setItems(new String[]{activity.getString(R.string.pessoa_schedule_details), activity.getString(R.string.pessoa_edit_schedule), activity.getString(R.string.pessoa_delete_schedule)}, (dialog, which) -> {
                    if (which == 0) new AlertDialog.Builder(activity).setTitle(text(schedule, "recipientName")).setMessage(scheduleSummary(schedule)).setPositiveButton(R.string.close, null).show();
                    else if (which == 1) editSchedule(schedule);
                    else new AlertDialog.Builder(activity).setMessage(R.string.pessoa_delete_question).setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(R.string.pessoa_delete_schedule, (confirmation, button) -> mutate("deletePessoaSchedule", Backend.data("recipientId", text(schedule, "recipientId")), null)).show();
                }).setNegativeButton(R.string.cancel, null).show();
    }
    private void photoActions() {
        if (busy || !current()) return;
        new AlertDialog.Builder(activity).setTitle(R.string.profile_photo)
                .setItems(new String[]{activity.getString(R.string.choose_photo), activity.getString(R.string.remove_photo)}, (dialog, which) -> {
                    if (which == 0) picker.launch("image/*");
                    else new AlertDialog.Builder(activity).setMessage(R.string.remove_photo_question).setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(R.string.remove_photo, (confirmation, button) -> mutate("setPessoaPhoto", Backend.data("photo", null), null)).show();
                }).setNegativeButton(R.string.cancel, null).show();
    }
    private void editAbout() {
        if (!current() || busy) return;
        LinearLayout form = Ui.column(activity); form.setPadding(dp(20), dp(8), dp(20), dp(8));
        androidx.appcompat.widget.SwitchCompat automatic = new androidx.appcompat.widget.SwitchCompat(activity);
        automatic.setText(R.string.pessoa_about_automatic); automatic.setTextSize(15); automatic.setMinHeight(dp(48));
        automatic.setChecked(!Boolean.FALSE.equals(settings.get("aboutAutomatic"))); form.addView(automatic);
        TextView explanation = Ui.text(activity, activity.getString(R.string.pessoa_about_daily), 12, false);
        explanation.setPadding(0, 0, 0, dp(12)); form.addView(explanation);
        EditText field = Ui.input(activity, R.string.pessoa_about_hint);
        field.setSingleLine(false); field.setMaxLines(3); field.setText(text(settings, "about"));
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(139)}); form.addView(field);
        TextView count = Ui.text(activity, activity.getString(R.string.about_count, field.length()), 12, false);
        count.setGravity(Gravity.END); form.addView(count);
        field.setEnabled(!automatic.isChecked()); count.setVisibility(automatic.isChecked() ? View.GONE : View.VISIBLE);
        automatic.setOnCheckedChangeListener((button, checked) -> {
            field.setEnabled(!checked); count.setVisibility(checked ? View.GONE : View.VISIBLE);
        });
        field.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int length, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int length) { count.setText(activity.getString(R.string.about_count, s.length())); }
            public void afterTextChanged(android.text.Editable value) { }
        });
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.edit_about).setView(form)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.save, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Map<String, Object> input = Backend.data("automatic", automatic.isChecked());
            if (!automatic.isChecked()) input.put("text", field.getText().toString());
            mutate("setPessoaAbout", input, dialog);
        })); dialog.show();
    }
    private void editSchedule(Map<String, Object> existing) {
        if (!current() || busy) return;
        List<Map<String, Object>> recipients = list(settings, "recipients");
        if (recipients.isEmpty()) { Toast.makeText(activity, R.string.pessoa_no_contacts, Toast.LENGTH_LONG).show(); return; }
        ScrollView scroll = new ScrollView(activity); LinearLayout form = Ui.column(activity);
        form.setPadding(dp(20), dp(8), dp(20), dp(12)); scroll.addView(form);
        form.addView(Ui.text(activity, activity.getString(R.string.pessoa_recipient), 13, false));
        Spinner recipient = new Spinner(activity); String[] names = new String[recipients.size()]; int selected = 0;
        for (int i = 0; i < names.length; i++) {
            Map<String, Object> option = recipients.get(i);
            names[i] = Boolean.TRUE.equals(option.get("self")) ? activity.getString(R.string.pessoa_self_name, text(option, "name")) : text(option, "name");
            if (existing != null && text(existing, "recipientId").equals(text(option, "uid"))) selected = i;
        }
        recipient.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item, names));
        recipient.setSelection(selected); recipient.setEnabled(existing == null); form.addView(recipient);
        form.addView(Ui.text(activity, activity.getString(R.string.pessoa_frequency), 13, false));
        Spinner mode = new Spinner(activity);
        mode.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item, new String[]{activity.getString(R.string.pessoa_weekly), activity.getString(R.string.pessoa_once)}));
        mode.setSelection(existing != null && "once".equals(text(existing, "mode")) ? 1 : 0); form.addView(mode);
        Calendar tomorrow = Calendar.getInstance(ZONE); tomorrow.add(Calendar.DAY_OF_MONTH, 1);
        String[] date = {existing != null && !text(existing, "date").isEmpty() ? text(existing, "date") : new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT) {{ setTimeZone(ZONE); }}.format(tomorrow.getTime())};
        String[] time = {existing == null ? "09:00" : text(existing, "time")};
        boolean[] chosenDays = new boolean[7]; Arrays.fill(chosenDays, existing == null);
        if (existing != null) for (int day : days(existing)) chosenDays[day] = true;
        Button day = Ui.button(activity, R.string.pessoa_days, null); form.addView(day);
        Runnable updateDays = () -> { List<Integer> values = new ArrayList<>(); for (int i = 0; i < 7; i++) if (chosenDays[i]) values.add(i); day.setText(daysLabel(values)); };
        updateDays.run();
        day.setOnClickListener(v -> {
            boolean[] editing = chosenDays.clone();
            new AlertDialog.Builder(activity).setTitle(R.string.pessoa_days).setMultiChoiceItems(activity.getResources().getStringArray(R.array.pessoa_days), editing, (dialog, which, checked) -> editing[which] = checked)
                    .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.close, (dialog, button) -> { System.arraycopy(editing, 0, chosenDays, 0, 7); updateDays.run(); }).show();
        });
        Button dateButton = Ui.button(activity, R.string.pessoa_date, null); dateButton.setText(displayDate(date[0])); form.addView(dateButton);
        dateButton.setOnClickListener(v -> {
            String[] split = date[0].split("-");
            new DatePickerDialog(activity, (view, year, month, dayOfMonth) -> { date[0] = String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, dayOfMonth); dateButton.setText(displayDate(date[0])); },
                    Integer.parseInt(split[0]), Integer.parseInt(split[1]) - 1, Integer.parseInt(split[2])).show();
        });
        Button timeButton = Ui.button(activity, R.string.pessoa_time, null); timeButton.setText(activity.getString(R.string.pessoa_time_value, time[0])); form.addView(timeButton);
        timeButton.setOnClickListener(v -> {
            String[] split = time[0].split(":");
            new TimePickerDialog(activity, (view, hour, minute) -> { time[0] = String.format(Locale.ROOT, "%02d:%02d", hour, minute); timeButton.setText(activity.getString(R.string.pessoa_time_value, time[0])); }, Integer.parseInt(split[0]), Integer.parseInt(split[1]), true).show();
        });
        CheckBox enabled = new CheckBox(activity); enabled.setText(R.string.pessoa_enabled); enabled.setChecked(existing == null || Boolean.TRUE.equals(existing.get("enabled"))); form.addView(enabled);
        form.addView(Ui.text(activity, activity.getString(R.string.pessoa_timezone), 12, false));
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { day.setVisibility(position == 0 ? View.VISIBLE : View.GONE); dateButton.setVisibility(position == 1 ? View.VISIBLE : View.GONE); }
            public void onNothingSelected(AdapterView<?> parent) { }
        });
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(existing == null ? R.string.pessoa_new_schedule : R.string.pessoa_edit_schedule)
                .setView(scroll).setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.save, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<Integer> values = new ArrayList<>(); for (int i = 0; i < 7; i++) if (chosenDays[i]) values.add(i);
            if (mode.getSelectedItemPosition() == 0 && values.isEmpty()) { Toast.makeText(activity, R.string.pessoa_choose_days, Toast.LENGTH_SHORT).show(); return; }
            Map<String, Object> input = Backend.data("recipientId", text(recipients.get(recipient.getSelectedItemPosition()), "uid"), "enabled", enabled.isChecked(),
                    "mode", mode.getSelectedItemPosition() == 0 ? "weekly" : "once", "days", values, "date", date[0], "time", time[0]);
            mutate("savePessoaSchedule", input, dialog);
        })); dialog.show();
    }
    private void mutate(String action, Map<String, Object> input, AlertDialog dialog) {
        if (busy || !current()) return; busy = true;
        if (dialog != null) dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        Backend.call(action, input).addOnCompleteListener(activity, task -> {
            busy = false; if (!current()) return;
            if (dialog != null) dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
            if (task.isSuccessful()) {
                if (dialog != null) dialog.dismiss();
                if ("setPessoaPhoto".equals(action)) AvatarView.invalidatePhoto(botUid);
                load();
            } else {
                if ("setPessoaAbout".equals(action)) {
                    Exception failure = task.getException();
                    String message = failure instanceof Backend.ApiException && "invalid-argument".equals(((Backend.ApiException) failure).code)
                            ? activity.getString(R.string.pessoa_about_invalid) : Backend.error(activity, failure);
                    Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
                }
                else error(task.getException());
                if ("setPessoaAi".equals(action)) load();
            }
        });
    }
    private String errorText(Exception error) {
        String code = error instanceof Backend.ApiException ? ((Backend.ApiException) error).code : "";
        if ("pessoa-account-conflict".equals(code)) return activity.getString(R.string.pessoa_account_conflict);
        if ("invalid-argument".equals(code)) return activity.getString(R.string.pessoa_invalid_schedule);
        return Backend.error(activity, error);
    }
    private void error(Exception error) { Toast.makeText(activity, errorText(error), Toast.LENGTH_LONG).show(); }
    private static String text(Map<String, Object> map, String key) { Object value = map.get(key); return value == null ? "" : value.toString(); }
    private static int number(Map<String, Object> map, String key) { return map.get(key) instanceof Number ? ((Number) map.get(key)).intValue() : 0; }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> list(Map<String, Object> map, String key) {
        return map.get(key) instanceof List ? (List<Map<String, Object>>) map.get(key) : Collections.emptyList();
    }
    private static List<Integer> days(Map<String, Object> map) {
        List<Integer> result = new ArrayList<>(); Object values = map.get("days");
        if (values instanceof List) for (Object day : (List<?>) values) if (day instanceof Number) result.add(((Number) day).intValue());
        return result;
    }
    private String daysLabel(List<Integer> days) {
        if (days.size() == 7) return activity.getString(R.string.pessoa_every_day);
        if (days.isEmpty()) return activity.getString(R.string.pessoa_days);
        String[] labels = activity.getResources().getStringArray(R.array.pessoa_days);
        List<String> selected = new ArrayList<>(); for (int day : days) if (day >= 0 && day < 7) selected.add(labels[day]);
        return android.text.TextUtils.join(", ", selected);
    }
    private static String displayDate(String value) { String[] split = value.split("-"); return split.length == 3 ? split[2] + "/" + split[1] + "/" + split[0] : value; }
    private static String displayInstant(String value) {
        try {
            SimpleDateFormat source = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT); source.setTimeZone(TimeZone.getTimeZone("UTC"));
            SimpleDateFormat output = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()); output.setTimeZone(ZONE);
            return output.format(source.parse(value));
        } catch (Exception ignored) { return value; }
    }
    private int dp(int value) { return Ui.dp(activity, value); }
    @Override public void onDestroy(LifecycleOwner owner) { if (usagePage != null) usagePage.dismiss(); if (page != null) page.dismiss(); }
}
