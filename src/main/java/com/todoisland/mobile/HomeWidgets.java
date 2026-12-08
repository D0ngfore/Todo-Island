package com.todoisland.mobile;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StrikethroughSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public class HomeWidgets extends AppWidgetProvider {
    static final String OPEN_CARD = "card";
    static final String PIN_RESULT = "widget_pin_result";
    private static final String PIN_CONFIRMED = "com.todoisland.mobile.WIDGET_PIN_CONFIRMED";
    private static final String COURSE_CHECK = "com.todoisland.mobile.CHECK_COURSE";
    private static final String TASK_DAY_CHANGED = "com.todoisland.mobile.TASK_DAY_CHANGED";
    private static final String TASK_CHECK = "com.todoisland.mobile.TASK_CHECK";
    static final int TASK_LIST = 5;
    static final int TASK_COUNTS = 6;
    static final int[] INFO_TYPES = {0, 1, 2, 4};
    static final String[] TITLES = {"日期", "日历", "系统", "", "课程表", "待办清单", "待办计数"};
    private static final int[] WIDTH = {148, 250, 206, 260, 250, 250, 110};
    private static final int[] HEIGHT = {110, 210, 128, 190, 245, TaskWidgetViews.LIST_HEIGHT, TaskWidgetViews.COUNTS_HEIGHT};

    public static final class Date extends HomeWidgets { public Date() { super(0); } }
    public static final class Calendar extends HomeWidgets { public Calendar() { super(1); } }
    public static final class System extends HomeWidgets { public System() { super(2); } }
    public static final class Courses extends HomeWidgets { public Courses() { super(4); } }
    public static final class Tasks extends HomeWidgets { public Tasks() { super(TASK_LIST); } }
    public static final class TaskCounts extends HomeWidgets { public TaskCounts() { super(TASK_COUNTS); } }
    private final int type;

    protected HomeWidgets(int type) { this.type = type; }

    static ComponentName component(Context c, int type) {
        switch (type) {
            case 0: return new ComponentName(c, Date.class);
            case 1: return new ComponentName(c, Calendar.class);
            case 2: return new ComponentName(c, System.class);
            case TASK_LIST: return new ComponentName(c, Tasks.class);
            case TASK_COUNTS: return new ComponentName(c, TaskCounts.class);
            default: return new ComponentName(c, Courses.class);
        }
    }

    static boolean isTaskWidget(int type) {
        return type == TASK_LIST || type == TASK_COUNTS;
    }

    static void update(Context c, int type) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        for (int id : manager.getAppWidgetIds(component(c, type))) render(c, manager, id, type);
    }

    static void updateAll(Context c) {
        for (int type : INFO_TYPES) update(c, type);
        updateTasks(c);
    }

    static void updateTasks(Context c) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        int[] lists = manager.getAppWidgetIds(component(c, TASK_LIST));
        int[] counts = manager.getAppWidgetIds(component(c, TASK_COUNTS));
        if (lists.length == 0 && counts.length == 0) return;
        List<Store.Task> tasks = new Store(c).tasks(LocalDate.now());
        for (int id : lists) renderTasks(c, manager, id, TASK_LIST, tasks);
        for (int id : counts) renderTasks(c, manager, id, TASK_COUNTS, tasks);
        scheduleTaskDay(c, manager);
    }

    private static void scheduleTaskDay(Context c, AppWidgetManager manager) {
        AlarmManager alarm = c.getSystemService(AlarmManager.class);
        if (alarm == null) return;
        PendingIntent refresh = PendingIntent.getBroadcast(c, 0,
                new Intent(c, Tasks.class).setAction(TASK_DAY_CHANGED), PendingIntent.FLAG_IMMUTABLE);
        if (manager.getAppWidgetIds(component(c, TASK_LIST)).length == 0
                && manager.getAppWidgetIds(component(c, TASK_COUNTS)).length == 0) {
            alarm.cancel(refresh);
            return;
        }
        long nextDay = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextDay, refresh);
                return;
            }
        } catch (SecurityException ignored) { }
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextDay, refresh);
    }

    @Override public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        if (isTaskWidget(type)) {
            List<Store.Task> tasks = new Store(c).tasks(LocalDate.now());
            for (int id : ids) renderTasks(c, manager, id, type, tasks);
            scheduleTaskDay(c, manager);
            return;
        }
        for (int id : ids) render(c, manager, id, type);
    }

    @Override public void onDisabled(Context c) {
        if (isTaskWidget(type)) scheduleTaskDay(c, AppWidgetManager.getInstance(c));
    }

    @Override public void onDeleted(Context c, int[] ids) {
        if (!isTaskWidget(type)) return;
        android.content.SharedPreferences.Editor editor = new Store(c).prefs.edit();
        for (int id : ids) {
            editor.remove(TaskWidgetSettings.key(TaskWidgetSettings.STYLE, id));
            editor.remove(TaskWidgetSettings.key(TaskWidgetSettings.FONT, id));
            editor.remove(TaskWidgetSettings.key(TaskWidgetSettings.MODE, id));
            editor.remove(TaskWidgetSettings.key(TaskWidgetSettings.HIDE_DONE, id));
        }
        editor.apply();
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager manager, int id, Bundle options) {
        render(c, manager, id, type);
    }

    @Override public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        String action = intent.getAction();
        if (PIN_CONFIRMED.equals(action)) {
            new Store(c).prefs.edit().putString(PIN_RESULT, intent.getStringExtra("token")).apply();
            return;
        }
        if (type == TASK_LIST && (TASK_DAY_CHANGED.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action))) {
            updateTasks(c);
        }
        if (type == TASK_LIST && TASK_CHECK.equals(action)) {
            String id = intent.getStringExtra("task");
            if (id != null) new Store(c).toggleFromWidget(id, intent.getBooleanExtra("complete", true));
        }
        if (type == 4 && COURSE_CHECK.equals(action)) {
            String key = intent.getStringExtra("lesson");
            LocalDate now = LocalDate.now();
            com.todoisland.mobile.Courses list = new com.todoisland.mobile.Courses(c);
            for (com.todoisland.mobile.Courses.Lesson lesson : list.lessons) {
                if (lesson.date.isBefore(now) || lesson.date.isAfter(now.plusDays(1)) || !lesson.key().equals(key)) continue;
                com.todoisland.mobile.Courses.toggle(new Store(c), lesson);
                update(c, 4);
                break;
            }
        }
    }

    private static void render(Context c, AppWidgetManager manager, int id, int type) {
        if (isTaskWidget(type)) {
            renderTasks(c, manager, id, type, new Store(c).tasks(LocalDate.now()));
            return;
        }
        Bundle options = manager.getAppWidgetOptions(id);
        int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, WIDTH[type]);
        int height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, HEIGHT[type]);
        if (width <= 0) width = WIDTH[type];
        if (height <= 0) height = HEIGHT[type];
        LocalDate today = LocalDate.now();
        RemoteViews remote;
        if (type == 4) {
            remote = courseView(c, id, height, today);
        } else {
            remote = new RemoteViews(c.getPackageName(), R.layout.widget_image);
            remote.setImageViewBitmap(R.id.widget_image, CardDrawing.widget(c, type, width, height, today));
            remote.setContentDescription(R.id.widget_image, CardDrawing.accessible(c, type, today));
        }
        bindOpen(c, type, remote);
        manager.updateAppWidget(id, remote);
    }

    private static void renderTasks(Context c, AppWidgetManager manager, int id, int type, List<Store.Task> tasks) {
        int height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, HEIGHT[type]);
        RemoteViews remote = TaskWidgetViews.create(c, type, tasks, height > 0 ? height : HEIGHT[type], id);
        bindOpen(c, type, remote);
        manager.updateAppWidget(id, remote);
    }

    private static void bindOpen(Context c, int type, RemoteViews remote) {
        PendingIntent open = PendingIntent.getActivity(c, type,
                new Intent(c, MainActivity.class).putExtra(OPEN_CARD, type)
                        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        remote.setOnClickPendingIntent(R.id.widget_root, open);
    }

    static PendingIntent taskAction(Context c, int widget, String id, boolean done) {
        Uri key = new Uri.Builder().scheme("todoisland").authority("task-widget")
                .appendPath(Integer.toString(widget)).appendPath(id).appendPath(Boolean.toString(done)).build();
        Intent intent = new Intent(c, Tasks.class).setAction(TASK_CHECK).setData(key)
                .putExtra("task", id).putExtra("complete", done);
        return PendingIntent.getBroadcast(c, widget, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent pinCallback(Context c, int type, String token) {
        Uri key = new Uri.Builder().scheme("todoisland").authority("pin").appendPath(token).build();
        Intent confirm = new Intent(PIN_CONFIRMED).setComponent(component(c, type)).setData(key).putExtra("token", token);
        return PendingIntent.getBroadcast(c, type, confirm, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT);
    }

    private static PendingIntent broadcast(Context c, int id, int type, String action, String key) {
        Uri data = new Uri.Builder().scheme("todoisland").authority("widget")
                .appendPath(Integer.toString(id)).appendPath(action).appendPath(key == null ? "" : key).build();
        Intent intent = new Intent(action).setComponent(component(c, type)).setData(data).putExtra("lesson", key);
        return PendingIntent.getBroadcast(c, id, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static final class CourseRow {
        final String text;
        final com.todoisland.mobile.Courses.Lesson lesson;
        final boolean heading;

        CourseRow(String text, com.todoisland.mobile.Courses.Lesson lesson, boolean heading) {
            this.text = text;
            this.lesson = lesson;
            this.heading = heading;
        }
    }

    private static RemoteViews courseView(Context c, int id, int height, LocalDate today) {
        RemoteViews card = new RemoteViews(c.getPackageName(), R.layout.widget_courses);
        Store store = new Store(c);
        com.todoisland.mobile.Courses course = new com.todoisland.mobile.Courses(c);
        List<CourseRow> rows = new ArrayList<>();
        int week = 0;
        int dayCount = course.hasCourses() ? 2 : 0;
        if (dayCount == 0) rows.add(new CourseRow("暂无课表 · 点按导入", null, false));
        for (int day = 0; day < dayCount; day++) {
            LocalDate date = today.plusDays(day);
            rows.add(new CourseRow((date.equals(today) ? "今天" : "明天") + " · " + Almanac.week(date), null, true));
            List<com.todoisland.mobile.Courses.Lesson> lessons = course.on(date);
            if (lessons.isEmpty()) rows.add(new CourseRow("没有课程", null, false));
            boolean divider = false;
            for (com.todoisland.mobile.Courses.Lesson l : lessons) {
                if (!divider && l.start.compareTo("12:00") >= 0) {
                    rows.add(new CourseRow("────────  12:00  ────────", null, false));
                    divider = true;
                }
                if (week == 0) week = l.week;
                rows.add(new CourseRow(l.time() + "  " + l.title(), l, false));
            }
            if (!divider && !lessons.isEmpty()) rows.add(new CourseRow("────────  12:00  ────────", null, false));
        }
        card.setTextViewText(R.id.course_title, week > 0 ? "课程表   第 " + week + " 周" : "课程表");
        int available = Math.max(3, (height - 42) / 22);
        if (rows.size() > available) {
            rows = new ArrayList<>(rows.subList(0, available - 1));
            rows.add(new CourseRow("点按查看完整课表", null, false));
        }
        card.removeAllViews(R.id.course_rows);
        for (CourseRow row : rows) {
            RemoteViews entry = new RemoteViews(c.getPackageName(), R.layout.widget_course_row);
            boolean checked = row.lesson != null && com.todoisland.mobile.Courses.checked(store, row.lesson);
            String prefix = row.lesson == null ? "" : checked ? "☑  " : "□  ";
            SpannableString text = new SpannableString(prefix + row.text);
            if (checked) text.setSpan(new StrikethroughSpan(), prefix.length(), text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            entry.setTextViewText(R.id.course_row, text);
            entry.setTextViewTextSize(R.id.course_row, TypedValue.COMPLEX_UNIT_SP, row.heading ? 13 : 11);
            entry.setTextColor(R.id.course_row, row.heading ? Ui.BLUE : row.lesson == null || checked ? Ui.MUTED : Ui.INK);
            if (row.lesson != null) entry.setOnClickPendingIntent(R.id.course_row, broadcast(c, id, 4, COURSE_CHECK, row.lesson.key()));
            card.addView(R.id.course_rows, entry);
        }
        return card;
    }
}
