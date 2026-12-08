package com.todoisland.mobile;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Reminders;
import java.time.*;
import java.util.*;

final class DailyAgenda {
    static final String ENABLED = "agenda_enabled";
    static final String CALENDAR = "agenda_calendar";
    static final String START_DAY = "agenda_since";
    static final String STATUS = "agenda_status";
    static final String START = "agenda_start";
    static final String END = "agenda_end";
    static final String MODE = "agenda_mode";
    static final String LEAD = "agenda_lead";
    static final int DEFAULT_START = 6 * 60 + 30;
    static final int DEFAULT_END = 8 * 60 + 30;
    static final LocalTime URGENT_CUTOFF = LocalTime.of(6, 0);
    static final String[] MODES = {"今日有几项待办", "显示未完成的标题", "只写「日待办」", "每项各建一条日程"};
    static final int[] LEADS = {0, 5, 10, 15, 30, 60, -1};

    static final class Target {
        final long id;
        final String label;
        Target(long id, String label) { this.id = id; this.label = label; }
    }

    static boolean permitted(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    static List<Target> targets(Context context) {
        List<Target> result = new ArrayList<>();
        String[] columns = {Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME};
        try (Cursor rows = context.getContentResolver().query(Calendars.CONTENT_URI, columns,
                Calendars.CALENDAR_ACCESS_LEVEL + ">=? AND " + Calendars.VISIBLE + "=1",
                new String[]{Integer.toString(Calendars.CAL_ACCESS_CONTRIBUTOR)}, Calendars.CALENDAR_DISPLAY_NAME)) {
            if (rows != null) while (rows.moveToNext()) {
                String name = rows.getString(1);
                String account = rows.getString(2);
                result.add(new Target(rows.getLong(0), (name == null ? "手机日历" : name)
                        + (account == null || account.isEmpty() || account.equals(name) ? "" : " · " + account)));
            }
        }
        return result;
    }

    static String time(int minutes) {
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static String lead(int minutes) {
        if (minutes == -1) return "关闭日历提醒";
        if (minutes == 0) return "日程开始时";
        return "提前 " + minutes + " 分钟";
    }

    static void sync(Store store) {
        sync(store, ZonedDateTime.now());
    }

    static boolean active(Store store) {
        return PrivacyNotice.calendarAllowed(store) && store.prefs.getBoolean(ENABLED, false);
    }

    static void sync(Store store, ZonedDateTime now) {
        SharedPreferences prefs = store.prefs;
        boolean enabled = active(store);
        String owner = prefs.getString("agenda_owner", "");
        boolean cleanup = prefs.getBoolean("agenda_cleanup", false);
        if (!enabled && !cleanup) return;
        if (!enabled && owner.isEmpty()) {
            prefs.edit().remove("agenda_cleanup").remove(STATUS).apply();
            return;
        }
        if (!permitted(store.context)) {
            status(prefs, "日历权限已关闭，请重新授权");
            return;
        }
        try {
            if (owner.isEmpty()) {
                owner = UUID.randomUUID().toString();
                if (!prefs.edit().putString("agenda_owner", owner).commit()) throw new IllegalStateException("无法保存日历连接");
            }
            ContentResolver resolver = store.context.getContentResolver();
            String packageName = store.context.getPackageName();
            String prefix = "todoisland://agenda/" + owner + "/";
            Map<String, Event> desired = new LinkedHashMap<>();
            int lead = prefs.getInt(LEAD, 0);
            if (enabled) {
                long target = prefs.getLong(CALENDAR, -1);
                if (targets(store.context).stream().noneMatch(t -> t.id == target)) {
                    status(prefs, "找不到所选日历，请重新选择");
                    return;
                }
                LocalDate today = now.toLocalDate(), tomorrow = today.plusDays(1);
                LocalDate activation = LocalDate.parse(prefs.getString(START_DAY, tomorrow.toString()));
                List<Store.Task> tasks = store.agenda(today, activation);
                int mode = prefs.getInt(MODE, 0);
                int start = prefs.getInt(START, DEFAULT_START);
                int end = prefs.getInt(END, DEFAULT_END);
                Map<LocalDate, List<Store.Task>> groups = new TreeMap<>();
                for (Store.Task task : tasks) {
                    if (task.reminder > 0 || task.secondReminder > 0) {
                        addTimedEvents(desired, prefix + "timed/" + task.id + "/", target, task, mode, lead, now);
                        continue;
                    }
                    groups.computeIfAbsent(task.agendaDay, unused -> new ArrayList<>()).add(task);
                }
                for (Map.Entry<LocalDate, List<Store.Task>> group : groups.entrySet()) {
                    LocalDate date = group.getKey();
                    List<Store.Task> items = group.getValue();
                    if (mode == 3) {
                        for (Store.Task task : items) {
                            String key = prefix + date + "/" + task.id;
                            String labels = (urgentOn(task, date, now) ? "⚠️｜" : "");
                            desired.put(key, new Event(target, date, start, end, 3, Collections.singletonList(task), labels, now.getZone(), lead));
                        }
                    } else {
                        long urgent = items.stream().filter(task -> urgentOn(task, date, now)).count();
                        String labels = (urgent > 0 ? "⚠️ " + urgent + " 项紧急｜" : "");
                        String key = prefix + date + "/summary";
                        desired.put(key, new Event(target, date, start, end, mode, items, labels, now.getZone(), lead));
                    }
                }
            }
            reconcile(resolver, packageName, prefix, desired);
            if (enabled) status(prefs, desired.isEmpty() ? "已连接 · 目前没有未完成的日待办" : "已同步 " + desired.size() + " 条日程");
            else prefs.edit().remove("agenda_cleanup").remove(STATUS).apply();
        } catch (Exception e) {
            android.util.Log.w("TodoIslandAgenda", "Calendar synchronization failed", e);
            status(prefs, "日历同步失败，可在设置重试");
        }
    }

    private static void addTimedEvents(Map<String, Event> desired, String key, long calendar, Store.Task task,
                                       int mode, int lead, ZonedDateTime now) {
        ZoneId zone = now.getZone();
        long[] starts = {task.reminder, task.secondReminder};
        int duration = task.eventDurationMinutes > 0 ? task.eventDurationMinutes : 60;
        for (int slot = 0; slot < starts.length; slot++) {
            long start = starts[slot];
            if (start <= 0 || slot == 1 && start == starts[0]) continue;
            LocalDate date = Instant.ofEpochMilli(start).atZone(zone).toLocalDate();
            String labels = urgentOn(task, date, now) ? "⚠️｜" : "";
            desired.put(key + slot, new Event(calendar, start, start + duration * 60_000L, mode == 1 ? 1 : 3,
                    Collections.singletonList(task), labels, zone, lead < 0 ? -1 : 0));
        }
    }

    private static boolean urgentOn(Store.Task task, LocalDate date, ZonedDateTime now) {
        return task.urgent && !task.done && date.equals(now.toLocalDate())
                && !now.toLocalTime().isBefore(URGENT_CUTOFF) && !date.isBefore(task.urgentDay(now.getZone()));
    }

    static long nextUrgentRefresh(Store store, ZonedDateTime now, List<Store.Task> tasks) {
        if (!active(store) || !permitted(store.context)) return Long.MAX_VALUE;
        long next = Long.MAX_VALUE;
        for (Store.Task task : tasks) {
            if (task.weekly || !task.urgent || task.done) continue;
            LocalDate date = task.urgentDay(now.getZone());
            if (task.agendaDay != null && task.agendaDay.isAfter(date)) date = task.agendaDay;
            if (date.isBefore(now.toLocalDate())) date = now.toLocalDate();
            ZonedDateTime when = date.atTime(URGENT_CUTOFF).atZone(now.getZone());
            if (!when.isAfter(now)) when = date.plusDays(1).atTime(URGENT_CUTOFF).atZone(now.getZone());
            next = Math.min(next, when.toInstant().toEpochMilli());
        }
        return next;
    }

    private static void status(SharedPreferences prefs, String status) {
        if (!status.equals(prefs.getString(STATUS, ""))) prefs.edit().putString(STATUS, status).apply();
    }

    private static final String[] PROJECTION = {Events._ID, Events.CUSTOM_APP_URI, Events.CALENDAR_ID,
            Events.DTSTART, Events.DTEND, Events.EVENT_TIMEZONE, Events.TITLE, Events.DESCRIPTION};

    private static void reconcile(ContentResolver resolver, String packageName, String prefix,
                                  Map<String, Event> desired) throws Exception {
        List<Long> stale = new ArrayList<>();
        Map<String, Long> kept = new HashMap<>();
        String filter = Events.CUSTOM_APP_PACKAGE + "=? AND " + Events.CUSTOM_APP_URI + " LIKE ? AND " + Events.DELETED + "=0";
        try (Cursor rows = resolver.query(Events.CONTENT_URI, PROJECTION, filter,
                new String[]{packageName, prefix + "%"}, Events._ID + " ASC")) {
            if (rows == null) throw new IllegalStateException("系统日历不可用");
            while (rows.moveToNext()) {
                long id = rows.getLong(0);
                String key = rows.getString(1);
                Event event = desired.get(key);
                if (event == null || event.calendar != rows.getLong(2) || kept.containsKey(key)) {
                    stale.add(id);
                    continue;
                }
                kept.put(key, id);
                ArrayList<ContentProviderOperation> changes = new ArrayList<>();
                if (!event.matches(rows)) {
                    changes.add(ContentProviderOperation.newUpdate(ContentUris.withAppendedId(Events.CONTENT_URI, id))
                            .withValues(event.values(packageName, key)).build());
                }
                if (!matchesReminder(resolver, id, event.lead)) {
                    changes.add(ContentProviderOperation.newDelete(Reminders.CONTENT_URI)
                            .withSelection(Reminders.EVENT_ID + "=?", new String[]{Long.toString(id)}).build());
                    if (event.lead >= 0) changes.add(reminder(event.lead).withValue(Reminders.EVENT_ID, id).build());
                }
                if (!changes.isEmpty()) resolver.applyBatch(CalendarContract.AUTHORITY, changes);
            }
        }
        for (Map.Entry<String, Event> item : desired.entrySet()) {
            if (kept.containsKey(item.getKey())) continue;
            Event event = item.getValue();
            ArrayList<ContentProviderOperation> changes = new ArrayList<>();
            changes.add(ContentProviderOperation.newInsert(Events.CONTENT_URI)
                    .withValues(event.values(packageName, item.getKey())).build());
            if (event.lead >= 0) changes.add(reminder(event.lead).withValueBackReference(Reminders.EVENT_ID, 0).build());
            resolver.applyBatch(CalendarContract.AUTHORITY, changes);
        }
        for (long id : stale) {
            Uri uri = ContentUris.withAppendedId(Events.CONTENT_URI, id);
            String[] ownership = {Events.CUSTOM_APP_PACKAGE, Events.CUSTOM_APP_URI, Events.DELETED};
            try (Cursor row = resolver.query(uri, ownership, null, null, null)) {
                if (row == null || !row.moveToFirst() || row.getInt(2) != 0
                        || !packageName.equals(row.getString(0))
                        || !Objects.toString(row.getString(1), "").startsWith(prefix)) continue;
            }
            // CalendarProvider accepts a single event URI with no selection for app deletes.
            resolver.delete(uri, null, null);
        }
    }

    private static ContentProviderOperation.Builder reminder(int lead) {
        return ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                .withValue(Reminders.MINUTES, lead).withValue(Reminders.METHOD, Reminders.METHOD_ALERT);
    }

    private static boolean matchesReminder(ContentResolver resolver, long id, int lead) {
        try (Cursor rows = resolver.query(Reminders.CONTENT_URI, new String[]{Reminders.MINUTES, Reminders.METHOD},
                Reminders.EVENT_ID + "=?", new String[]{Long.toString(id)}, null)) {
            if (rows == null) return false;
            return lead < 0 ? rows.getCount() == 0 : rows.getCount() == 1 && rows.moveToFirst()
                    && rows.getInt(0) == lead && rows.getInt(1) == Reminders.METHOD_ALERT;
        }
    }

    private static final class Event {
        final long calendar, start, end;
        final int lead;
        final String title, description, zone;

        Event(long calendar, LocalDate day, int startMinutes, int endMinutes, int mode, List<Store.Task> tasks,
              String labels, ZoneId timezone, int lead) {
            this(calendar, eventTime(day, startMinutes, timezone), eventTime(day, endMinutes, timezone),
                    mode, tasks, labels, timezone, lead);
        }

        Event(long calendar, long start, long end, int mode, List<Store.Task> tasks, String labels, ZoneId timezone, int lead) {
            this.calendar = calendar;
            zone = timezone.getId();
            this.start = start;
            this.end = Math.max(end, start + 60_000);
            this.lead = lead;
            StringBuilder body = new StringBuilder();
            for (Store.Task task : tasks) {
                if (body.length() + task.text.length() + 1 > 25000) break;
                if (body.length() > 0) body.append('\n');
                body.append(task.text);
            }
            description = body.toString();
            String summary;
            if (mode == 1 || mode == 3) {
                StringBuilder names = new StringBuilder();
                for (int i = 0; i < tasks.size(); i++) {
                    if (i > 0) names.append("、");
                    names.append(tasks.get(i).text.replace('\n', ' '));
                    if (names.length() > 100) { names.append("…"); break; }
                }
                summary = names.toString();
            } else summary = mode == 2 ? "日待办" : "今日有 " + tasks.size() + " 项待办" + (labels.isEmpty() ? "" : "未完成");
            String text = mode == 1 ? summary : labels + summary;
            title = text.codePointCount(0, text.length()) > 85
                    ? text.substring(0, text.offsetByCodePoints(0, 84)) + "…" : text;
        }

        private static long eventTime(LocalDate day, int minutes, ZoneId timezone) {
            return day.atTime(LocalTime.ofSecondOfDay(minutes * 60L)).atZone(timezone).toInstant().toEpochMilli();
        }

        boolean matches(Cursor row) {
            return row.getLong(3) == start && row.getLong(4) == end && zone.equals(row.getString(5))
                    && title.equals(row.getString(6)) && description.equals(row.getString(7));
        }

        ContentValues values(String name, String key) {
            ContentValues values = new ContentValues();
            values.put(Events.CALENDAR_ID, calendar);
            values.put(Events.DTSTART, start);
            values.put(Events.DTEND, end);
            values.put(Events.EVENT_TIMEZONE, zone);
            values.put(Events.TITLE, title);
            values.put(Events.DESCRIPTION, description);
            values.put(Events.CUSTOM_APP_PACKAGE, name);
            values.put(Events.CUSTOM_APP_URI, key);
            values.put(Events.AVAILABILITY, Events.AVAILABILITY_BUSY);
            values.put(Events.ACCESS_LEVEL, Events.ACCESS_PRIVATE);
            return values;
        }
    }
}
