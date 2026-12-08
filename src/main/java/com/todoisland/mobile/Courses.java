package com.todoisland.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class Courses {
    static final String DATA = "course_data";
    private static final String ADJUSTMENTS = "adjustments";

    enum Kind {
        MOVE("调课"), CANCEL("停课"), MAKEUP("补课");

        final String label;
        Kind(String label) { this.label = label; }
    }

    static final class Slot {
        final LocalTime start, end;
        final String period;

        Slot(LocalTime start, LocalTime end, String period) {
            if (!end.isAfter(start)) throw new IllegalArgumentException("结束时间需晚于开始时间");
            this.start = start;
            this.end = end;
            this.period = period;
        }

        String range() { return start + "–" + end; }
        String label() { return period.isEmpty() ? range() : period + " · " + range(); }
    }

    static final class Lesson {
        final LocalDate date;
        final String start, end, name, room;
        final int week;
        final String changeId, occurrenceKey;

        Lesson(JSONObject item) throws Exception {
            date = LocalDate.parse(item.getString("date"));
            start = item.getString("start");
            end = item.getString("end");
            name = item.getString("name");
            room = item.optString("room");
            week = item.optInt("week");
            changeId = "";
            occurrenceKey = date + "|" + start + "|" + name + "|" + room;
        }

        private Lesson(Lesson original, LocalDate day, Slot slot, String room, Kind kind, String id) {
            date = day;
            start = slot.start.toString();
            end = slot.end.toString();
            name = original.name;
            this.room = room;
            long offset = ChronoUnit.WEEKS.between(monday(original.date), monday(day));
            week = original.week > 0 ? Math.max(0, original.week + (int) offset) : 0;
            changeId = id;
            occurrenceKey = kind == Kind.MAKEUP ? date + "|补课|" + id : original.key();
        }

        String title() { return room.isEmpty() ? name : name + "（" + room + "）"; }
        String time() { return start + "–" + end; }
        String key() { return occurrenceKey; }
    }

    static final class Adjustment {
        final String id;
        final Kind kind;
        final Lesson original, scheduled;

        Adjustment(String id, Kind kind, Lesson original, LocalDate date, Slot slot, String room) {
            this.id = id;
            this.kind = kind;
            this.original = original;
            scheduled = kind == Kind.CANCEL ? null : new Lesson(original, date, slot, room, kind, id);
        }

        JSONObject json() throws JSONException {
            JSONObject result = new JSONObject().put("id", id).put("kind", kind.name()).put("original", original.key());
            if (scheduled != null) {
                result.put("date", scheduled.date.toString()).put("start", scheduled.start)
                        .put("end", scheduled.end).put("room", scheduled.room);
            }
            return result;
        }
    }

    private final JSONObject data;
    private final Map<String, Lesson> originals = new LinkedHashMap<>();
    final List<Lesson> lessons = new ArrayList<>();
    final List<Adjustment> adjustments = new ArrayList<>();

    Courses(Context context) {
        String saved = new Store(context).prefs.getString(DATA, null);
        JSONObject loaded = null;
        if (saved != null) {
            try {
                loaded = new JSONObject(saved);
                JSONArray array = loaded.getJSONArray("lessons");
                for (int i = 0; i < array.length(); i++) {
                    Lesson lesson = new Lesson(array.getJSONObject(i));
                    originals.put(lesson.key(), lesson);
                    lessons.add(lesson);
                }
                readAdjustments(loaded.optJSONArray(ADJUSTMENTS));
            } catch (Exception ignored) { }
        }
        lessons.sort(Comparator.comparing((Lesson l) -> l.date).thenComparing(l -> l.start));
        data = loaded;
    }

    private void readAdjustments(JSONArray array) {
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            try {
                JSONObject item = array.getJSONObject(i);
                Lesson original = originals.get(item.getString("original"));
                if (original == null) continue;
                Kind kind = Kind.valueOf(item.getString("kind"));
                LocalDate day = kind == Kind.CANCEL ? original.date : LocalDate.parse(item.getString("date"));
                Slot slot = kind == Kind.CANCEL ? null : readSlot(item);
                Adjustment adjustment = new Adjustment(item.getString("id"), kind, original, day, slot, item.optString("room"));
                adjustments.add(adjustment);
                if (kind != Kind.MAKEUP) lessons.remove(original);
                if (adjustment.scheduled != null) lessons.add(adjustment.scheduled);
            } catch (JSONException | IllegalArgumentException | java.time.DateTimeException ignored) { }
        }
    }

    boolean hasCourses() { return !originals.isEmpty(); }

    List<Slot> slots() {
        Map<String, Slot> result = new LinkedHashMap<>();
        JSONArray imported = data == null ? null : data.optJSONArray("slots");
        if (imported != null) for (int i = 0; i < imported.length(); i++) {
            try {
                Slot slot = readSlot(imported.getJSONObject(i));
                result.putIfAbsent(slot.range(), slot);
            } catch (JSONException | IllegalArgumentException | java.time.DateTimeException ignored) { }
        }
        for (Lesson lesson : originals.values()) {
            try {
                Slot slot = new Slot(LocalTime.parse(lesson.start), LocalTime.parse(lesson.end), "");
                result.putIfAbsent(slot.range(), slot);
            } catch (IllegalArgumentException | java.time.DateTimeException ignored) { }
        }
        List<Slot> sorted = new ArrayList<>(result.values());
        sorted.sort(Comparator.comparing((Slot slot) -> slot.start).thenComparing(slot -> slot.end));
        return sorted;
    }

    private static Slot readSlot(JSONObject item) throws JSONException {
        return new Slot(LocalTime.parse(item.getString("start")), LocalTime.parse(item.getString("end")), item.optString("period"));
    }

    Adjustment adjustment(String id) {
        if (!id.isEmpty()) for (Adjustment change : adjustments) if (change.id.equals(id)) return change;
        return null;
    }

    static synchronized void adjust(Store store, Lesson selected, Kind kind, LocalDate day, Slot slot, String room)
            throws JSONException {
        Courses courses = new Courses(store.context);
        Lesson current = null;
        for (Lesson item : courses.on(selected.date)) {
            if (item.key().equals(selected.key()) && item.changeId.equals(selected.changeId)
                    && item.time().equals(selected.time()) && item.room.equals(selected.room)) {
                current = item;
                break;
            }
        }
        if (current == null) throw new IllegalArgumentException("这节课已发生变化，请重新选择");
        Adjustment previous = courses.adjustment(current.changeId);
        Lesson original = previous == null ? current : previous.original;
        if (previous != null) courses.adjustments.remove(previous);
        String id = previous == null ? UUID.randomUUID().toString() : previous.id;
        Adjustment updated = new Adjustment(id, kind, original, day, slot, room);
        courses.adjustments.add(updated);

        SharedPreferences.Editor edit = store.prefs.edit();
        if (previous != null && previous.kind == Kind.MAKEUP && updated.scheduled != null
                && !current.key().equals(updated.scheduled.key()) && checked(store, current)) {
            edit.remove("checked:" + current.key()).putBoolean("checked:" + updated.scheduled.key(), true);
        }
        courses.saveAdjustments(edit);
    }

    static synchronized void undo(Store store, String id) throws JSONException {
        Courses courses = new Courses(store.context);
        Adjustment change = courses.adjustment(id);
        if (change == null) return;
        courses.adjustments.remove(change);
        SharedPreferences.Editor edit = store.prefs.edit();
        if (change.kind == Kind.MAKEUP) edit.remove("checked:" + change.scheduled.key());
        courses.saveAdjustments(edit);
    }

    private void saveAdjustments(SharedPreferences.Editor edit) throws JSONException {
        JSONArray array = new JSONArray();
        for (Adjustment change : adjustments) array.put(change.json());
        edit.putString(DATA, data.put(ADJUSTMENTS, array).toString()).apply();
    }

    private static LocalDate monday(LocalDate day) { return day.minusDays(day.getDayOfWeek().getValue() - 1); }

    List<Lesson> on(LocalDate day) {
        List<Lesson> result = new ArrayList<>();
        for (Lesson l : lessons) if (l.date.equals(day)) result.add(l);
        return result;
    }

    String source() { return data == null ? "" : data.optString("source"); }

    static boolean checked(Store store, Lesson l) {
        return store.prefs.getBoolean("checked:" + l.key(), false);
    }

    static void toggle(Store store, Lesson l) {
        String key = "checked:" + l.key();
        if (checked(store, l)) store.prefs.edit().remove(key).apply();
        else store.prefs.edit().putBoolean(key, true).apply();
    }

    void pruneChecks(Store store, LocalDate today) {
        LocalDate cutoffDay = today.minusDays(30);
        String cutoff = "checked:" + cutoffDay;
        java.util.Set<String> moved = new java.util.HashSet<>();
        for (Adjustment change : adjustments) {
            if (change.kind == Kind.MOVE && !change.scheduled.date.isBefore(cutoffDay)) moved.add("checked:" + change.scheduled.key());
        }
        SharedPreferences.Editor changes = store.prefs.edit();
        for (String key : store.prefs.getAll().keySet()) {
            if (key.startsWith("checked:") && key.compareTo(cutoff) < 0 && !moved.contains(key)) changes.remove(key);
        }
        changes.apply();
    }

    static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int length;
        while ((length = in.read(buffer)) != -1) {
            if (out.size() + length > limit) throw new IOException("文件过大");
            out.write(buffer, 0, length);
        }
        return out.toByteArray();
    }
}
