package com.todoisland.mobile;

import android.app.*;
import android.content.Context;
import android.text.*;
import android.view.View;
import android.widget.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;

final class TaskDialogs {
    static Spinner choices(Context c, String[] labels, int selected) {
        Spinner spinner = new Spinner(c);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(c, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        return spinner;
    }

    static void field(LinearLayout form, String name, View input) {
        Ui.gap(form, 7);
        form.addView(Ui.label(form.getContext(), name, 13, Ui.MUTED, true));
        form.addView(input, Ui.MATCH, Ui.WRAP);
    }

    static ScrollView scroll(LinearLayout form) {
        Ui.padding(form, 22, 5, 22, 12);
        ScrollView scroll = new ScrollView(form.getContext());
        scroll.addView(form);
        return scroll;
    }

    static void time(Activity app, int start, java.util.function.IntConsumer picked) {
        new TimePickerDialog(app, (v, h, m) -> picked.accept(h * 60 + m), start / 60, start % 60, true).show();
    }

    static CheckBox option(Context context, String label) {
        CheckBox option = new CheckBox(context);
        option.setText(label);
        option.setTextColor(Ui.INK);
        return option;
    }

    static void edit(Context context, Store store, Store.Task task, Runnable changed) {
        LinearLayout form = Ui.column(context);
        EditText text = Ui.input(context, "待办内容", true);
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(400)});
        text.setText(task.text);
        form.addView(text);
        Spinner scope = choices(context, new String[]{"日待办", "周待办"}, task.weekly ? 1 : 0);
        field(form, "分类", scope);
        ZoneId zone = ZoneId.systemDefault();
        long[] reminders = {task.reminder, task.secondReminder};
        String[] repeatOptions = {"不重复", "每天重复", "每周重复"};
        Spinner repeat = choices(context, repeatOptions, task.repeat);
        CheckBox pinned = new CheckBox(context);
        pinned.setText("置顶");
        pinned.setChecked(task.pinned);
        form.addView(pinned);
        CheckBox urgent = option(context, "紧急事项");
        urgent.setChecked(task.urgent);
        form.addView(urgent);
        TextView notification = reminderField(form, "到期提醒", reminders, 0, zone);
        TextView secondNotice = task.secondReminder == 0 ? null : reminderField(form, "第二次提醒", reminders, 1, zone);
        form.addView(Ui.button(context, "清除提醒", false, () -> {
            reminders[0] = reminders[1] = 0;
            notification.setText(reminderText(0, zone));
            if (secondNotice != null) secondNotice.setText(reminderText(0, zone));
        }));
        field(form, "重复", repeat);

        AlertDialog dialog = new AlertDialog.Builder(context).setTitle("编辑待办").setView(scroll(form))
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = text.getText().toString().trim();
            if (title.isEmpty()) { text.setError("请输入待办内容"); return; }
            long now = System.currentTimeMillis();
            if (reminders[0] != task.reminder && reminders[0] > 0 && reminders[0] <= now
                    || reminders[1] != task.secondReminder && reminders[1] > 0 && reminders[1] <= now) {
                Toast.makeText(context, "提醒时间需要晚于现在", Toast.LENGTH_SHORT).show();
                return;
            }
            boolean weekly = scope.getSelectedItemPosition() == 1;
            store.edit(task.id, title, weekly, task.date, pinned.isChecked(),
                    urgent.isChecked(), reminders[0], reminders[1], repeat.getSelectedItemPosition());
            dialog.dismiss();
            changed.run();
            if ((!task.done && weekly && urgent.isChecked() || reminders[0] > 0 || reminders[1] > 0)
                    && !TaskRefresh.notificationsAllowed(context)) {
                if (context instanceof MainActivity) ((MainActivity) context).enableTaskNotifications();
                else Toast.makeText(context, "请在待办岛设置中开启通知", Toast.LENGTH_LONG).show();
            }
        }));
        dialog.show();
    }

    private static TextView reminderField(LinearLayout form, String label, long[] reminders, int slot, ZoneId zone) {
        Context context = form.getContext();
        TextView button = Ui.button(context, reminderText(reminders[slot], zone), false, () -> {});
        field(form, label, button);
        button.setOnClickListener(v -> {
            ZonedDateTime initial = reminders[slot] > 0 ? Instant.ofEpochMilli(reminders[slot]).atZone(zone)
                    : ZonedDateTime.now(zone).plusHours(1);
            pickReminder(context, initial, chosen -> {
                reminders[slot] = chosen.toInstant().toEpochMilli();
                button.setText(reminderText(reminders[slot], zone));
            });
        });
        return button;
    }

    static void quickReminder(MainActivity app, Store store, Store.Task task, Runnable changed) {
        quickReminder(app, store, task, 0, changed);
    }

    static void quickReminder(MainActivity app, Store store, Store.Task task, long previous, Runnable changed) {
        ZonedDateTime now = ZonedDateTime.now();
        Map<String, ZonedDateTime> choices = new LinkedHashMap<>();
        choices.put("30 分钟后", now.plusMinutes(30));
        choices.put("1 小时后", now.plusHours(1));
        int evening = ReminderDefaults.minutes(store, QuickTaskText.DefaultTime.EVENING);
        ZonedDateTime tonight = now.toLocalDate().atTime(evening / 60, evening % 60).atZone(now.getZone());
        if (tonight.isAfter(now)) choices.put("今晚 " + DailyAgenda.time(evening), tonight);
        int morning = ReminderDefaults.minutes(store, QuickTaskText.DefaultTime.EARLY);
        choices.put("明早 " + DailyAgenda.time(morning),
                now.toLocalDate().plusDays(1).atTime(morning / 60, morning % 60).atZone(now.getZone()));
        choices.put("自选日期和时间", null);
        String[] labels = choices.keySet().toArray(new String[0]);
        Consumer<ZonedDateTime> save = selected -> {
            long when = selected.toInstant().toEpochMilli();
            if (when <= System.currentTimeMillis()) {
                app.toast("提醒时间需要晚于现在");
                return;
            }
            if (!store.moveReminder(task.id, previous, when)) {
                app.toast("待办已更新，请重新打开");
                return;
            }
            changed.run();
            app.toast("下次提醒 " + reminderText(when, selected.getZone()));
            if (!TaskRefresh.notificationsAllowed(app)) app.enableTaskNotifications();
        };
        new AlertDialog.Builder(app).setTitle("改下次提醒")
                .setItems(labels, (dialog, index) -> {
                    ZonedDateTime selected = choices.get(labels[index]);
                    if (selected != null) save.accept(selected);
                    else {
                        long next = previous > 0 ? previous : task.nextReminderAt(now.toInstant().toEpochMilli());
                        ZonedDateTime initial = next > now.toInstant().toEpochMilli()
                                ? Instant.ofEpochMilli(next).atZone(now.getZone()) : now.plusHours(1);
                        pickReminder(app, initial, save);
                    }
                }).setNegativeButton("取消", null).show();
    }

    static void pickReminder(Context context, ZonedDateTime initial, Consumer<ZonedDateTime> chosen) {
        pickDay(context, initial.toLocalDate(), date -> new TimePickerDialog(context,
                (picker, h, m) -> chosen.accept(date.atTime(h, m).atZone(initial.getZone())),
                initial.getHour(), initial.getMinute(), true).show());
    }

    static void pickDay(Context context, LocalDate initial, Consumer<LocalDate> chosen) {
        new DatePickerDialog(context, (v, y, m, d) -> chosen.accept(LocalDate.of(y, m + 1, d)),
                initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
    }

    private static String reminderText(long millis, ZoneId zone) {
        return millis == 0 ? "设置提醒" : Instant.ofEpochMilli(millis).atZone(zone)
                .format(java.time.format.DateTimeFormatter.ofPattern("MM月dd日 HH:mm"));
    }

    static void history(Activity app, Store store) {
        LinearLayout sheet = Ui.column(app);
        EditText search = Ui.input(app, "搜索待办标题", false);
        sheet.addView(search);
        Ui.gap(sheet, 8);
        LinearLayout rows = Ui.column(app);
        ScrollView list = new ScrollView(app);
        list.addView(rows);
        sheet.addView(list, Ui.MATCH, Ui.dp(app, 340));
        ZoneId zone = ZoneId.systemDefault();
        Runnable draw = new Runnable() {
            @Override public void run() {
                rows.removeAllViews();
                List<Store.Task> tasks = store.all();
                tasks.removeIf(task -> !task.done);
                tasks.sort(Comparator.comparing((Store.Task task) -> task.completionDay(zone)).reversed());
                String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
                LocalDate previous = null;
                boolean any = false;
                for (Store.Task task : tasks) {
                    if (!task.text.toLowerCase(Locale.ROOT).contains(query)) continue;
                    any = true;
                    LocalDate date = task.completionDay(zone);
                    if (!date.equals(previous)) {
                        Ui.gap(rows, 12);
                        rows.addView(Ui.label(app, date.toString(), 13, Ui.MUTED, true));
                        previous = date;
                    }
                    LinearLayout itemRow = Ui.row(app);
                    TextView item = Ui.label(app, "✓  " + task.text, 15, Ui.INK, false);
                    Ui.padding(item, 0, 9, 0, 9);
                    Ui.weight(itemRow, item);
                    TextView restore = Ui.button(app, "恢复", false, () -> {
                        store.setDone(task.id, false);
                        run();
                    });
                    restore.setContentDescription("恢复 " + task.text);
                    itemRow.addView(restore);
                    rows.addView(itemRow);
                }
                if (!any) rows.addView(Ui.label(app, "暂无符合条件的待办", 14, Ui.MUTED, false));
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { draw.run(); }
            @Override public void afterTextChanged(Editable e) {}
        });
        draw.run();
        Ui.padding(sheet, 22, 3, 22, 10);
        new AlertDialog.Builder(app).setTitle("完成记录").setView(sheet)
                .setPositiveButton("关闭", null).show();
    }
}
