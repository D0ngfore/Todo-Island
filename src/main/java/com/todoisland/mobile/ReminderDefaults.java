package com.todoisland.mobile;

import android.app.AlarmManager;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Build;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.todoisland.mobile.QuickTaskText.DefaultTime;

final class ReminderDefaults {
    private static String key(DefaultTime time) { return "quick_time_" + time.name(); }

    static int minutes(Store store, DefaultTime time) {
        int value = store.prefs.getInt(key(time), time.minutes);
        return value >= 0 && value < 24 * 60 ? value : time.minutes;
    }

    static String weekendHint(Store store) {
        return "周六、周日 " + DailyAgenda.time(minutes(store, DefaultTime.EARLY)) + " 提醒";
    }

    static void show(MainActivity activity, Store store) {
        LinearLayout form = Ui.column(activity);
        form.addView(Ui.label(activity, "只写日期或时段时使用。紧急周待办采用「早上」的时间。", 13, Ui.MUTED, false));
        DefaultTime[] times = DefaultTime.values();
        int[] values = new int[times.length];
        TextView[] buttons = new TextView[times.length];
        for (DefaultTime time : times) {
            int index = time.ordinal();
            values[index] = minutes(store, time);
            TextView button = Ui.button(activity, DailyAgenda.time(values[index]), false, () -> {});
            buttons[index] = button;
            button.setOnClickListener(v -> TaskDialogs.time(activity, values[index], picked -> {
                values[index] = picked;
                button.setText(DailyAgenda.time(picked));
            }));
            TaskDialogs.field(form, time == DefaultTime.DATE ? "只写日期或周末" : time.period, button);
        }
        Ui.gap(form, 10);
        form.addView(Ui.button(activity, "恢复默认", false, () -> {
            for (DefaultTime time : times) {
                values[time.ordinal()] = time.minutes;
                buttons[time.ordinal()].setText(DailyAgenda.time(time.minutes));
            }
        }));
        AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle("默认提醒时间").setView(TaskDialogs.scroll(form))
                .setNegativeButton("取消", null).setPositiveButton("保存", (dialog, which) -> {
                    SharedPreferences.Editor changes = store.prefs.edit();
                    for (DefaultTime time : times) {
                        int value = values[time.ordinal()];
                        if (value == time.minutes) changes.remove(key(time));
                        else changes.putInt(key(time), value);
                    }
                    changes.apply();
                    TaskRefresh.request(activity);
                });
        if (Build.VERSION.SDK_INT >= 31 && !activity.getSystemService(AlarmManager.class).canScheduleExactAlarms()) {
            builder.setNeutralButton("允许准时提醒", (d, w) -> activity.allowExactReminders());
        }
        builder.show();
    }
}
