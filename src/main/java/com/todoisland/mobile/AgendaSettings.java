package com.todoisland.mobile;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import java.time.*;
import java.util.*;

final class AgendaSettings {
    private final MainActivity app;
    private final Store store;
    final LinearLayout card;
    private final Switch enabled;
    private final TextView status;
    private final View exact;
    private boolean updating;

    AgendaSettings(MainActivity app, Store store) {
        this.app = app;
        this.store = store;
        card = Ui.card(app);
        enabled = new Switch(app);
        enabled.setText("同步到手机日历");
        enabled.setTextSize(17);
        enabled.setTextColor(Ui.INK);
        enabled.setMinHeight(Ui.dp(app, 44));
        card.addView(enabled);
        status = Ui.label(app, "", 13, Ui.MUTED, false);
        card.addView(status);
        Ui.gap(card, 9);
        card.addView(Ui.button(app, "日程设置", false, this::requestConfigure), Ui.MATCH, Ui.WRAP);
        Ui.gap(card, 8);
        card.addView(Ui.button(app, "打开明天", false, this::openTomorrow), Ui.MATCH, Ui.WRAP);
        exact = Ui.button(app, "允许 06:00 精确更新", false, this::requestExact);
        LinearLayout.LayoutParams exactLayout = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        exactLayout.topMargin = Ui.dp(app, 8);
        card.addView(exact, exactLayout);
        enabled.setOnCheckedChangeListener((button, checked) -> {
            if (updating) return;
            if (checked) {
                refresh();
                requestConfigure();
            } else new AlertDialog.Builder(app).setTitle("关闭日历同步")
                    .setMessage("将从日历移除待办岛生成的日程。")
                    .setNegativeButton("取消", (d, w) -> refresh()).setOnCancelListener(d -> refresh())
                    .setPositiveButton("关闭", (d, w) -> {
                        store.prefs.edit().putBoolean(DailyAgenda.ENABLED, false).putBoolean("agenda_cleanup", true).apply();
                        refresh();
                        TaskRefresh.request(app);
                    }).show();
        });
        refresh();
    }

    void refresh() {
        updating = true;
        boolean active = DailyAgenda.active(store);
        enabled.setChecked(active);
        updating = false;
        int from = store.prefs.getInt(DailyAgenda.START, DailyAgenda.DEFAULT_START);
        int to = store.prefs.getInt(DailyAgenda.END, DailyAgenda.DEFAULT_END);
        String detail = store.prefs.getString(DailyAgenda.STATUS, "");
        status.setText("日待办汇总 " + DailyAgenda.time(from) + "–" + DailyAgenda.time(to)
                + (active ? " · " + (detail.isEmpty() ? "同步中" : detail)
                : detail.isEmpty() ? " · 开启后从明天开始" : " · " + detail));
        exact.setVisibility(active && Build.VERSION.SDK_INT >= 31
                && !app.getSystemService(AlarmManager.class).canScheduleExactAlarms() ? View.VISIBLE : View.GONE);
    }

    private void requestExact() {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            app.startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.fromParts("package", app.getPackageName(), null)));
        } catch (ActivityNotFoundException e) {
            app.toast("请在系统设置中允许待办岛使用闹钟和提醒");
        }
    }

    private void requestConfigure() {
        PrivacyNotice.requireCalendar(app, store, () -> {
            if (DailyAgenda.permitted(app)) configure();
            else new AlertDialog.Builder(app).setTitle("允许日历读写")
                    .setMessage("待办岛会列出可写日历，并在你选定的日历中建立和管理自己的待办日程。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("继续", (d, w) -> app.requestCalendarPermissions()).show();
        });
    }

    private void openTomorrow() {
        long at = LocalDate.now().plusDays(1).atTime(7, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        Uri day = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(Long.toString(at)).build();
        try { app.startActivity(new Intent(Intent.ACTION_VIEW, day)); }
        catch (ActivityNotFoundException e) { app.toast("请打开手机日历查看明天的日程"); }
    }

    void configure() {
        if (!PrivacyNotice.calendarAllowed(store)) return;
        List<DailyAgenda.Target> targets;
        try { targets = DailyAgenda.targets(app); }
        catch (RuntimeException e) { app.toast("暂时无法读取手机日历"); return; }
        if (targets.isEmpty()) {
            new AlertDialog.Builder(app).setTitle("没有可写入的日历")
                    .setMessage("请在手机日历中启用一个可编辑的日历，再回来开启同步。")
                    .setPositiveButton("打开日历", (d, w) -> openTomorrow()).setNegativeButton("取消", null).show();
            return;
        }
        LinearLayout form = Ui.column(app);
        long previous = store.prefs.getLong(DailyAgenda.CALENDAR, -1);
        String[] labels = new String[targets.size()];
        int selected = 0;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = targets.get(i).label;
            if (targets.get(i).id == previous) selected = i;
        }
        Spinner target = TaskDialogs.choices(app, labels, selected);
        TaskDialogs.field(form, "写入哪个日历", target);
        TextView detail = Ui.label(app, "如果选择账号日历，待办正文和时间可能会随该账号同步。", 12, Ui.MUTED, false);
        form.addView(detail);
        int[] hours = {store.prefs.getInt(DailyAgenda.START, DailyAgenda.DEFAULT_START),
                store.prefs.getInt(DailyAgenda.END, DailyAgenda.DEFAULT_END)};
        TaskDialogs.field(form, "日待办汇总时段", timeFields(hours));
        Spinner mode = TaskDialogs.choices(app, DailyAgenda.MODES, store.prefs.getInt(DailyAgenda.MODE, 0));
        TaskDialogs.field(form, "日待办汇总标题与排列", mode);
        String[] leads = new String[DailyAgenda.LEADS.length];
        int leadIndex = 0;
        int current = store.prefs.getInt(DailyAgenda.LEAD, 0);
        for (int i = 0; i < leads.length; i++) {
            leads[i] = DailyAgenda.lead(DailyAgenda.LEADS[i]);
            if (DailyAgenda.LEADS[i] == current) leadIndex = i;
        }
        Spinner remind = TaskDialogs.choices(app, leads, leadIndex);
        TaskDialogs.field(form, "系统日历提醒", remind);
        form.addView(Ui.label(app, "带时间的日待办按各自的时间写入日历。启用日历提醒时，会在各自的日程开始时提醒。", 12, Ui.MUTED, false));
        boolean active = DailyAgenda.active(store);
        AlertDialog dialog = new AlertDialog.Builder(app).setTitle("日待办日程")
                .setView(TaskDialogs.scroll(form)).setNegativeButton("取消", null)
                .setPositiveButton(active ? "保存并同步" : "开启同步", null).create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (hours[1] <= hours[0]) { app.toast("结束时间需要晚于开始时间"); return; }
            SharedPreferences.Editor changes = store.prefs.edit().putBoolean(DailyAgenda.ENABLED, true)
                    .putLong(DailyAgenda.CALENDAR, targets.get(target.getSelectedItemPosition()).id)
                    .putInt(DailyAgenda.START, hours[0]).putInt(DailyAgenda.END, hours[1])
                    .putInt(DailyAgenda.MODE, mode.getSelectedItemPosition())
                    .putInt(DailyAgenda.LEAD, DailyAgenda.LEADS[remind.getSelectedItemPosition()])
                    .remove("agenda_cleanup").remove(DailyAgenda.STATUS);
            if (!active) changes.putString(DailyAgenda.START_DAY, LocalDate.now().plusDays(1).toString());
            changes.apply();
            dialog.dismiss();
            refresh();
            TaskRefresh.request(app);
        }));
        dialog.show();
    }

    private LinearLayout timeFields(int[] hours) {
        LinearLayout fields = Ui.column(app);
        for (int i = 0; i < hours.length; i++) {
            int field = i;
            String label = i == 0 ? "开始 " : "结束 ";
            TextView button = Ui.button(app, label + DailyAgenda.time(hours[i]), false, () -> {});
            button.setOnClickListener(v -> TaskDialogs.time(app, hours[field], time -> {
                hours[field] = time;
                button.setText(label + DailyAgenda.time(time));
            }));
            if (i > 0) Ui.gap(fields, 8);
            fields.addView(button, Ui.MATCH, Ui.WRAP);
        }
        return fields;
    }
}
