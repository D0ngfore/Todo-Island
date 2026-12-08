package com.todoisland.mobile;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

final class TodoBoard extends LinearLayout {
    private static final DateTimeFormatter REMINDER_LABEL = DateTimeFormatter.ofPattern("MM/dd HH:mm");
    private static final DateTimeFormatter CLOCK_LABEL = DateTimeFormatter.ofPattern("HH:mm");
    private final Store store;
    private final Section daily, weekly;
    private final Runnable onEdit;
    private final Runnable expireUndo = this::dismissUndo;
    private View undoBanner;

    TodoBoard(Context c, boolean sideBySide, boolean compact, Runnable onEdit) {
        super(c);
        setOrientation(sideBySide ? HORIZONTAL : VERTICAL);
        store = new Store(c);
        this.onEdit = onEdit;
        daily = new Section(false, compact);
        weekly = new Section(true, compact);
        if (sideBySide) {
            Ui.weight(this, daily.card);
            Ui.gap(this, 10);
            Ui.weight(this, weekly.card);
        } else {
            addView(daily.card, Ui.MATCH, Ui.WRAP);
            Ui.gap(this, 11);
            addView(weekly.card, Ui.MATCH, Ui.WRAP);
        }
        refresh();
    }

    View sectionView(boolean weekly) { return weekly ? this.weekly.card : daily.card; }

    Bundle saveDrafts() {
        Bundle drafts = new Bundle();
        drafts.putBundle("daily", daily.saveDraft());
        drafts.putBundle("weekly", weekly.saveDraft());
        return drafts;
    }

    void restoreDrafts(Bundle drafts) {
        if (drafts == null) return;
        daily.restoreDraft(drafts.getBundle("daily"));
        weekly.restoreDraft(drafts.getBundle("weekly"));
        refresh();
    }

    void refresh() {
        LocalDate now = LocalDate.now();
        List<Store.Task> tasks = store.tasks(now);
        daily.draw(tasks);
        weekly.draw(tasks);
    }

    private void edited() {
        refresh();
        onEdit.run();
    }

    private void offerUndo(MainActivity activity, Store.Task task, long completed) {
        dismissUndo();
        FrameLayout host = activity.findViewById(android.R.id.content);
        LinearLayout bar = Ui.row(activity);
        bar.setBackground(Ui.shape(activity, Ui.DARK, 15, 0));
        bar.setElevation(Ui.dp(activity, 8));
        Ui.padding(bar, 15, 6, 6, 6);
        TextView message = Ui.label(activity, "已完成 · " + task.text, 14, Ui.SURFACE, false);
        message.setMaxLines(2);
        message.setEllipsize(TextUtils.TruncateAt.END);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.weight(bar, message);
        Ui.gap(bar, 8);
        bar.addView(Ui.button(activity, "撤销", false, () -> {
            dismissUndo();
            if (store.undoCompletion(task.id, completed)) edited();
        }));
        int margin = Ui.dp(activity, 16);
        int available = host.getWidth() > 0 ? host.getWidth()
                : Ui.dp(activity, activity.getResources().getConfiguration().screenWidthDp);
        int width = Math.min(Ui.dp(activity, 440), Math.max(1, available - 2 * margin));
        FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(width, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bounds.bottomMargin = margin + bottomInset(host.getRootWindowInsets());
        bar.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = margin + bottomInset(insets);
            if (bounds.bottomMargin != bottom) {
                bounds.bottomMargin = bottom;
                view.setLayoutParams(bounds);
            }
            return insets;
        });
        undoBanner = bar;
        host.addView(bar, bounds);
        bar.requestApplyInsets();
        int time = 5_000;
        if (Build.VERSION.SDK_INT >= 29) {
            AccessibilityManager accessibility = activity.getSystemService(AccessibilityManager.class);
            time = accessibility.getRecommendedTimeoutMillis(time,
                    AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS);
        }
        postDelayed(expireUndo, time);
    }

    private static int bottomInset(WindowInsets insets) {
        if (insets == null) return 0;
        if (Build.VERSION.SDK_INT >= 30) {
            return insets.getInsets(WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime()).bottom;
        }
        return insets.getSystemWindowInsetBottom();
    }

    private void dismissUndo() {
        removeCallbacks(expireUndo);
        View bar = undoBanner;
        undoBanner = null;
        if (bar != null && bar.getParent() instanceof ViewGroup) ((ViewGroup) bar.getParent()).removeView(bar);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(expireUndo);
        View bar = undoBanner;
        undoBanner = null;
        if (bar != null && bar.getParent() instanceof ViewGroup) {
            ViewGroup host = (ViewGroup) bar.getParent();
            bar.setVisibility(View.GONE);
            host.post(() -> host.removeView(bar));
        }
        super.onDetachedFromWindow();
    }

    private final class Section {
        final boolean weekly, compact;
        final LinearLayout card, rows;
        final TextView summary;
        final EditText input;
        final CheckBox urgent;
        final LinearLayout preview;
        final TextView interpreted, original;
        QuickTaskText draft;
        ZonedDateTime writtenAt = ZonedDateTime.now();
        boolean expanded, plain, restoring;

        Section(boolean weekly, boolean compact) {
            this.weekly = weekly;
            this.compact = compact;
            expanded = compact;
            Context c = getContext();
            card = Ui.card(c);
            if (compact) Ui.pad(card, 10);
            LinearLayout heading = Ui.row(c);
            TextView title = Ui.label(c, weekly ? "周待办" : "日待办", compact ? 16 : 20, Ui.INK, true);
            if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            Ui.weight(heading, title);
            summary = Ui.label(c, "", 12, Ui.MUTED, false);
            if (!compact) {
                summary.setBackground(Ui.shape(c, Ui.PALE, 11, 0));
                Ui.padding(summary, 8, 6, 8, 6);
            }
            heading.addView(summary);
            if (!compact && c instanceof MainActivity) {
                Ui.gap(heading, 6);
                TextView bulk = Ui.button(c, "批量", false, () -> c.startActivity(new Intent(c, QuickAddActivity.class)
                        .putExtra(QuickAddActivity.WEEKLY, weekly).putExtra(QuickAddActivity.BY_LINE, true)));
                bulk.setTextSize(12);
                Ui.padding(bulk, 7, 2, 7, 2);
                bulk.setContentDescription(weekly ? "批量添加周待办" : "批量添加日待办");
                heading.addView(bulk, Ui.WRAP, Ui.WRAP);
            }
            card.addView(heading);
            Ui.gap(card, compact ? 8 : 11);
            rows = Ui.column(c);
            if (compact) {
                Ui.line(card);
                card.addView(rows);
                Ui.gap(card, 8);
            }
            LinearLayout add = Ui.row(c);
            input = Ui.input(c, weekly ? "加一条周待办" : "加一条今天的待办", false);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(400)});
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setOnEditorActionListener((field, id, event) -> {
                if (id == EditorInfo.IME_ACTION_DONE || event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN) {
                    add();
                    return true;
                }
                return false;
            });
            Ui.weight(add, input);
            Ui.gap(add, 8);
            TextView addButton = Ui.button(c, "＋", true, this::add);
            addButton.setTextSize(21);
            Ui.padding(addButton, 0, 0, 0, 0);
            addButton.setContentDescription(weekly ? "添加周待办" : "添加日待办");
            add.addView(addButton, Ui.dp(c, 46), Ui.dp(c, 46));
            card.addView(add);
            preview = Ui.row(c);
            interpreted = Ui.label(c, "", 12, Ui.MUTED, false);
            Ui.weight(preview, interpreted);
            original = Ui.button(c, "使用原文", false, () -> {
                plain = !plain;
                previewText();
            });
            preview.addView(original, Ui.WRAP, Ui.WRAP);
            card.addView(preview);
            urgent = TaskDialogs.option(c, "紧急事项");
            if (!compact) {
                urgent.setTextSize(13);
                urgent.setMinHeight(Ui.dp(c, 42));
                Ui.padding(urgent, 4, 0, 4, 0);
            }
            card.addView(urgent);
            if (!compact) {
                Ui.line(card);
                card.addView(rows);
            }
            if (weekly) urgent.setOnCheckedChangeListener((button, checked) -> {
                if (!restoring) previewText();
            });
            input.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void afterTextChanged(Editable text) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (restoring) return;
                    plain = false;
                    writtenAt = ZonedDateTime.now();
                    previewText();
                }
            });
            previewText();
        }

        Bundle saveDraft() {
            Bundle state = new Bundle();
            state.putString("text", input.getText().toString());
            state.putString("writtenAt", writtenAt.toString());
            state.putBoolean("urgent", urgent.isChecked());
            state.putBoolean("plain", plain);
            state.putBoolean("expanded", expanded);
            state.putInt("selectionStart", input.getSelectionStart());
            state.putInt("selectionEnd", input.getSelectionEnd());
            return state;
        }

        void restoreDraft(Bundle state) {
            if (state == null) return;
            restoring = true;
            input.setText(state.getString("text", ""));
            urgent.setChecked(state.getBoolean("urgent"));
            plain = state.getBoolean("plain");
            expanded = state.getBoolean("expanded", expanded);
            writtenAt = ZonedDateTime.parse(state.getString("writtenAt", writtenAt.toString()));
            int start = state.getInt("selectionStart", -1);
            int end = state.getInt("selectionEnd", -1);
            if (start >= 0 && end >= 0) input.setSelection(Math.min(start, input.length()), Math.min(end, input.length()));
            restoring = false;
            previewText();
        }

        void previewText() {
            String source = input.getText().toString();
            QuickTaskText smart = QuickTaskText.parse(source, writtenAt, time -> ReminderDefaults.minutes(store, time));
            draft = plain ? QuickTaskText.plain(source) : smart;
            preview.setVisibility(smart.recognized() ? View.VISIBLE : View.GONE);
            original.setText(plain ? "恢复识别" : "使用原文");
            if (draft.invalid) {
                interpreted.setText("日期或时间无效，请修改或使用原文。");
            } else if (plain) {
                interpreted.setText(weekly && urgent.isChecked()
                        ? "使用原文 · " + ReminderDefaults.weekendHint(store) : "使用原文 · 无自动识别提醒");
            } else if (weekly && (draft.urgent || urgent.isChecked()) && !draft.hasReminder()) {
                interpreted.setText(draft.entries.get(0).title + "\n" + ReminderDefaults.weekendHint(store));
            } else {
                interpreted.setText(draft.reminderPreview(true, ZonedDateTime.now())
                        + (draft.urgent ? " · 紧急" : ""));
            }
        }

        void add() {
            previewText();
            if (draft.entries.get(0).title.isEmpty()) return;
            ZonedDateTime now = ZonedDateTime.now();
            boolean hasReminder = draft.hasSchedulableReminder(now);
            boolean weekendReminder = weekly && (urgent.isChecked() || draft.urgent);
            if (draft.invalid || draft.hasReminder() && !hasReminder) {
                input.setError("请修改提醒时间，或选择使用原文");
                return;
            }
            store.addQuickTasks(weekly, draft, urgent.isChecked(), now);
            input.setText("");
            urgent.setChecked(false);
            edited();
            Context context = getContext();
            if ((hasReminder || weekendReminder) && !TaskRefresh.notificationsAllowed(context)) {
                if (context instanceof MainActivity) ((MainActivity) context).enableTaskNotifications();
                else Toast.makeText(context, "请在待办岛设置中启用通知", Toast.LENGTH_LONG).show();
            }
        }

        void draw(List<Store.Task> tasks) {
            Context c = getContext();
            int left = Store.remaining(tasks, weekly);
            summary.setText(left + " 项未完成");
            rows.removeAllViews();
            boolean any = false;
            int completed = 0;
            for (Store.Task task : tasks) {
                if (task.weekly != weekly) continue;
                if (task.done) {
                    completed++;
                    if (!expanded) continue;
                }
                if (any && !compact) Ui.line(rows);
                any = true;
                LinearLayout item = Ui.row(c);
                item.setMinimumHeight(Ui.dp(c, compact ? 46 : 55));
                CheckBox check = new CheckBox(c);
                check.setChecked(task.done);
                check.setContentDescription(task.text + (task.done ? "，已完成" : "，未完成"));
                check.setOnCheckedChangeListener((view, done) -> {
                    long completedAt = store.setDone(task.id, done);
                    edited();
                    if (completedAt > 0 && c instanceof MainActivity) offerUndo((MainActivity) c, task, completedAt);
                });
                item.addView(check, Ui.dp(c, compact ? 42 : 46), Ui.dp(c, compact ? 44 : 48));
                LinearLayout text = Ui.column(c);
                if (!compact) Ui.padding(text, 0, 8, 0, 8);
                TextView title = Ui.label(c, (task.pinned ? "◆ " : "") + task.displayText(), 15, task.done ? Ui.MUTED : Ui.INK, task.pinned);
                if (task.done) title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                if (!compact) title.setLineSpacing(Ui.dp(c, 2), 1);
                boolean exam = !task.done && ExamReminder.matches(task.text);
                LinearLayout heading = exam ? Ui.row(c) : null;
                if (exam) {
                    Ui.weight(heading, title);
                    text.addView(heading);
                    TextView supplies = Ui.label(c, ExamReminder.SUPPLIES, 11, ExamReminder.COLOR, false);
                    Ui.padding(supplies, 0, 2, 0, 3);
                    text.addView(supplies);
                } else text.addView(title);
                long nextReminder = task.nextReminderAt(System.currentTimeMillis());
                if (!task.done && (nextReminder > 0 || task.repeat > 0)) {
                    String hint = task.repeat == 1 ? "每天重复" : task.repeat == 2 ? "每周重复" : "";
                    if (nextReminder > 0) {
                        ZonedDateTime start = Instant.ofEpochMilli(nextReminder).atZone(ZoneId.systemDefault());
                        String when = start.format(REMINDER_LABEL);
                        boolean range = task.eventDurationMinutes > 0
                                && (nextReminder == task.reminder || nextReminder == task.secondReminder);
                        if (range) {
                            ZonedDateTime finish = start.plusMinutes(task.eventDurationMinutes);
                            when += "–" + finish.format(finish.toLocalDate().equals(start.toLocalDate()) ? CLOCK_LABEL : REMINDER_LABEL);
                        }
                        hint = hint.isEmpty() ? when + (range ? " 开始时提醒" : " 提醒") : hint + " · " + when;
                    }
                    TextView reminder = Ui.label(c, hint, 11, Ui.MUTED, false);
                    if (!compact) Ui.padding(reminder, 0, 4, 0, 0);
                    text.addView(reminder);
                }
                if (task.urgentWeekend()) {
                    TextView weekend = Ui.label(c, ReminderDefaults.weekendHint(store), 11, Ui.MUTED, false);
                    if (!compact) Ui.padding(weekend, 0, 4, 0, 0);
                    text.addView(weekend);
                }
                Ui.weight(item, text);
                boolean editable = c instanceof MainActivity;
                TextView action = Ui.label(c, editable ? "⋯" : "×", 22, Ui.MUTED, false);
                action.setGravity(android.view.Gravity.CENTER);
                action.setContentDescription((editable ? "管理 " : "删除 ") + task.text);
                if (editable) {
                    action.setFocusable(true);
                    action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24285A9D), null,
                            Ui.shape(c, Ui.SURFACE, 20, 0)));
                }
                action.setOnClickListener(v -> {
                    if (!editable) { store.delete(task.id); edited(); return; }
                    PopupMenu menu = new PopupMenu(c, action);
                    menu.getMenu().add(task.pinned ? "取消置顶" : "置顶").setOnMenuItemClickListener(m -> {
                        store.setFlags(task.id, !task.pinned, null);
                        edited();
                        return true;
                    });
                    menu.getMenu().add(task.urgent ? "取消紧急" : "设为紧急").setOnMenuItemClickListener(m -> {
                        store.setFlags(task.id, null, !task.urgent);
                        edited();
                        if (!task.urgent && task.weekly && !task.done && !TaskRefresh.notificationsAllowed(c)) {
                            ((MainActivity) c).enableTaskNotifications();
                        }
                        return true;
                    });
                    if (!task.done) menu.getMenu().add("改提醒时间").setOnMenuItemClickListener(m -> {
                        TaskDialogs.quickReminder((MainActivity) c, store, task, TodoBoard.this::edited);
                        return true;
                    });
                    menu.getMenu().add("编辑").setOnMenuItemClickListener(m -> {
                        TaskDialogs.edit(c, store, task, TodoBoard.this::edited);
                        return true;
                    });
                    menu.getMenu().add("删除").setOnMenuItemClickListener(m -> {
                        store.delete(task.id);
                        edited();
                        return true;
                    });
                    menu.show();
                });
                if (exam) heading.addView(action, Ui.dp(c, compact ? 42 : 46), Ui.dp(c, compact ? 36 : 48));
                else item.addView(action, Ui.dp(c, compact ? 42 : 46), Ui.dp(c, compact ? 44 : 48));
                rows.addView(item);
            }
            if (!any) {
                TextView empty = Ui.label(c, completed > 0 ? "没有未完成项" : weekly ? "暂无周待办" : "今天还没有待办",
                        14, Ui.MUTED, false);
                Ui.padding(empty, 2, 15, 0, 10);
                rows.addView(empty);
            }
            if (completed > 0 && c instanceof MainActivity) {
                String caption = (expanded ? "收起已完成" : "查看已完成") + "（" + completed + "）";
                rows.addView(Ui.button(c, caption, false, () -> { expanded = !expanded; refresh(); }));
            }
        }
    }
}
