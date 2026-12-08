package com.todoisland.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

final class Store {
    private static final Object LOCK = new Object();
    private static final Comparator<Task> ORDER = Comparator.comparing((Task t) -> t.done)
            .thenComparing(t -> !t.pinned).thenComparingLong(t -> t.created).thenComparing(t -> t.text);
    final Context context;
    final SharedPreferences prefs;

    Store(Context context) {
        this.context = context.getApplicationContext();
        prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE);
    }

    static final class Task {
        final String id;
        String text;
        boolean weekly;
        LocalDate date, plannedDay, agendaDay;
        long created;
        boolean done, pinned, urgent;
        int carried, repeat, eventDurationMinutes;
        long completed, reminder, secondReminder, snoozedUntil, secondSnoozedUntil, weekendUrgentSince;
        boolean customized;
        String previous = "";

        Task(String id, String text, boolean weekly, LocalDate date, long created, boolean done, int carried) {
            this.id = id;
            this.text = text;
            this.weekly = weekly;
            this.date = date;
            this.plannedDay = date.minusDays(weekly ? 0 : carried);
            this.created = created;
            this.done = done;
            this.carried = carried;
        }

        static Task parse(JSONObject t) throws JSONException {
            String id = t.getString("id");
            if (!id.matches("[A-Za-z0-9-]{1,80}")) throw new JSONException("无效的待办标识");
            String text = t.getString("text").trim();
            if (text.isEmpty() || text.length() > 400) throw new JSONException("待办标题无效");
            Task task = new Task(id, text, t.getBoolean("weekly"), LocalDate.parse(t.getString("date")),
                    t.getLong("created"), t.getBoolean("done"), Math.max(0, t.optInt("carried")));
            task.pinned = t.optBoolean("pinned");
            task.urgent = t.optBoolean("urgent");
            if (task.weekly && task.urgent) task.weekendUrgentSince = t.optLong("weekendUrgentSince", task.created);
            String planned = t.optString("plannedDay");
            if (!planned.isEmpty()) task.plannedDay = LocalDate.parse(planned);
            task.completed = t.optLong("completed");
            task.reminder = t.optLong("reminder");
            task.secondReminder = t.optLong("secondReminder");
            task.eventDurationMinutes = Math.max(0, t.optInt("eventDurationMinutes"));
            task.snoozedUntil = t.optLong("snoozedUntil");
            task.secondSnoozedUntil = t.optLong("secondSnoozedUntil");
            task.customized = t.optBoolean("customized");
            task.repeat = Math.max(0, Math.min(2, t.optInt("repeat")));
            task.previous = t.optString("previous");
            String agendaDay = t.optString("agendaDay");
            if (!agendaDay.isEmpty()) task.agendaDay = LocalDate.parse(agendaDay);
            return task;
        }

        JSONObject encode() throws JSONException {
            JSONObject object = new JSONObject().put("id", id).put("text", text).put("weekly", weekly)
                    .put("date", date.toString()).put("created", created).put("done", done)
                    .put("plannedDay", plannedDay.toString()).put("urgent", urgent)
                    .put("carried", carried).put("pinned", pinned).put("completed", completed)
                    .put("reminder", reminder).put("snoozedUntil", snoozedUntil)
                    .put("repeat", repeat).put("previous", previous).put("customized", customized);
            if (secondReminder > 0) object.put("secondReminder", secondReminder).put("secondSnoozedUntil", secondSnoozedUntil);
            if (eventDurationMinutes > 0) object.put("eventDurationMinutes", eventDurationMinutes);
            if (agendaDay != null) object.put("agendaDay", agendaDay.toString());
            if (weekendUrgentSince > 0) object.put("weekendUrgentSince", weekendUrgentSince);
            return object;
        }

        LocalDate completionDay(ZoneId zone) {
            return completed > 0 ? Instant.ofEpochMilli(completed).atZone(zone).toLocalDate() : date;
        }

        long reminderAt(int slot) {
            if (slot == 1) return secondSnoozedUntil > 0 ? secondSnoozedUntil : secondReminder;
            return snoozedUntil > 0 ? snoozedUntil : reminder;
        }

        long nextReminderAt(long now) {
            long first = reminderAt(0), second = reminderAt(1);
            if (first > now && second > now) return Math.min(first, second);
            if (first > now) return first;
            return Math.max(first, second);
        }

        String displayText() {
            return displayTitle() + carryLabel();
        }

        String displayTitle() { return (urgent && !done ? "⚠️ " : "") + text; }

        boolean urgentWeekend() { return weekly && urgent && !done; }

        String carryLabel() { return !weekly && carried > 0 ? "（顺延" + carried + "）" : ""; }

        LocalDate urgentDay(ZoneId zone) {
            LocalDate nextDay = Instant.ofEpochMilli(created).atZone(zone).toLocalDate().plusDays(1);
            return plannedDay.isAfter(nextDay) ? plannedDay : nextDay;
        }

        boolean visibleInList(LocalDate today, ZoneId zone) {
            if (done) return weekly || completionDay(zone).equals(today);
            // Future dates in old records no longer hide open tasks. A generated
            // recurring occurrence still starts on the day it is due.
            return previous.isEmpty() || customized || !date.isAfter(today);
        }

        boolean advance(LocalDate today) {
            if (weekly || done || !date.isBefore(today)) return false;
            date = today;
            carried = (int) Math.min(Integer.MAX_VALUE, Math.max(0, ChronoUnit.DAYS.between(plannedDay, today)));
            return true;
        }
    }

    private List<Task> read() {
        List<Task> tasks = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString("tasks", "[]"));
            for (int i = 0; i < array.length(); i++) {
                try { tasks.add(Task.parse(array.getJSONObject(i))); }
                catch (JSONException | DateTimeException ignored) { }
            }
        } catch (JSONException ignored) { }
        return tasks;
    }

    private static JSONArray encode(List<Task> tasks) {
        JSONArray array = new JSONArray();
        try { for (Task t : tasks) array.put(t.encode()); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        return array;
    }

    private void save(List<Task> tasks) {
        prefs.edit().putString("tasks", encode(tasks).toString()).apply();
    }

    private void publish() {
        TaskRefresh.request(context);
        HomeWidgets.updateTasks(context);
    }

    List<Task> tasks(LocalDate today) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            boolean changed = false;
            for (Task task : tasks) changed |= task.advance(today);
            if (changed) save(tasks);
            ZoneId zone = ZoneId.systemDefault();
            tasks.removeIf(t -> !t.visibleInList(today, zone));
            tasks.sort(ORDER);
            return tasks;
        }
    }

    List<Task> all() {
        synchronized (LOCK) {
            List<Task> items = read();
            items.sort(ORDER);
            return items;
        }
    }

    List<Task> agenda(LocalDate today, LocalDate starts) {
        synchronized (LOCK) {
            List<Task> items = read();
            boolean changed = false;
            for (Task task : items) {
                if (task.done || task.weekly) continue;
                if (task.agendaDay == null || task.agendaDay.isBefore(starts)) {
                    LocalDate tomorrow = today.plusDays(1);
                    task.agendaDay = task.date.isAfter(tomorrow) ? task.date : tomorrow;
                    changed = true;
                } else if (task.agendaDay.isBefore(today)) {
                    task.agendaDay = task.date.isAfter(today) ? task.date : today;
                    changed = true;
                }
            }
            if (changed) save(items);
            items.removeIf(t -> t.done || t.weekly);
            items.sort(ORDER);
            return items;
        }
    }

    void add(boolean weekly, String text) {
        add(weekly, text, LocalDate.now(), false);
    }

    void add(boolean weekly, String text, LocalDate day, boolean urgent) {
        add(weekly, text, day, urgent, 0);
    }

    void add(boolean weekly, String text, LocalDate day, boolean urgent, long reminder) {
        text = text.trim();
        if (text.isEmpty()) return;
        synchronized (LOCK) {
            List<Task> tasks = read();
            tasks.add(newTask(weekly, text, day, urgent, reminder));
            save(tasks);
        }
        publish();
    }

    void addQuickTasks(boolean weekly, QuickTaskText draft, boolean urgent, ZonedDateTime now) {
        addQuickTasks(weekly, Collections.singletonList(draft), urgent, now);
    }

    void addQuickTasks(boolean weekly, List<QuickTaskText> drafts, boolean urgent, ZonedDateTime now) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            for (QuickTaskText draft : drafts) for (QuickTaskText.Entry entry : draft.entries) {
                long first = entry.reminderMillis(entry.reminder, now);
                long second = entry.reminderMillis(entry.secondReminder, now);
                Task item = newTask(weekly, entry.title, now.toLocalDate(), urgent || draft.urgent,
                        first > 0 ? first : second);
                if (first > 0) item.secondReminder = second;
                if (first > 0 || second > 0) item.eventDurationMinutes = entry.durationMinutes;
                tasks.add(item);
            }
            save(tasks);
        }
        publish();
    }

    private static Task newTask(boolean weekly, String text, LocalDate day, boolean urgent, long reminder) {
        Task task = new Task(UUID.randomUUID().toString(), text, weekly, day, System.currentTimeMillis(), false, 0);
        task.urgent = urgent;
        if (task.urgentWeekend()) task.weekendUrgentSince = task.created;
        task.reminder = reminder;
        return task;
    }

    void edit(String id, String text, boolean weekly, LocalDate day, boolean pinned, long reminder, int repeat) {
        edit(id, text, weekly, day, pinned, null, reminder, repeat);
    }

    void edit(String id, String text, boolean weekly, LocalDate day, boolean pinned, Boolean urgent, long reminder, int repeat) {
        edit(id, text, weekly, day, pinned, urgent, reminder, null, repeat);
    }

    void edit(String id, String text, boolean weekly, LocalDate day, boolean pinned, Boolean urgent,
              long reminder, Long secondReminder, int repeat) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            Task task = find(tasks, id);
            if (task == null) return;
            boolean wasUrgentWeekend = task.urgentWeekend();
            if (!task.date.equals(day) || task.weekly != weekly) {
                task.agendaDay = null;
                task.plannedDay = day;
                task.carried = 0;
            }
            task.text = text;
            task.weekly = weekly;
            task.date = day;
            task.pinned = pinned;
            updateUrgent(task, urgent == null ? task.urgent : urgent, wasUrgentWeekend);
            if (task.reminder != reminder) task.snoozedUntil = 0L;
            task.reminder = reminder;
            if (secondReminder != null && task.secondReminder != secondReminder) {
                task.secondReminder = secondReminder;
                task.secondSnoozedUntil = 0L;
            }
            task.repeat = repeat;
            if (!task.previous.isEmpty()) task.customized = true;
            save(tasks);
        }
        publish();
    }

    void setFlags(String id, Boolean pinned, Boolean urgent) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            Task task = find(tasks, id);
            if (task == null || ((pinned == null || pinned == task.pinned) && (urgent == null || urgent == task.urgent))) return;
            if (pinned != null) task.pinned = pinned;
            if (urgent != null) updateUrgent(task, urgent, task.urgentWeekend());
            if (!task.previous.isEmpty()) task.customized = true;
            save(tasks);
        }
        publish();
    }

    private static void updateUrgent(Task task, boolean urgent, boolean wasUrgentWeekend) {
        task.urgent = urgent;
        if (!task.urgentWeekend()) task.weekendUrgentSince = 0;
        else if (!wasUrgentWeekend) task.weekendUrgentSince = System.currentTimeMillis();
    }

    boolean moveReminder(String id, long previous, long when) {
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            if (when <= now) return false;
            List<Task> tasks = read();
            Task task = find(tasks, id);
            if (task == null || task.done) return false;
            long first = task.reminderAt(0), second = task.reminderAt(1);
            if (previous > 0 && previous != first && previous != second) return false;
            boolean moveSecond = previous > 0 ? previous != first
                    : second > now && (first <= now || second < first);
            if (moveSecond) {
                task.secondReminder = when;
                task.secondSnoozedUntil = 0;
            } else {
                task.reminder = when;
                task.snoozedUntil = 0;
            }
            if (!task.previous.isEmpty()) task.customized = true;
            save(tasks);
        }
        publish();
        return true;
    }

    void snooze(String id, int slot) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            Task task = find(tasks, id);
            if (task == null || task.done || task.reminderAt(slot) == 0L) return;
            long until = System.currentTimeMillis() + 10 * 60_000L;
            if (slot == 1) task.secondSnoozedUntil = until;
            else task.snoozedUntil = until;
            save(tasks);
        }
        publish();
    }

    long setDone(String id, boolean done) {
        long completed;
        synchronized (LOCK) {
            List<Task> tasks = read();
            Task task = find(tasks, id);
            if (!setDone(tasks, task, done)) return 0;
            completed = task.completed;
            save(tasks);
        }
        publish();
        return completed;
    }

    boolean undoCompletion(String id, long completed) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            Task task = find(tasks, id);
            if (task == null || completed <= 0 || task.completed != completed || !task.done) return false;
            long urgentSince = task.weekendUrgentSince;
            setDone(tasks, task, false);
            task.weekendUrgentSince = urgentSince;
            save(tasks);
        }
        publish();
        return true;
    }

    boolean toggleFromWidget(String id, boolean done) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            Task task = find(tasks, id);
            LocalDate today = LocalDate.now();
            if (task == null || !task.visibleInList(today, ZoneId.systemDefault())
                    || !setDone(tasks, task, done)) return false;
            SharedPreferences.Editor changes = prefs.edit().putString("tasks", encode(tasks).toString());
            if (done) changes.putString("widget_undo", id);
            else changes.remove("widget_undo");
            changes.apply();
        }
        publish();
        return true;
    }

    private static boolean setDone(List<Task> tasks, Task task, boolean done) {
        if (task == null || task.done == done) return false;
        task.advance(LocalDate.now());
        task.done = done;
        task.completed = done ? System.currentTimeMillis() : 0L;
        if (task.urgentWeekend()) task.weekendUrgentSince = System.currentTimeMillis();
        if (done && task.repeat != 0 && tasks.stream().noneMatch(t -> t.previous.equals(task.id))) {
            LocalDate today = LocalDate.now();
            long interval = task.repeat == 1 ? 1L : 7L;
            LocalDate next = task.date.plusDays(interval);
            if (!next.isAfter(today)) next = next.plusDays((java.time.temporal.ChronoUnit.DAYS.between(next, today) / interval + 1) * interval);
            Task occurrence = new Task(UUID.randomUUID().toString(), task.text, task.weekly, next,
                    System.currentTimeMillis(), false, 0);
            occurrence.pinned = task.pinned;
            occurrence.urgent = task.urgent;
            if (occurrence.urgentWeekend()) occurrence.weekendUrgentSince = occurrence.created;
            occurrence.repeat = task.repeat;
            occurrence.eventDurationMinutes = task.eventDurationMinutes;
            long firstReminder = task.reminder, secondReminder = task.secondReminder;
            if (secondReminder > 0 && (firstReminder == 0 || secondReminder < firstReminder)) {
                firstReminder = task.secondReminder;
                secondReminder = task.reminder;
            }
            if (firstReminder > 0) {
                ZoneId zone = ZoneId.systemDefault();
                ZonedDateTime first = Instant.ofEpochMilli(firstReminder).atZone(zone);
                occurrence.reminder = next.atTime(first.toLocalTime()).atZone(zone).toInstant().toEpochMilli();
                if (secondReminder > 0) {
                    ZonedDateTime second = Instant.ofEpochMilli(secondReminder).atZone(zone);
                    long offset = ChronoUnit.DAYS.between(first.toLocalDate(), second.toLocalDate());
                    occurrence.secondReminder = next.plusDays(offset).atTime(second.toLocalTime()).atZone(zone).toInstant().toEpochMilli();
                }
            }
            occurrence.previous = task.id;
            tasks.add(occurrence);
        }
        if (!done) {
            // Keep a successor that the user has already reached or completed.
            tasks.removeIf(t -> t.previous.equals(task.id) && !t.done && t.date.isAfter(LocalDate.now())
                    && !t.customized && t.snoozedUntil == 0L && t.secondSnoozedUntil == 0L);
        }
        return true;
    }

    void delete(String id) {
        synchronized (LOCK) {
            List<Task> tasks = read();
            if (!tasks.removeIf(task -> task.id.equals(id))) return;
            save(tasks);
        }
        publish();
    }

    private static Task find(List<Task> tasks, String id) {
        for (Task task : tasks) if (task.id.equals(id)) return task;
        return null;
    }

    void clearLocalContent() {
        synchronized (LOCK) {
            SharedPreferences.Editor editor = prefs.edit().remove("tasks").remove(ClipboardPage.HISTORY)
                    .remove("course_data").remove("course_changes").remove("widget_undo");
            for (String key : prefs.getAll().keySet()) {
                if (key.startsWith("checked:") || key.startsWith("notice:") || key.startsWith("notice2:") || key.startsWith("weekend_notice:")) editor.remove(key);
            }
            editor.apply();
        }
        publish();
        HomeWidgets.update(context, 4);
    }

    String backup() throws JSONException {
        synchronized (LOCK) {
            JSONArray exported = encode(read());
            for (int i = 0; i < exported.length(); i++) exported.getJSONObject(i).remove("agendaDay");
            return new JSONObject().put("format", "todoisland").put("version", 1).put("tasks", exported).toString(2);
        }
    }

    int restore(String json) throws JSONException {
        validateNesting(json);
        JSONObject backup = new JSONObject(json);
        if (!"todoisland".equals(backup.optString("format")) || backup.optInt("version") != 1)
            throw new JSONException("无法识别待办备份");
        JSONArray raw = backup.getJSONArray("tasks");
        List<Task> validated = new ArrayList<>();
        for (int i = 0; i < raw.length(); i++) {
            Task task = Task.parse(raw.getJSONObject(i));
            task.agendaDay = null;
            validated.add(task);
        }
        int added = 0;
        synchronized (LOCK) {
            List<Task> tasks = read();
            Set<String> ids = new HashSet<>();
            for (Task task : tasks) ids.add(task.id);
            for (Task task : validated) if (ids.add(task.id)) {
                tasks.add(task);
                added++;
            }
            if (added > 0) save(tasks);
        }
        if (added > 0) publish();
        return added;
    }

    private static void validateNesting(String json) throws JSONException {
        boolean inString = false, escaped = false;
        int depth = 0;
        for (int i = 0; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') inString = false;
            } else if (ch == '"') inString = true;
            else if (ch == '[' || ch == '{') {
                if (++depth > 32) throw new JSONException("备份结构过深");
            } else if ((ch == ']' || ch == '}') && --depth < 0) throw new JSONException("备份格式无效");
        }
    }

    static int remaining(List<Task> tasks, boolean weekly) {
        int n = 0;
        for (Task task : tasks) if (!task.done && task.weekly == weekly) n++;
        return n;
    }
}
