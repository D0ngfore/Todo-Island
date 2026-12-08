package com.todoisland.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.widget.LinearLayout;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

final class PrivacyNotice {
    static final String CALENDAR = "privacy_calendar_consent_v2";
    static final String CLIPBOARD = "privacy_clipboard_consent_v2";
    private static final String INTRO = "privacy_introduction_seen_v2";
    private static final String LEGACY = "privacy_local_optional_v1";

    static boolean calendarAllowed(Store store) {
        if (store.prefs.contains(CALENDAR)) return store.prefs.getBoolean(CALENDAR, false);
        return store.prefs.getBoolean(LEGACY, false) && store.prefs.getBoolean(DailyAgenda.ENABLED, false)
                && store.prefs.getLong(DailyAgenda.CALENDAR, -1) >= 0;
    }

    static boolean clipboardAllowed(Store store) { return store.prefs.getBoolean(CLIPBOARD, false); }

    static void first(Activity activity, Store store) {
        if (store.prefs.contains(INTRO) || store.prefs.contains(LEGACY)) return;
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("隐私提示")
                .setMessage("待办保存在本机。日历同步和剪贴板分别由你选择，启用时会提示用途。")
                .setPositiveButton("使用本地待办", (d, w) -> store.prefs.edit().putBoolean(INTRO, true).apply())
                .setNeutralButton("阅读隐私政策", null).create();
        attachPolicyButton(activity, dialog);
    }

    static void requireClipboard(Activity activity, Store store, Runnable action) {
        if (clipboardAllowed(store)) {
            action.run();
            return;
        }
        purpose(activity, "允许使用剪贴板历史",
                "按「保存当前文字」时才读取系统剪贴板。你主动分享给剪贴板历史的文字也会保存在本机。可在设置页底部单独撤回。",
                () -> {
                    store.prefs.edit().putBoolean(CLIPBOARD, true).apply();
                    action.run();
                });
    }

    static void requireCalendar(Activity activity, Store store, Runnable action) {
        if (calendarAllowed(store)) {
            action.run();
            return;
        }
        purpose(activity, "允许同步到手机日历",
                "待办岛会列出可写日历，把未完成日待办的正文、日期、时间和提醒写入你选的日历。账号日历可能同步这些数据。你可以随时关闭同步或撤回同意。",
                () -> {
                    store.prefs.edit().putBoolean(CALENDAR, true).putBoolean(DailyAgenda.ENABLED, false).apply();
                    action.run();
                });
    }

    private static void purpose(Activity activity, String title, String message, Runnable action) {
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title).setMessage(message)
                .setNegativeButton("取消", null)
                .setNeutralButton("阅读隐私政策", null)
                .setPositiveButton("同意并继续", (d, w) -> action.run()).create();
        attachPolicyButton(activity, dialog);
    }

    private static void attachPolicyButton(Activity activity, AlertDialog dialog) {
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener(view -> policy(activity)));
        dialog.show();
    }

    static void policy(Activity activity) {
        Properties publisher = new Properties();
        try (InputStream in = activity.getAssets().open("release-publisher.properties")) {
            publisher.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (java.io.IOException ignored) { }
        String details = "发布主体 " + publisher.getProperty("publisher", "审核候选版，待登记")
                + "\n隐私联系 https://github.com/D0ngfore/Todo-Island/issues"
                + (publisher.containsKey("filing") ? "\nAPP 备案号 " + publisher.getProperty("filing") : "");
        String body;
        try (InputStream in = activity.getAssets().open("privacy-policy.txt")) {
            body = new String(Courses.read(in, 40_000), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) { body = "待办、课表及设置保存在本机。"; }
        LinearLayout form = Ui.column(activity);
        form.addView(Ui.label(activity, details + "\n\n" + body, 14, Ui.INK, false));
        new AlertDialog.Builder(activity).setTitle("隐私政策").setView(TaskDialogs.scroll(form))
                .setPositiveButton("关闭", null).show();
    }

    static void options(Activity activity, Store store) {
        boolean calendar = calendarAllowed(store);
        boolean clipboard = clipboardAllowed(store);
        LinearLayout form = Ui.column(activity);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("隐私选项").setView(form)
                .setPositiveButton("关闭", null).create();
        form.addView(Ui.label(activity, "日历和剪贴板可以单独选择。撤回后仍可使用本地待办。", 14, Ui.INK, false));
        Ui.gap(form, 12);
        form.addView(Ui.button(activity, calendar ? "撤回日历同步同意" : "日历同步 · 未同意", false, () -> {
            dialog.dismiss();
            if (calendar) new AlertDialog.Builder(activity).setTitle("撤回日历同步同意")
                    .setMessage("将关闭日历同步。应用会尝试在仍有权限时移除自己创建的日程。已撤销系统权限时可去日历中手动删除。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("撤回同意", (d, w) -> {
                        android.content.SharedPreferences.Editor editor = store.prefs.edit()
                                .putBoolean(CALENDAR, false).putBoolean(DailyAgenda.ENABLED, false);
                        if (!store.prefs.getString("agenda_owner", "").isEmpty()) editor.putBoolean("agenda_cleanup", true);
                        editor.apply();
                        TaskRefresh.request(activity);
                    }).show();
            else requireCalendar(activity, store, () -> options(activity, store));
        }));
        Ui.gap(form, 8);
        form.addView(Ui.button(activity, clipboard ? "撤回剪贴板同意" : "剪贴板 · 未同意", false, () -> {
            dialog.dismiss();
            if (clipboard) new AlertDialog.Builder(activity).setTitle("撤回剪贴板同意")
                    .setMessage("将停用读取和保存剪贴板。已保存的文字可在剪贴板历史中单独清除。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("撤回同意", (d, w) -> store.prefs.edit().putBoolean(CLIPBOARD, false).apply())
                    .show();
            else requireClipboard(activity, store, () -> options(activity, store));
        }));
        dialog.show();
    }

    static String sharedText(Intent intent, int limit) {
        if (!Intent.ACTION_SEND.equals(intent.getAction()) || !"text/plain".equals(intent.getType())) return null;
        try {
            CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            return text == null || text.length() > limit ? null : text.toString();
        } catch (RuntimeException invalid) { return null; }
    }
}
