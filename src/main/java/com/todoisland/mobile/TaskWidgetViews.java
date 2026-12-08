package com.todoisland.mobile;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.RemoteViews;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class TaskWidgetViews {
    static final int LIST_HEIGHT = 110;
    static final int COUNTS_HEIGHT = 48;
    private static final int ROW_HEIGHT = 22;
    private static final int LIST_CHROME_HEIGHT = 37;

    static RemoteViews create(Context context, int type, List<Store.Task> tasks, int height) {
        return create(context, type, tasks, height, -1);
    }

    static RemoteViews create(Context context, int type, List<Store.Task> tasks, int height, int id) {
        Store store = new Store(context);
        TaskWidgetAppearance style = TaskWidgetSettings.appearance(store, id);
        boolean serif = TaskWidgetSettings.serif(store, id);
        int mode = store.prefs.getInt(TaskWidgetSettings.key(TaskWidgetSettings.MODE, id),
                store.prefs.getInt(TaskWidgetSettings.MODE, 0));
        boolean hide = store.prefs.getBoolean(TaskWidgetSettings.key(TaskWidgetSettings.HIDE_DONE, id),
                store.prefs.getBoolean(TaskWidgetSettings.HIDE_DONE, false));
        String undo = id >= 0 ? store.prefs.getString("widget_undo", "") : "";
        return render(context, type, tasks, height, style, mode, hide, serif, id, undo);
    }

    static RemoteViews preview(Context context, int type, List<Store.Task> tasks, int height,
                               TaskWidgetAppearance style, int mode, boolean hide, boolean serif) {
        return render(context, type, tasks, height, style, mode, hide, serif, -1, "");
    }

    private static RemoteViews render(Context context, int type, List<Store.Task> tasks, int height,
                                      TaskWidgetAppearance style, int mode, boolean hide, boolean serif, int id, String undo) {
        if (type == HomeWidgets.TASK_COUNTS) {
            RemoteViews card = new RemoteViews(context.getPackageName(),
                    serif ? R.layout.widget_task_counts_serif : R.layout.widget_task_counts);
            card.setInt(R.id.widget_root, "setBackgroundResource", style.background);
            card.setInt(R.id.task_count_divider, "setBackgroundColor", style.countSeparator);
            setCount(context, card, R.id.task_count_daily, R.string.daily_tasks, Store.remaining(tasks, false), style);
            setCount(context, card, R.id.task_count_weekly, R.string.weekly_tasks, Store.remaining(tasks, true), style);
            return card;
        }
        RemoteViews card = new RemoteViews(context.getPackageName(), serif ? R.layout.widget_tasks_serif : R.layout.widget_tasks);
        card.setInt(R.id.widget_root, "setBackgroundResource", style.background);
        card.setTextColor(R.id.task_list_daily_title, style.ink);
        card.setTextColor(R.id.task_list_weekly_title, style.ink);
        boolean weeklyShortcut = mode == 2;
        int shortcut = weeklyShortcut ? R.id.task_list_weekly_add : R.id.task_list_daily_add;
        card.setViewVisibility(R.id.task_list_daily_add, weeklyShortcut ? View.GONE : View.VISIBLE);
        card.setViewVisibility(R.id.task_list_weekly_add, weeklyShortcut ? View.VISIBLE : View.GONE);
        card.setTextColor(shortcut, style.accent);
        if (id >= 0) {
            android.content.Intent intent = new android.content.Intent(context, QuickAddActivity.class)
                    .putExtra(QuickAddActivity.WEEKLY, weeklyShortcut);
            card.setOnClickPendingIntent(shortcut, android.app.PendingIntent.getActivity(context, weeklyShortcut ? 2 : 1,
                    intent, android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT));
        }
        card.setInt(R.id.task_list_divider, "setBackgroundColor", style.listSeparator);
        card.setViewVisibility(R.id.task_list_daily_section, mode == 2 ? View.GONE : View.VISIBLE);
        card.setViewVisibility(R.id.task_list_weekly_section, mode == 1 ? View.GONE : View.VISIBLE);
        card.setViewVisibility(R.id.task_list_divider, mode == 0 ? View.VISIBLE : View.GONE);
        int slots = Math.max(1, Math.min(5, (height - LIST_CHROME_HEIGHT) / ROW_HEIGHT));
        addColumn(context, card, tasks, false, R.id.task_list_daily, R.id.task_list_daily_count,
                slots, hide, serif, id, undo, style);
        addColumn(context, card, tasks, true, R.id.task_list_weekly, R.id.task_list_weekly_count,
                slots, hide, serif, id, undo, style);
        return card;
    }

    private static void setCount(Context context, RemoteViews card, int field, int label, int count, TaskWidgetAppearance style) {
        String title = context.getString(label);
        String number = context.getString(R.string.task_widget_count_value, count);
        SpannableString text = new SpannableString(title + "\n" + number);
        int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        text.setSpan(new ForegroundColorSpan(style.muted), 0, title.length(), flags);
        text.setSpan(new RelativeSizeSpan(0.59f), 0, title.length(), flags);
        int suffix = number.indexOf(' ');
        if (suffix >= 0) {
            int edge = title.length() + 1 + suffix;
            text.setSpan(new StyleSpan(Typeface.BOLD), title.length() + 1, edge, flags);
            text.setSpan(new RelativeSizeSpan(0.57f), edge, text.length(), flags);
        }
        card.setTextViewText(field, text);
        card.setTextColor(field, style.ink);
        card.setContentDescription(field, context.getString(R.string.task_widget_accessibility, title, count));
    }

    private static void addColumn(Context context, RemoteViews card, List<Store.Task> tasks, boolean weekly,
                                  int container, int counter, int slots, boolean hide, boolean serif, int id, String undo,
                                  TaskWidgetAppearance style) {
        List<Store.Task> column = new ArrayList<>();
        Store.Task previous = null;
        for (Store.Task task : tasks) {
            if (task.weekly != weekly) continue;
            if (task.done && task.id.equals(undo)) previous = task;
            if (!hide || !task.done) column.add(task);
        }
        column.sort(Comparator.comparing(task -> task.done));
        card.setTextViewText(counter, previous == null
                ? context.getString(R.string.task_widget_remaining, Store.remaining(tasks, weekly)) : "撤销");
        card.setTextColor(counter, previous == null ? style.muted : style.accent);
        if (id >= 0) card.setOnClickPendingIntent(counter, previous == null ? null
                : HomeWidgets.taskAction(context, id, previous.id, false));
        card.removeAllViews(container);
        if (column.isEmpty()) {
            card.addView(container, row(context, context.getString(R.string.task_widget_empty),
                    style.muted, null, -1, style.accent, serif));
            return;
        }

        boolean showOverflow = column.size() > slots && slots > 1;
        int visible = showOverflow ? slots - 1 : Math.min(slots, column.size());
        for (int i = 0; i < visible; i++) {
            Store.Task task = column.get(i);
            SpannableString text = new SpannableString((task.pinned ? "◆ " : "") + task.displayTitle());
            if (task.done) text.setSpan(new StrikethroughSpan(), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            card.addView(container, row(context, text, task.done ? faded(style.ink) : style.ink,
                    task, id, task.done ? faded(style.accent) : style.accent, serif));
        }
        if (showOverflow) {
            String more = context.getString(R.string.task_widget_more, column.size() - visible);
            card.addView(container, row(context, more, style.accent, null, -1, style.accent, serif));
        }
    }

    private static int faded(int color) {
        return (color & 0x00ffffff) | 0x88000000;
    }

    private static RemoteViews row(Context context, CharSequence text, int color, Store.Task task, int id,
                                   int accent, boolean serif) {
        RemoteViews row = new RemoteViews(context.getPackageName(), serif ? R.layout.widget_task_row_serif : R.layout.widget_task_row);
        row.setTextViewText(R.id.task_widget_row, text);
        row.setTextColor(R.id.task_widget_row, color);
        String carry = task == null ? "" : task.carryLabel();
        row.setViewVisibility(R.id.task_widget_carry, carry.isEmpty() ? View.GONE : View.VISIBLE);
        row.setTextViewText(R.id.task_widget_carry, carry);
        row.setTextColor(R.id.task_widget_carry, color);
        row.setViewVisibility(R.id.task_widget_check, task == null ? View.GONE : View.VISIBLE);
        if (task != null) {
            row.setTextViewText(R.id.task_widget_check, task.done ? "✓" : "□");
            row.setTextColor(R.id.task_widget_check, accent);
            row.setContentDescription(R.id.task_widget_check, (task.done ? "恢复 " : "完成 ") + task.text);
            if (id >= 0) row.setOnClickPendingIntent(R.id.task_widget_check, HomeWidgets.taskAction(context, id, task.id, !task.done));
        }
        return row;
    }
}
