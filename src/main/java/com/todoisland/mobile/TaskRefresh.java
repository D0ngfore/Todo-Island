package com.todoisland.mobile;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class TaskRefresh extends BroadcastReceiver {
    private static final String WAKE = "com.todoisland.mobile.REFRESH_TASKS";
    private static final String URGENT = "com.todoisland.mobile.REFRESH_URGENT";
    private static final String DONE = "com.todoisland.mobile.REMINDER_DONE";
    private static final String SNOOZE = "com.todoisland.mobile.REMINDER_SNOOZE";
    private static final String REMINDERS = "task_reminders";
    private static final String SUMMARY = "task_lock_summary";
    static final String LOCK_ENABLED = "lock_summary";
    static final String LOCK_TITLES = "lock_titles";
    private static final int SUMMARY_ID = 130, WEEKEND_ID = 131;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean PENDING = new AtomicBoolean();

    static void request(Context context) {
        Context app = context.getApplicationContext();
        if (!PENDING.compareAndSet(false, true)) return;
        WORK.execute(() -> {
            PENDING.set(false);
            refresh(app);
        });
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (DONE.equals(action) || SNOOZE.equals(action)) {
            String id = intent.getStringExtra("id");
            if (id == null) return;
            NotificationManager notices = context.getSystemService(NotificationManager.class);
            notices.cancel(id, SUMMARY_ID);
            Store store = new Store(context);
            if (DONE.equals(action)) {
                notices.cancel(id, WEEKEND_ID);
                store.setDone(id, true);
            }
            else store.snooze(id, intent.getIntExtra("slot", 0));
            return;
        }
        Context app = context.getApplicationContext();
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            app.deleteSharedPreferences("walking_readings");
            new Store(app).prefs.edit().remove("walking_speed_enabled").apply();
            app.getSystemService(NotificationManager.class).deleteNotificationChannel("walking_speed");
            HomeWidgets.updateAll(app);
        } else HomeWidgets.updateTasks(app);
        PendingResult result = goAsync();
        WORK.execute(() -> {
            try {
                refresh(app);
            }
            finally { if (result != null) result.finish(); }
        });
    }

    static boolean notificationsAllowed(Context context) {
        return (Build.VERSION.SDK_INT < 33
                || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                && context.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    private static void refresh(Context context) {
        try {
            Store store = new Store(context);
            DailyAgenda.sync(store);
            ZonedDateTime now = ZonedDateTime.now();
            scheduleNotifications(context, store, now);
        } catch (RuntimeException e) {
            android.util.Log.w("TodoIslandTasks", "Background task refresh failed", e);
        }
    }

    static void scheduleNotifications(Context context, Store store, ZonedDateTime clock) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent wake = PendingIntent.getBroadcast(context, SUMMARY_ID,
                new Intent(context, TaskRefresh.class).setAction(WAKE), PendingIntent.FLAG_IMMUTABLE);
        ZoneId zone = clock.getZone();
        LocalDate today = clock.toLocalDate();
        boolean lock = store.prefs.getBoolean(LOCK_ENABLED, false);
        boolean followDay = lock || DailyAgenda.active(store)
                || store.prefs.getBoolean("agenda_cleanup", false);
        long next = followDay ? today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() : Long.MAX_VALUE;
        long now = clock.toInstant().toEpochMilli();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        boolean permitted = notificationsAllowed(context);

        if (lock && permitted) showSummary(context, manager, store.tasks(today), store.prefs.getBoolean(LOCK_TITLES, false));
        else manager.cancel(SUMMARY_ID);
        List<Store.Task> tasks = store.all();
        scheduleUrgent(context, alarms, DailyAgenda.nextUrgentRefresh(store, clock, tasks));
        // Cancel reminders for completed, removed or retimed items.
        Map<String, Store.Task> pending = new HashMap<>(), weekend = new HashMap<>();
        for (Store.Task task : tasks) {
            if (!task.done && task.nextReminderAt(now) > 0) pending.put(task.id, task);
            if (task.urgentWeekend()) weekend.put(task.id, task);
        }
        for (android.service.notification.StatusBarNotification active : manager.getActiveNotifications()) {
            String tag = active.getTag();
            if (active.getId() == WEEKEND_ID && tag != null && !weekend.containsKey(tag)) manager.cancel(tag, WEEKEND_ID);
            if (active.getId() != SUMMARY_ID || tag == null) continue;
            Store.Task task = pending.get(tag);
            long shownAt = active.getNotification().when;
            if (task == null || shownAt != task.reminderAt(0) && shownAt != task.reminderAt(1)) {
                manager.cancel(tag, SUMMARY_ID);
            }
        }
        long nextReminder = permitted ? scheduleWeekendNotices(context, manager, store, clock, weekend.values()) : Long.MAX_VALUE;
        if (permitted) for (Store.Task item : pending.values()) {
            int slotToShow = 0;
            long mostRecentDue = 0;
            SharedPreferences.Editor seen = null;
            for (int slot = 0; slot < 2; slot++) {
                long due = item.reminderAt(slot);
                if (due > now) {
                    nextReminder = Math.min(nextReminder, due);
                    continue;
                }
                if (due <= 0 || now - due > 24L * 60 * 60_000) continue;
                String shown = (slot == 0 ? "notice:" : "notice2:") + item.id;
                if (store.prefs.getLong(shown, 0) == due) continue;
                if (seen == null) seen = store.prefs.edit();
                seen.putLong(shown, due);
                if (due > mostRecentDue) {
                    mostRecentDue = due;
                    slotToShow = slot;
                }
            }
            if (seen != null) {
                showReminder(context, manager, item, mostRecentDue, slotToShow);
                seen.apply();
            }
        }
        long wakeAt = Math.min(next, nextReminder);
        if (wakeAt == Long.MAX_VALUE) alarms.cancel(wake);
        else scheduleWake(alarms, wake, wakeAt, wakeAt == nextReminder);
    }

    private static long scheduleWeekendNotices(Context context, NotificationManager manager, Store store,
                                               ZonedDateTime clock, Iterable<Store.Task> tasks) {
        int minutes = ReminderDefaults.minutes(store, QuickTaskText.DefaultTime.EARLY);
        LocalDate today = clock.toLocalDate();
        long next = Long.MAX_VALUE;
        for (Store.Task task : tasks) {
            long activeSince = task.weekendUrgentSince;
            ZonedDateTime due = firstWeekendSlot(task, clock, minutes);
            LocalDate day = due.toLocalDate();
            long when = due.toInstant().toEpochMilli();
            boolean shown = alreadyShown(store, task, day);
            if (!shown && day.equals(today) && when >= activeSince && !due.isAfter(clock) && clock.isBefore(due.plusHours(3))) {
                // A timed reminder already covering this morning can deliver both.
                if (task.reminderAt(0) != when && task.reminderAt(1) != when) {
                    showWeekendReminder(context, manager, task, when);
                }
                store.prefs.edit().putLong(weekendNoticeKey(task, day), day.toEpochDay()).apply();
            }
            due = nextWeekendSlot(store, task, clock, due, minutes);
            next = Math.min(next, due.toInstant().toEpochMilli());
        }
        return next;
    }

    static ZonedDateTime nextWeekendReminder(Store store, Store.Task task, ZonedDateTime clock) {
        int minutes = ReminderDefaults.minutes(store, QuickTaskText.DefaultTime.EARLY);
        return nextWeekendSlot(store, task, clock, firstWeekendSlot(task, clock, minutes), minutes);
    }

    private static ZonedDateTime firstWeekendSlot(Store.Task task, ZonedDateTime clock, int minutes) {
        ZoneId zone = clock.getZone();
        LocalDate today = clock.toLocalDate();
        LocalDate start = Instant.ofEpochMilli(task.weekendUrgentSince).atZone(zone).toLocalDate();
        if (today.isAfter(start)) start = today;
        if (!task.visibleInList(today, zone) && task.date.isAfter(start)) start = task.date;
        return weekendAt(start, zone, minutes);
    }

    private static ZonedDateTime nextWeekendSlot(Store store, Store.Task task, ZonedDateTime clock,
                                                ZonedDateTime due, int minutes) {
        while (!due.isAfter(clock) || due.toInstant().toEpochMilli() < task.weekendUrgentSince
                || alreadyShown(store, task, due.toLocalDate())) {
            due = weekendAt(due.toLocalDate().plusDays(1), clock.getZone(), minutes);
        }
        return due;
    }

    private static String weekendNoticeKey(Store.Task task, LocalDate day) {
        return "weekend_notice:" + day.getDayOfWeek().getValue() + ":" + task.id;
    }

    private static boolean alreadyShown(Store store, Store.Task task, LocalDate day) {
        return store.prefs.getLong(weekendNoticeKey(task, day), Long.MIN_VALUE) == day.toEpochDay();
    }

    private static ZonedDateTime weekendAt(LocalDate start, ZoneId zone, int minutes) {
        return upcomingWeekend(start).atTime(minutes / 60, minutes % 60).atZone(zone);
    }

    private static LocalDate upcomingWeekend(LocalDate start) {
        return start.getDayOfWeek() == DayOfWeek.SUNDAY ? start
                : start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
    }

    private static void scheduleUrgent(Context context, AlarmManager alarms, long next) {
        PendingIntent wake = PendingIntent.getBroadcast(context, 0,
                new Intent(context, TaskRefresh.class).setAction(URGENT), PendingIntent.FLAG_IMMUTABLE);
        if (next == Long.MAX_VALUE) alarms.cancel(wake);
        else scheduleWake(alarms, wake, next, true);
    }

    private static void scheduleWake(AlarmManager alarms, PendingIntent wake, long when, boolean exact) {
        if (exact) {
            try {
                if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, wake);
                    return;
                }
            } catch (SecurityException ignored) { }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, wake);
    }

    private static Notification.Builder notice(Context c, String channel) {
        PendingIntent open = PendingIntent.getActivity(c, SUMMARY_ID, new Intent(c, MainActivity.class)
                .setAction("com.todoisland.mobile.OPEN_TASKS")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, channel).setSmallIcon(R.drawable.notif_check).setContentIntent(open);
    }

    private static void showSummary(Context c, NotificationManager manager, List<Store.Task> tasks, boolean titles) {
        NotificationChannel channel = new NotificationChannel(SUMMARY, "锁屏待办摘要", NotificationManager.IMPORTANCE_LOW);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(channel);
        String counts = "日待办 " + Store.remaining(tasks, false) + " · 周待办 " + Store.remaining(tasks, true);
        Notification.Builder builder = notice(c, SUMMARY).setContentTitle("待办岛").setContentText(counts)
                .setOnlyAlertOnce(true).setShowWhen(false).setOngoing(true).setVisibility(Notification.VISIBILITY_PUBLIC);
        if (titles) {
            StringBuilder names = new StringBuilder(counts);
            int shown = 0;
            for (Store.Task task : tasks) {
                if (task.done) continue;
                names.append("\n• ").append(task.text);
                if (++shown == 4) break;
            }
            builder.setStyle(new Notification.BigTextStyle().bigText(names));
        }
        manager.notify(SUMMARY_ID, builder.build());
    }

    private static PendingIntent reminderAction(Context c, String action, String id, int slot) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, TaskRefresh.class).setAction(action)
                .setData(new Uri.Builder().scheme("todoisland").authority("reminder").appendPath(id)
                        .appendPath(Integer.toString(slot)).build())
                .putExtra("id", id).putExtra("slot", slot), PendingIntent.FLAG_IMMUTABLE);
    }

    private static void showReminder(Context c, NotificationManager manager, Store.Task task, long due, int slot) {
        manager.createNotificationChannel(new NotificationChannel(REMINDERS, "待办提醒", NotificationManager.IMPORTANCE_DEFAULT));
        Notification notification = notice(c, REMINDERS).setContentTitle(task.text).setContentText("待办提醒")
                .setWhen(due).setShowWhen(true).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(new Notification.Action.Builder(null, "完成", reminderAction(c, DONE, task.id, slot)).build())
                .addAction(new Notification.Action.Builder(null, "稍后 10 分钟", reminderAction(c, SNOOZE, task.id, slot)).build())
                .build();
        manager.notify(task.id, SUMMARY_ID, notification);
    }

    private static void showWeekendReminder(Context c, NotificationManager manager, Store.Task task, long due) {
        manager.createNotificationChannel(new NotificationChannel(REMINDERS, "待办提醒", NotificationManager.IMPORTANCE_DEFAULT));
        Notification notification = notice(c, REMINDERS).setContentTitle(task.displayTitle()).setContentText("紧急周待办仍未完成")
                .setWhen(due).setShowWhen(true).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(new Notification.Action.Builder(null, "完成", reminderAction(c, DONE, task.id, 0)).build())
                .build();
        manager.notify(task.id, WEEKEND_ID, notification);
    }
}
