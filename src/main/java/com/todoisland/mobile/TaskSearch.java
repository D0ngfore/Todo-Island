package com.todoisland.mobile;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

final class TaskSearch {
    private static final String[] SCOPES = {"全部", "日待办", "周待办"};
    private static final String[] STATES = {"全部状态", "未完成", "已完成"};
    private static final DateTimeFormatter REMINDER = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.ROOT);

    private final MainActivity activity;
    private final Store store;
    private final Runnable changed;
    private final EditText input;
    private final TextView clear, count, undo;
    private final CheckBox urgentOnly;
    private final TextView[] scopeButtons, stateButtons;
    private final ListView list;
    private final ResultAdapter adapter;
    private final AlertDialog dialog;
    private final SharedPreferences.OnSharedPreferenceChangeListener taskUpdates = (prefs, key) -> {
        if ("tasks".equals(key)) reload();
    };
    private List<Store.Task> tasks = Collections.emptyList();
    private int scope, state;
    private String undoId;
    private long undoneCompletionTime;

    static void show(MainActivity activity, Store store, Runnable changed) {
        new TaskSearch(activity, store, changed).open();
    }

    private TaskSearch(MainActivity activity, Store store, Runnable changed) {
        this.activity = activity;
        this.store = store;
        this.changed = changed;
        LinearLayout form = Ui.column(activity);
        Ui.padding(form, 20, 8, 20, 4);
        form.setFocusableInTouchMode(true);
        LinearLayout entry = Ui.row(activity);
        input = Ui.input(activity, "搜索待办标题", false);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            return true;
        });
        Ui.weight(entry, input);
        clear = Ui.button(activity, "清空", false, () -> input.setText(""));
        LinearLayout.LayoutParams clearLayout = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        clearLayout.setMarginStart(Ui.dp(activity, 6));
        entry.addView(clear, clearLayout);
        form.addView(entry, Ui.MATCH, Ui.WRAP);

        Ui.gap(form, 10);
        scopeButtons = addFilters(form, SCOPES, index -> {
            scope = index;
            filter(true);
        });
        Ui.gap(form, 5);
        stateButtons = addFilters(form, STATES, index -> {
            state = index;
            filter(true);
        });
        Ui.gap(form, 6);
        LinearLayout summary = Ui.row(activity);
        count = Ui.label(activity, "", 12, Ui.MUTED, false);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.weight(summary, count);
        urgentOnly = TaskDialogs.option(activity, "只看紧急");
        urgentOnly.setTextSize(12);
        urgentOnly.setMinimumHeight(Ui.dp(activity, 40));
        summary.addView(urgentOnly);
        form.addView(summary, Ui.MATCH, Ui.WRAP);
        Ui.gap(form, 5);

        FrameLayout results = new FrameLayout(activity);
        list = new ListView(activity);
        list.setDivider(Ui.shape(activity, Ui.STROKE, 0, 0));
        list.setDividerHeight(Ui.dp(activity, 1));
        list.setSelector(new RippleDrawable(ColorStateList.valueOf(0x22285a9d),
                null, Ui.shape(activity, Ui.SURFACE, 8, 0)));
        results.addView(list, Ui.MATCH, Ui.MATCH);
        TextView empty = Ui.label(activity, "没有符合条件的待办", 14, Ui.MUTED, false);
        empty.setGravity(Gravity.CENTER);
        results.addView(empty, Ui.MATCH, Ui.MATCH);
        list.setEmptyView(empty);
        adapter = new ResultAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (!(view instanceof ResultRow)) return;
            String taskId = ((ResultRow) view).taskId;
            Store.Task task = adapter.findTask(taskId);
            if (task == null) return;
            hideKeyboard();
            TaskDialogs.edit(activity, store, task, changed);
        });
        int viewport = Math.max(100, Math.min(330, activity.getResources().getConfiguration().screenHeightDp / 2));
        form.addView(results, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(activity, viewport), 1));
        undo = Ui.button(activity, "撤销完成", false, this::undoLastCompletion);
        undo.setVisibility(View.GONE);
        form.addView(undo, Ui.MATCH, Ui.WRAP);
        form.requestFocus();

        dialog = new AlertDialog.Builder(activity).setTitle("查找待办")
                .setView(form).setPositiveButton("关闭", null).create();
        dialog.setOnDismissListener(unused -> store.prefs.unregisterOnSharedPreferenceChangeListener(taskUpdates));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter(true); }
            @Override public void afterTextChanged(Editable s) {}
        });
        urgentOnly.setOnCheckedChangeListener((button, checked) -> filter(true));
    }

    private void open() {
        store.prefs.registerOnSharedPreferenceChangeListener(taskUpdates);
        reload();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
    }

    private TextView[] addFilters(LinearLayout form, String[] options, IntConsumer changed) {
        LinearLayout row = Ui.row(activity);
        TextView[] buttons = new TextView[options.length];
        for (int i = 0; i < options.length; i++) {
            int index = i;
            if (i > 0) Ui.gap(row, 5);
            TextView button = Ui.label(activity, options[i], 13, Ui.BLUE, true);
            button.setGravity(Gravity.CENTER);
            button.setMinHeight(Ui.dp(activity, 42));
            Ui.padding(button, 3, 5, 3, 5);
            int[] selected = {android.R.attr.state_selected};
            StateListDrawable fill = new StateListDrawable();
            fill.addState(selected, Ui.shape(activity, Ui.BLUE, 11, 0));
            fill.addState(new int[0], Ui.shape(activity, Ui.PALE, 11, 0));
            button.setTextColor(new ColorStateList(new int[][]{selected, new int[0]}, new int[]{Ui.SURFACE, Ui.BLUE}));
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33285a9d), fill, null));
            button.setOnClickListener(unused -> changed.accept(index));
            button.setFocusable(true);
            buttons[i] = button;
            Ui.weight(row, button);
        }
        form.addView(row, Ui.MATCH, Ui.WRAP);
        return buttons;
    }

    private void reload() {
        tasks = store.all();
        // Keep Store's open-task order and put the most recent completed items first.
        tasks.sort(Comparator.comparing((Store.Task task) -> task.done)
                .thenComparing(Comparator.comparingLong(
                        (Store.Task task) -> task.done ? Math.max(task.completed, task.created) : 0).reversed()));
        filter(false);
    }

    private void filter(boolean resetPosition) {
        String query = searchable(input.getText().toString()).trim();
        String[] terms = query.isEmpty() ? new String[0] : query.split("\\s+");
        List<Store.Task> found = new ArrayList<>();
        for (Store.Task task : tasks) {
            if ((scope == 1 && task.weekly) || (scope == 2 && !task.weekly)) continue;
            if ((state == 1 && task.done) || (state == 2 && !task.done)) continue;
            if (urgentOnly.isChecked() && !task.urgent) continue;
            if (matches(task, terms)) found.add(task);
        }
        clear.setVisibility(input.length() == 0 ? View.GONE : View.VISIBLE);
        select(scopeButtons, scope);
        select(stateButtons, state);
        count.setText(found.size() + " 项待办");
        adapter.results = found;
        adapter.notifyDataSetChanged();
        if (resetPosition) list.setSelection(0);
    }

    private static void select(TextView[] buttons, int active) {
        for (int i = 0; i < buttons.length; i++) buttons[i].setSelected(i == active);
    }

    private static String searchable(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    private static boolean matches(Store.Task task, String[] terms) {
        if (terms.length == 0) return true;
        String title = searchable(task.text);
        for (String term : terms) if (!title.contains(term)) return false;
        return true;
    }

    private void hideKeyboard() {
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    private void showActions(View anchor, Store.Task task) {
        PopupMenu menu = new PopupMenu(activity, anchor);
        menu.getMenu().add(task.done ? "恢复为未完成" : "标记完成").setOnMenuItemClickListener(item -> {
            long completed = store.setDone(task.id, !task.done);
            if (completed > 0) {
                undoId = task.id;
                undoneCompletionTime = completed;
                undo.setVisibility(View.VISIBLE);
            } else if (task.done && task.id.equals(undoId)) {
                clearUndo();
            }
            changed.run();
            return true;
        });
        if (!task.done) menu.getMenu().add("改提醒时间").setOnMenuItemClickListener(item -> {
            hideKeyboard();
            TaskDialogs.quickReminder(activity, store, task, changed);
            return true;
        });
        menu.show();
    }

    private void undoLastCompletion() {
        if (undoId != null && store.undoCompletion(undoId, undoneCompletionTime)) changed.run();
        clearUndo();
    }

    private void clearUndo() {
        undoId = null;
        undo.setVisibility(View.GONE);
    }

    private String details(Store.Task task) {
        String detail = task.weekly ? "周待办" : "日待办";
        ZoneId zone = ZoneId.systemDefault();
        if (task.done) return detail + " · " + task.completionDay(zone) + " 完成";
        detail += task.urgent ? " · 紧急" : " · 未完成";
        long now = System.currentTimeMillis();
        long reminder = task.nextReminderAt(now);
        if (reminder > now) return detail + " · " + REMINDER.format(Instant.ofEpochMilli(reminder).atZone(zone));
        if (task.urgentWeekend()) return detail + " · " + ReminderDefaults.weekendHint(store);
        return detail + task.carryLabel();
    }

    private final class ResultAdapter extends BaseAdapter {
        private List<Store.Task> results = Collections.emptyList();

        @Override public int getCount() { return results.size(); }
        @Override public Store.Task getItem(int position) { return results.get(position); }
        @Override public long getItemId(int position) { return position; }

        Store.Task findTask(String id) {
            for (Store.Task task : results) if (task.id.equals(id)) return task;
            return null;
        }

        @Override public View getView(int position, View view, ViewGroup parent) {
            ResultRow row = view == null ? new ResultRow() : (ResultRow) view;
            Store.Task task = getItem(position);
            row.taskId = task.id;
            row.title.setText(task.displayTitle());
            row.title.setTextColor(task.done ? Ui.MUTED : Ui.INK);
            row.meta.setText(details(task));
            row.more.setContentDescription("操作 " + task.text);
            return row;
        }
    }

    private final class ResultRow extends LinearLayout {
        final TextView title, meta, more;
        String taskId;

        ResultRow() {
            super(activity);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(Ui.dp(activity, 62));
            Ui.padding(this, 3, 9, 3, 9);
            LinearLayout text = Ui.column(activity);
            title = Ui.label(activity, "", 15, Ui.INK, true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(title);
            Ui.gap(text, 5);
            meta = Ui.label(activity, "", 12, Ui.MUTED, false);
            text.addView(meta);
            Ui.weight(this, text);
            Ui.gap(this, 5);
            more = Ui.label(activity, "⋯", 21, Ui.MUTED, false);
            more.setGravity(Gravity.CENTER);
            more.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24285a9d),
                    null, Ui.shape(activity, Ui.SURFACE, 15, 0)));
            more.setOnClickListener(view -> {
                Store.Task task = adapter.findTask(taskId);
                if (task != null) showActions(view, task);
            });
            more.setFocusable(false);
            addView(more, Ui.dp(activity, 44), Ui.dp(activity, 44));
        }
    }
}
