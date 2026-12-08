package com.todoisland.mobile;

import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Handler;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.UUID;

final class WidgetPinFlow {
    private static final long WAIT_MILLIS = 2200;
    private final MainActivity app;
    private final Handler handler;
    private final Store store;
    private final AppWidgetManager manager;
    private final Runnable check = this::checkForResult;
    private Request request;

    WidgetPinFlow(MainActivity app, Handler handler, Store store) {
        this.app = app;
        this.handler = handler;
        this.store = store;
        manager = AppWidgetManager.getInstance(app);
    }

    private static final class Request {
        final int type;
        final int[] previousIds;
        final long at = SystemClock.elapsedRealtime();
        final String token = UUID.randomUUID().toString();

        Request(int type, int[] previousIds) {
            this.type = type;
            this.previousIds = previousIds;
            Arrays.sort(this.previousIds);
        }
    }

    void pin(int type) {
        request = null;
        handler.removeCallbacks(check);
        if (manager == null || !manager.isRequestPinAppWidgetSupported()) {
            manual(type, false);
            return;
        }
        Request next = new Request(type, ids(type));
        try {
            if (manager.requestPinAppWidget(HomeWidgets.component(app, type), null,
                    HomeWidgets.pinCallback(app, type, next.token))) {
                request = next;
                app.toast("已向桌面发出添加请求");
                focused();
                return;
            }
        } catch (IllegalStateException | SecurityException ignored) {
            // A launcher may restrict pin requests for the current app or profile.
        }
        manual(type, false);
    }

    void focused() {
        if (request == null) return;
        handler.removeCallbacks(check);
        long delay = Math.max(350, request.at + WAIT_MILLIS - SystemClock.elapsedRealtime());
        handler.postDelayed(check, delay);
    }

    void acknowledge() {
        if (request == null || !request.token.equals(store.prefs.getString(HomeWidgets.PIN_RESULT, ""))) return;
        request = null;
        handler.removeCallbacks(check);
        app.toast("小组件已添加到桌面");
    }

    private int[] ids(int type) {
        return manager.getAppWidgetIds(HomeWidgets.component(app, type));
    }

    private void checkForResult() {
        if (request == null || !app.hasWindowFocus() || app.isFinishing() || app.isDestroyed()) return;
        acknowledge();
        Request pending = request;
        if (pending == null) return;
        request = null;
        for (int id : ids(pending.type)) {
            if (Arrays.binarySearch(pending.previousIds, id) < 0) {
                app.toast("小组件已添加到桌面");
                return;
            }
        }
        manual(pending.type, true);
    }

    private void manual(int type, boolean sent) {
        String opening = sent ? "当前桌面没有确认添加。" : "当前桌面需要手动添加。";
        String maker = android.os.Build.MANUFACTURER;
        boolean xiaomi = "xiaomi".equalsIgnoreCase(maker) || "redmi".equalsIgnoreCase(maker);
        String path = xiaomi ? "在桌面长按空白处或双指捏合，选择「添加小部件 → 安卓小部件 → 待办岛」"
                : "在桌面长按空白处，打开「小组件」并找到「待办岛」";
        new AlertDialog.Builder(app).setTitle("添加" + HomeWidgets.TITLES[type])
                .setMessage(opening + "\n\n" + path + "，再选「" + HomeWidgets.TITLES[type] + "」。")
                .setNegativeButton("关闭", null)
                .setPositiveButton("去桌面", (dialog, which) -> {
                    Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { app.startActivity(home); }
                    catch (android.content.ActivityNotFoundException ignored) { app.moveTaskToBack(true); }
                }).show();
    }

    void dispose() {
        handler.removeCallbacks(check);
        request = null;
    }
}
