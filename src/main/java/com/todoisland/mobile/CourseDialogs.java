package com.todoisland.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.json.JSONException;

final class CourseDialogs {
    private final Activity app;
    private final Store store;
    private final Runnable changed;

    CourseDialogs(Activity app, Store store, Runnable changed) {
        this.app = app;
        this.store = store;
        this.changed = changed;
    }

    void browse() {
        LocalDate[] date = {LocalDate.now()};
        LinearLayout form = Ui.column(app), controls = Ui.row(app), rows = Ui.column(app);
        TextView day = Ui.button(app, dayLabel(date[0]), false, () -> {});
        Runnable draw = new Runnable() {
            @Override public void run() {
                day.setText(dayLabel(date[0]));
                rows.removeAllViews();
                Courses courses = new Courses(app);
                List<Courses.Lesson> lessons = courses.on(date[0]);
                if (lessons.isEmpty()) rows.addView(Ui.label(app, "没有课程", 14, Ui.MUTED, false));
                for (Courses.Lesson lesson : lessons) {
                    rows.addView(Ui.button(app, lesson.time() + " · " + lesson.title() + changeLabel(courses, lesson),
                            false, () -> menu(lesson, this)));
                    Ui.gap(rows, 6);
                }
            }
        };
        controls.addView(Ui.button(app, "‹", false, () -> { date[0] = date[0].minusDays(1); draw.run(); }));
        controls.getChildAt(0).setContentDescription("前一天");
        Ui.gap(controls, 6);
        day.setOnClickListener(v -> TaskDialogs.pickDay(app, date[0], picked -> { date[0] = picked; draw.run(); }));
        Ui.weight(controls, day);
        Ui.gap(controls, 6);
        View next = Ui.button(app, "›", false, () -> { date[0] = date[0].plusDays(1); draw.run(); });
        next.setContentDescription("后一天");
        controls.addView(next);
        form.addView(controls);
        Ui.gap(form, 10);
        form.addView(rows);
        draw.run();
        new AlertDialog.Builder(app).setTitle("查看课表").setView(TaskDialogs.scroll(form))
                .setPositiveButton("关闭", null).show();
    }

    void menu(Courses.Lesson lesson) { menu(lesson, () -> {}); }

    private void menu(Courses.Lesson lesson, Runnable refresh) {
        Courses courses = new Courses(app);
        Courses.Adjustment change = courses.adjustment(lesson.changeId);
        AlertDialog.Builder menu = new AlertDialog.Builder(app).setTitle(lesson.title())
                .setNegativeButton("关闭", null);
        if (change == null) {
            menu.setItems(new String[]{"调课", "停课", "补课"}, (d, option) -> {
                if (option == 1) {
                    new AlertDialog.Builder(app).setTitle("停课")
                            .setMessage(dayLabel(lesson.date) + " " + lesson.time() + "\n" + lesson.title())
                            .setNegativeButton("取消", null).setPositiveButton("确认停课", (confirm, button) -> {
                                if (save(lesson, Courses.Kind.CANCEL, lesson.date, null, lesson.room)) refresh.run();
                            }).show();
                } else edit(lesson, option == 0 ? Courses.Kind.MOVE : Courses.Kind.MAKEUP, refresh);
            });
        } else {
            menu.setItems(new String[]{"修改" + change.kind.label, "撤销" + change.kind.label}, (d, option) -> {
                if (option == 0) edit(lesson, change.kind, refresh);
                else undo(change, refresh);
            });
        }
        menu.show();
    }

    private void edit(Courses.Lesson lesson, Courses.Kind kind, Runnable refresh) {
        LinearLayout form = Ui.column(app);
        form.addView(Ui.label(app, lesson.title() + "\n" + dayLabel(lesson.date) + " " + lesson.time(), 14, Ui.INK, false));
        LocalDate[] date = {lesson.date};
        TextView day = Ui.button(app, dayLabel(date[0]), false, () -> {});
        day.setOnClickListener(v -> TaskDialogs.pickDay(app, date[0], picked -> { date[0] = picked; day.setText(dayLabel(picked)); }));
        TaskDialogs.field(form, "上课日期", day);

        List<Courses.Slot> slots = new Courses(app).slots();
        String[] choices = new String[slots.size() + 1];
        int selected = slots.size();
        for (int i = 0; i < slots.size(); i++) {
            choices[i] = slots.get(i).label();
            if (slots.get(i).range().equals(lesson.time())) selected = i;
        }
        choices[slots.size()] = "自定义时段";
        Spinner slotPicker = TaskDialogs.choices(app, choices, selected);
        TaskDialogs.field(form, "上课节次或时段", slotPicker);
        int[] times = {minutes(lesson.start), minutes(lesson.end)};
        LinearLayout custom = Ui.row(app);
        for (int i = 0; i < 2; i++) {
            int field = i;
            String label = field == 0 ? "开始 " : "结束 ";
            TextView time = Ui.button(app, label + DailyAgenda.time(times[field]), false, () -> {});
            time.setOnClickListener(v -> TaskDialogs.time(app, times[field], picked -> {
                times[field] = picked;
                time.setText(label + DailyAgenda.time(picked));
            }));
            if (i > 0) Ui.gap(custom, 6);
            Ui.weight(custom, time);
        }
        form.addView(custom);
        custom.setVisibility(selected == slots.size() ? View.VISIBLE : View.GONE);
        slotPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                custom.setVisibility(position == slots.size() ? View.VISIBLE : View.GONE);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        EditText room = Ui.input(app, "选填", false);
        room.setText(lesson.room);
        TaskDialogs.field(form, "教室", room);
        AlertDialog sheet = new AlertDialog.Builder(app).setTitle(kind.label).setView(TaskDialogs.scroll(form))
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        sheet.setOnShowListener(unused -> sheet.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int index = slotPicker.getSelectedItemPosition();
            Courses.Slot slot;
            try {
                slot = index == slots.size() ? new Courses.Slot(LocalTime.ofSecondOfDay(times[0] * 60L),
                        LocalTime.ofSecondOfDay(times[1] * 60L), "") : slots.get(index);
            } catch (IllegalArgumentException invalid) {
                toast(invalid.getMessage());
                return;
            }
            if (save(lesson, kind, date[0], slot, room.getText().toString().trim())) {
                sheet.dismiss();
                refresh.run();
            }
        }));
        sheet.show();
    }

    void history() {
        LinearLayout rows = Ui.column(app);
        Runnable draw = new Runnable() {
            @Override public void run() {
                rows.removeAllViews();
                List<Courses.Adjustment> changes = new Courses(app).adjustments;
                if (changes.isEmpty()) rows.addView(Ui.label(app, "暂无课程调整", 14, Ui.MUTED, false));
                for (int i = changes.size() - 1; i >= 0; i--) {
                    Courses.Adjustment change = changes.get(i);
                    Courses.Lesson original = change.original;
                    Courses.Lesson scheduled = change.scheduled;
                    rows.addView(Ui.label(app, change.kind.label + " · " + original.name, 15, Ui.INK, true));
                    if (change.kind != Courses.Kind.MAKEUP) rows.addView(Ui.label(app,
                            "原课 " + dayLabel(original.date) + " " + original.time(), 13, Ui.MUTED, false));
                    if (scheduled != null) rows.addView(Ui.label(app, "上课 " + dayLabel(scheduled.date) + " "
                            + scheduled.time() + (scheduled.room.isEmpty() ? "" : " · " + scheduled.room), 13, Ui.MUTED, false));
                    rows.addView(Ui.button(app, "撤销" + change.kind.label, false, () -> undo(change, this)));
                    Ui.gap(rows, 11);
                }
            }
        };
        draw.run();
        new AlertDialog.Builder(app).setTitle("课程调整记录").setView(TaskDialogs.scroll(rows))
                .setPositiveButton("关闭", null).show();
    }

    private void undo(Courses.Adjustment adjustment, Runnable refresh) {
        try {
            Courses.undo(store, adjustment.id);
            changed.run();
            refresh.run();
            toast("已撤销" + adjustment.kind.label);
        } catch (JSONException error) { toast("无法撤销，请重试"); }
    }

    private boolean save(Courses.Lesson lesson, Courses.Kind kind, LocalDate date, Courses.Slot slot, String room) {
        try {
            Courses.adjust(store, lesson, kind, date, slot, room);
            changed.run();
            toast("已保存" + kind.label);
            return true;
        } catch (IllegalArgumentException invalid) {
            toast(invalid.getMessage());
        } catch (JSONException error) { toast("无法保存，请重试"); }
        return false;
    }

    static String changeLabel(Courses courses, Courses.Lesson lesson) {
        Courses.Adjustment change = courses.adjustment(lesson.changeId);
        return change == null ? "" : " · " + (change.kind == Courses.Kind.MOVE ? "已调课" : "补课");
    }

    private static String dayLabel(LocalDate day) { return Almanac.display(day) + " " + Almanac.week(day); }

    private static int minutes(String text) {
        LocalTime time = LocalTime.parse(text);
        return time.getHour() * 60 + time.getMinute();
    }

    private void toast(String message) { Toast.makeText(app, message, Toast.LENGTH_SHORT).show(); }
}
