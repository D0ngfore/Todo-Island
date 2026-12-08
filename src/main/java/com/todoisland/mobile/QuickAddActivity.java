package com.todoisland.mobile;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

public final class QuickAddActivity extends Activity {
    private static final int NOTIFICATIONS = 1;
    static final int TITLE_LIMIT = 400;
    private static final int BATCH_TASK_LIMIT = 24;
    static final int BATCH_INPUT_LIMIT = TITLE_LIMIT * BATCH_TASK_LIMIT;
    static final String WEEKLY = "quick_add_weekly";
    static final String BY_LINE = "quick_add_by_line";
    private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n|[\\n\\r\\u2028\\u2029]");
    private static final Pattern EDGE_SPACE = Pattern.compile("^[\\s\\p{Z}]+|[\\s\\p{Z}]+$");
    private static final Pattern BULLET = Pattern.compile("^(?:[-*•▪☐□][\\s\\p{Z}]+|[0-9０-９]{1,2}[、)）][\\s\\p{Z}]*"
            + "|[0-9０-９]{1,2}[.．][\\s\\p{Z}]+)");
    private Store store;
    private EditText input;
    private Spinner scope;
    private CheckBox byLine;
    private TextView heading, title, details, mode, adjustTime, save;
    private boolean plain, saved;
    private ZonedDateTime writtenAt, customReminder;
    private QuickTaskText draft;
    private List<QuickTaskText> drafts = Collections.emptyList();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        getWindow().setStatusBarColor(Ui.BACK);
        getWindow().setNavigationBarColor(Ui.BACK);
        LinearLayout screen = Ui.column(this);
        screen.setBackgroundColor(Ui.BACK);
        screen.setOnApplyWindowInsetsListener((v, insets) -> {
            int left = insets.getSystemWindowInsetLeft(), top = insets.getSystemWindowInsetTop();
            int right = insets.getSystemWindowInsetRight(), bottom = insets.getSystemWindowInsetBottom();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                left = safe.left;
                top = safe.top;
                right = safe.right;
                bottom = safe.bottom;
            }
            v.setPadding(Ui.dp(this, 18) + left, top + Ui.dp(this, 24),
                    Ui.dp(this, 18) + right, bottom + Ui.dp(this, 14));
            return insets;
        });
        LinearLayout card = Ui.card(this);
        boolean startByLine = state == null ? getIntent().getBooleanExtra(BY_LINE, false) : state.getBoolean("byLine");
        heading = Ui.label(this, "", 25, Ui.INK, true);
        card.addView(heading);
        Ui.gap(card, 14);
        input = Ui.input(this, startByLine ? "每行输入一条待办" : "例如：明天晚上提醒我写作业", true);
        input.setFilters(new InputFilter[]{(source, start, end, dest, destStart, destEnd) -> {
            if (dest.length() - (destEnd - destStart) + (end - start) <= BATCH_INPUT_LIMIT) return null;
            input.post(() -> input.setError("一次最多 " + BATCH_INPUT_LIMIT + " 字，请分段粘贴"));
            return dest.subSequence(destStart, destEnd);
        }});
        input.setMinLines(2);
        input.setMaxLines(6);
        if (state != null) input.setText(state.getString("text", ""));
        else input.setText(PrivacyNotice.sharedText(getIntent(), BATCH_INPUT_LIMIT));
        input.setSelection(input.length());
        card.addView(input, Ui.MATCH, Ui.WRAP);
        int defaultScope = getIntent().getBooleanExtra(WEEKLY, false) ? 1 : 0;
        scope = TaskDialogs.choices(this, new String[]{"日待办", "周待办"}, state == null ? defaultScope : state.getInt("scope"));
        TaskDialogs.field(card, "保存到", scope);
        byLine = TaskDialogs.option(this, "每行一条待办");
        byLine.setChecked(startByLine);
        card.addView(byLine, Ui.MATCH, Ui.WRAP);
        plain = state != null && state.getBoolean("plain");
        saved = state != null && state.getBoolean("saved");
        writtenAt = state == null ? ZonedDateTime.now() : ZonedDateTime.parse(state.getString("clock"));
        String custom = state == null ? null : state.getString("customTime");
        if (custom != null) customReminder = ZonedDateTime.parse(custom);

        Ui.gap(card, 12);
        LinearLayout preview = Ui.column(this);
        preview.setBackground(Ui.shape(this, Ui.BACK, 12, 0));
        Ui.pad(preview, 12);
        title = Ui.label(this, "", 15, Ui.INK, true);
        title.setMaxLines(3);
        preview.addView(title);
        Ui.gap(preview, 4);
        details = Ui.label(this, "", 12, Ui.MUTED, false);
        preview.addView(details);
        card.addView(preview);
        LinearLayout options = Ui.row(this);
        mode = Ui.button(this, "使用原文", false, () -> {
            plain = !plain;
            customReminder = null;
            updatePreview();
        });
        options.addView(mode);
        adjustTime = Ui.button(this, "调整提醒时间", false, () -> {
            ZonedDateTime initial = effectiveReminder();
            if (initial == null) initial = ZonedDateTime.now().plusHours(1);
            TaskDialogs.pickReminder(this, initial, chosen -> {
                customReminder = chosen;
                updatePreview();
            });
        });
        options.addView(adjustTime);
        card.addView(options);
        LinearLayout actions = Ui.row(this);
        Ui.weight(actions, Ui.button(this, "取消", false, this::finish));
        Ui.gap(actions, 8);
        save = Ui.button(this, "保存", true, this::save);
        Ui.weight(actions, save);
        Ui.padding(actions, 0, 8, 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(card, Ui.MATCH, Ui.WRAP);
        screen.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        screen.addView(actions, Ui.MATCH, Ui.WRAP);
        setContentView(screen);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable value) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                writtenAt = ZonedDateTime.now();
                customReminder = null;
                updatePreview();
            }
        });
        scope.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int position, long id) { updatePreview(); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        byLine.setOnCheckedChangeListener((view, checked) -> {
            customReminder = null;
            updatePreview();
        });
        updatePreview();
        PrivacyNotice.first(this, store);
        if (!saved) {
            input.requestFocus();
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private void updatePreview() {
        String source = input.getText().toString();
        List<String> lines = taskLines(source);
        byLine.setVisibility(byLine.isChecked() || lines.size() > 1 ? View.VISIBLE : View.GONE);
        heading.setText(byLine.isChecked() ? "批量建待办" : "一句话建待办");
        if (byLine.isChecked()) {
            previewLines(lines);
            return;
        }
        if (source.trim().length() > TITLE_LIMIT) {
            drafts = Collections.emptyList();
            title.setText("文字超过单条待办的 400 字上限");
            details.setText(lines.size() > 1 ? "勾选「每行一条待办」，或缩短文字后保存。" : "请缩短文字后保存。");
            mode.setVisibility(View.GONE);
            adjustTime.setVisibility(View.GONE);
            save.setEnabled(false);
            return;
        }
        QuickTaskText smart = QuickTaskText.parse(source, writtenAt, time -> ReminderDefaults.minutes(store, time));
        draft = plain ? QuickTaskText.plain(source) : smart;
        if (customReminder != null && !draft.multiple()) draft = draft.withReminder(customReminder);
        drafts = Collections.singletonList(draft);
        boolean empty = draft.entries.get(0).title.isEmpty();
        boolean weekly = scope.getSelectedItemPosition() == 1;
        title.setText(empty ? "保存前预览" : draft.multiple()
                ? "识别到 " + draft.entries.size() + " 条待办" : draft.entries.get(0).title);
        ZonedDateTime now = ZonedDateTime.now();
        boolean past = draft.hasReminder() && !draft.hasSchedulableReminder(now);
        boolean invalid = draft.invalid;
        String reminder = weekly && draft.urgent && !draft.hasReminder()
                ? ReminderDefaults.weekendHint(store) : draft.reminderPreview(draft.multiple(), now);
        details.setText(empty ? "识别日期、时间和「紧急」" : invalid
                ? "日期或时间无效。请修改，或使用原文。"
                : (weekly ? "周待办" : "今天") + (draft.urgent ? " · 紧急" : "")
                + (draft.multiple() ? "\n\n" : " · ") + reminder
                + (past ? "\n提醒时间已过去，请修改时间或使用原文保存。" : ""));
        mode.setVisibility(smart.recognized() ? View.VISIBLE : View.GONE);
        mode.setText(plain ? "恢复自动识别" : "使用原文");
        adjustTime.setVisibility(empty || draft.multiple() ? View.GONE : View.VISIBLE);
        save.setEnabled(!empty && !past && !invalid && !saved);
    }

    static List<String> taskLines(String source) {
        List<String> lines = new ArrayList<>();
        for (String raw : LINE_BREAK.split(source)) {
            String text = EDGE_SPACE.matcher(raw).replaceAll("");
            text = BULLET.matcher(text).replaceFirst("");
            if (!text.isEmpty()) lines.add(text);
        }
        return lines;
    }

    private void previewLines(List<String> lines) {
        adjustTime.setVisibility(View.GONE);
        mode.setText(plain ? "恢复自动识别" : "使用原文");
        boolean weekly = scope.getSelectedItemPosition() == 1;
        ZonedDateTime now = ZonedDateTime.now();
        List<QuickTaskText> batch = new ArrayList<>();
        StringBuilder preview = new StringBuilder();
        String error = "";
        boolean recognized = false;
        int count = 0;
        for (int i = 0; i < lines.size() && count < BATCH_TASK_LIMIT; i++) {
            String line = lines.get(i);
            if (line.length() > TITLE_LIMIT) {
                error = "第 " + (i + 1) + " 条超过 400 字，请缩短该行。";
                break;
            }
            QuickTaskText smart = QuickTaskText.parse(line, writtenAt, time -> ReminderDefaults.minutes(store, time));
            recognized |= smart.recognized();
            QuickTaskText parsed = plain ? QuickTaskText.plain(line) : smart;
            if (parsed.invalid || parsed.hasReminder() && !parsed.hasSchedulableReminder(now)) {
                error = "第 " + (i + 1) + " 条"
                        + (parsed.invalid ? "日期或时间无效" : "提醒时间已过去")
                        + "，请改时间或选择使用原文。";
                break;
            }
            batch.add(parsed);
            for (QuickTaskText.Entry entry : parsed.entries) {
                if (count > 0) preview.append("\n\n");
                preview.append(++count).append(". ").append(entry.title).append('\n');
                if (parsed.urgent) preview.append("紧急 · ");
                preview.append(weekly && parsed.urgent && !parsed.hasReminder()
                        ? ReminderDefaults.weekendHint(store) : entry.reminderLabel(now));
            }
        }
        if (count > BATCH_TASK_LIMIT || (error.isEmpty() && batch.size() < lines.size())) {
            error = "一次最多添加 " + BATCH_TASK_LIMIT + " 条待办，请分批保存。";
        }
        drafts = batch;
        mode.setVisibility(recognized || plain ? View.VISIBLE : View.GONE);
        title.setText(!error.isEmpty() ? "请检查批量输入" : count == 0 ? "保存前预览" : "将添加 " + count + " 条待办");
        details.setText(!error.isEmpty() ? error : count == 0 ? "每行输入一条待办" : preview.toString());
        save.setEnabled(count > 0 && error.isEmpty() && !saved);
    }

    private ZonedDateTime effectiveReminder() {
        QuickTaskText.Entry entry = draft.entries.get(0);
        return entry.secondReminder != null && !entry.reminder.isAfter(ZonedDateTime.now())
                ? entry.secondReminder : entry.reminder;
    }

    private void save() {
        updatePreview();
        if (!save.isEnabled()) return;
        saved = true;
        save.setEnabled(false);
        boolean weekly = scope.getSelectedItemPosition() == 1;
        ZonedDateTime now = ZonedDateTime.now();
        boolean hasReminder = drafts.stream().anyMatch(item -> item.hasSchedulableReminder(now) || weekly && item.urgent);
        int count = drafts.stream().mapToInt(item -> item.entries.size()).sum();
        store.addQuickTasks(weekly, drafts, false, now);
        Toast.makeText(this, "已添加 " + count + " 条" + (weekly ? "周待办" : "日待办"), Toast.LENGTH_SHORT).show();
        if (hasReminder && android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
            return;
        }
        if (hasReminder && !TaskRefresh.notificationsAllowed(this)) noticeDisabled();
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("text", input.getText().toString());
        out.putInt("scope", scope.getSelectedItemPosition());
        out.putString("clock", writtenAt.toString());
        if (customReminder != null) out.putString("customTime", customReminder.toString());
        out.putBoolean("plain", plain);
        out.putBoolean("saved", saved);
        out.putBoolean("byLine", byLine.isChecked());
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == NOTIFICATIONS) {
            if (TaskRefresh.notificationsAllowed(this)) TaskRefresh.request(this);
            else noticeDisabled();
            finish();
        }
    }

    private void noticeDisabled() {
        Toast.makeText(this, "待办已保存。请开启待办岛通知以接收提醒。", Toast.LENGTH_LONG).show();
    }
}
