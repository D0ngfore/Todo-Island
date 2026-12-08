package com.todoisland.mobile;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class ReminderList {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

    static final class Entry {
        final Store.Task task;
        final long when;
        final boolean weekend;

        Entry(Store.Task task, long when, boolean weekend) {
            this.task = task;
            this.when = when;
            this.weekend = weekend;
        }
    }

    static List<Entry> upcoming(Store store, ZonedDateTime now) {
        List<Entry> entries = new ArrayList<>();
        long time = now.toInstant().toEpochMilli();
        for (Store.Task task : store.all()) {
            if (task.done) continue;
            long first = task.reminderAt(0), second = task.reminderAt(1);
            if (first > time) entries.add(new Entry(task, first, false));
            if (second > time && second != first) entries.add(new Entry(task, second, false));
            if (task.urgentWeekend()) {
                ZonedDateTime cursor = now;
                for (int i = 0; i < 2; i++) {
                    cursor = TaskRefresh.nextWeekendReminder(store, task, cursor);
                    long date = cursor.toInstant().toEpochMilli();
                    if (date != first && date != second) entries.add(new Entry(task, date, true));
                }
            }
        }
        entries.sort(Comparator.comparingLong((Entry item) -> item.when)
                .thenComparing(item -> item.task.text).thenComparing(item -> item.task.id));
        return entries;
    }

    static void show(MainActivity app, Store store, Runnable changed) {
        LinearLayout form = Ui.column(app);
        Ui.padding(form, 20, 8, 20, 4);
        TextView count = Ui.label(app, "", 13, Ui.MUTED, false);
        form.addView(count);
        TextView notifications = Ui.button(app, "开启通知", false, app::enableTaskNotifications);
        LinearLayout.LayoutParams noticeLayout = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        noticeLayout.topMargin = Ui.dp(app, 6);
        form.addView(notifications, noticeLayout);
        Ui.gap(form, 6);

        FrameLayout results = new FrameLayout(app);
        ListView list = new ListView(app);
        list.setDivider(Ui.shape(app, Ui.STROKE, 0, 0));
        list.setDividerHeight(Ui.dp(app, 1));
        results.addView(list, Ui.MATCH, Ui.MATCH);
        TextView empty = Ui.label(app, "暂无未到时间的提醒", 14, Ui.MUTED, false);
        empty.setGravity(Gravity.CENTER);
        results.addView(empty, Ui.MATCH, Ui.MATCH);
        list.setEmptyView(empty);
        int maxHeight = Math.max(90, Math.min(370, app.getResources().getConfiguration().screenHeightDp / 2));
        form.addView(results, Ui.MATCH, Ui.dp(app, maxHeight));

        Adapter adapter = new Adapter(app, store, changed);
        list.setAdapter(adapter);
        final Runnable reload = () -> {
            List<Entry> entries = upcoming(store, ZonedDateTime.now());
            adapter.entries = entries;
            adapter.notifyDataSetChanged();
            count.setText("接下来 " + entries.size() + " 条提醒");
            notifications.setVisibility(TaskRefresh.notificationsAllowed(app) ? View.GONE : View.VISIBLE);
            int height = Ui.dp(app, Math.min(maxHeight, Math.max(1, entries.size()) * 67));
            if (results.getLayoutParams().height != height) {
                results.getLayoutParams().height = height;
                results.requestLayout();
            }
        };
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= adapter.getCount()) return;
            Entry item = adapter.getItem(position);
            if (item.task.id.equals(view.getTag())) TaskDialogs.edit(app, store, item.task, changed);
        });
        AlertDialog dialog = new AlertDialog.Builder(app).setTitle("提醒一览")
                .setView(form).setPositiveButton("关闭", null).create();
        SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
            if ("tasks".equals(key)) reload.run();
        };
        dialog.setOnDismissListener(unused -> store.prefs.unregisterOnSharedPreferenceChangeListener(changes));
        store.prefs.registerOnSharedPreferenceChangeListener(changes);
        form.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
            if (focused) reload.run();
        });
        reload.run();
        dialog.show();
    }

    private static String dateLabel(LocalDate date, LocalDate today) {
        if (date.equals(today)) return "今天";
        if (date.equals(today.plusDays(1))) return "明天";
        return (date.getYear() == today.getYear() ? "" : date.getYear() + "年")
                + Almanac.display(date) + " " + Almanac.week(date);
    }

    private static final class Adapter extends BaseAdapter {
        final MainActivity app;
        final Store store;
        final Runnable changed;
        List<Entry> entries = Collections.emptyList();

        Adapter(MainActivity app, Store store, Runnable changed) {
            this.app = app;
            this.store = store;
            this.changed = changed;
        }

        @Override public int getCount() { return entries.size(); }
        @Override public Entry getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            Row row = recycled == null ? new Row(app) : (Row) recycled;
            Entry item = getItem(position);
            row.setTag(item.task.id);
            row.title.setText(item.task.displayTitle());
            ZonedDateTime now = ZonedDateTime.now();
            ZonedDateTime due = Instant.ofEpochMilli(item.when).atZone(now.getZone());
            String kind = item.weekend ? "周末紧急" : item.task.weekly ? "周待办" : "日待办";
            row.meta.setText(dateLabel(due.toLocalDate(), now.toLocalDate()) + " " + TIME.format(due) + " · " + kind);
            row.move.setVisibility(item.weekend ? View.GONE : View.VISIBLE);
            row.move.setContentDescription("改提醒时间 " + item.task.text);
            row.move.setOnClickListener(view -> {
                if (entries.contains(item)) TaskDialogs.quickReminder(app, store, item.task, item.when, changed);
            });
            row.move.setFocusable(false);
            return row;
        }
    }

    private static final class Row extends LinearLayout {
        final TextView title, meta, move;

        Row(MainActivity app) {
            super(app);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(Ui.dp(app, 66));
            Ui.padding(this, 3, 9, 3, 9);
            LinearLayout words = Ui.column(app);
            title = Ui.label(app, "", 15, Ui.INK, true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(title);
            Ui.gap(words, 5);
            meta = Ui.label(app, "", 12, Ui.MUTED, false);
            words.addView(meta);
            Ui.weight(this, words);
            move = Ui.button(app, "改时", false, () -> {});
            move.setTextSize(12);
            Ui.padding(move, 9, 3, 9, 3);
            LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
            action.setMarginStart(Ui.dp(app, 6));
            addView(move, action);
        }
    }
}
