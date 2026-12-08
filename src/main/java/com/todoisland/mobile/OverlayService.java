package com.todoisland.mobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;
import java.util.List;

public final class OverlayService extends Service {
    static final String STOP = "com.todoisland.mobile.STOP_OVERLAY";
    static final String RESET = "com.todoisland.mobile.RESET_OVERLAY";
    static final String SHOW_COUNTS = "show_counts";
    static boolean running;
    private static final String CHANNEL = "todo_overlay";
    private static final int NOTIFICATION = 52;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Store store;
    private TextView capsule;
    private ScrollView panel;
    private TodoBoard board;
    private WindowManager.LayoutParams capsuleParams;
    private LocalDate lastDay;
    private long lastOutsideClose = -1000;
    private String counts = "待办岛";
    private final SharedPreferences.OnSharedPreferenceChangeListener prefs = (p, key) -> {
        if ("tasks".equals(key) || SHOW_COUNTS.equals(key)) redraw();
    };
    private final Runnable clock = new Runnable() {
        @Override public void run() {
            if (!Settings.canDrawOverlays(OverlayService.this)) { stopSelf(); return; }
            if (!LocalDate.now().equals(lastDay)) redraw();
            timer.postDelayed(this, 15_000L);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        store = new Store(this);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "悬浮待办", NotificationManager.IMPORTANCE_LOW));
        store.prefs.registerOnSharedPreferenceChangeListener(prefs);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (!Settings.canDrawOverlays(this) || wm == null) { stopSelf(); return START_NOT_STICKY; }
        if (intent != null && RESET.equals(intent.getAction())) {
            store.prefs.edit().remove("capsule_x").remove("capsule_y").apply();
            hidePanel();
            placeCapsule();
        }
        startForeground(NOTIFICATION, notification());
        if (capsule == null) {
            try {
                showCapsule();
            } catch (RuntimeException e) {
                android.util.Log.w("TodoIslandOverlay", "Could not show overlay", e);
                stopSelf();
                return START_NOT_STICKY;
            }
            running = true;
            timer.post(clock);
        }
        redraw();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 52,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 53, new Intent(this, OverlayService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setContentTitle("待办岛 · 悬浮待办")
                .setContentText(store.prefs.getBoolean(SHOW_COUNTS, true) ? counts : "点按打开待办岛")
                .setSmallIcon(R.drawable.notif_check).setContentIntent(open)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, "关闭悬浮", stop).build()).build();
    }

    private DisplayMetrics screen() {
        DisplayMetrics d = new DisplayMetrics();
        wm.getDefaultDisplay().getMetrics(d);
        return d;
    }

    private WindowManager.LayoutParams params(int width, int height, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        return p;
    }

    private void placeCapsule() {
        if (capsule == null) return;
        float defaultX = Math.max(0, (screen().widthPixels - capsuleParams.width) / 2f);
        capsuleParams.x = clampX(Ui.dp(this, store.prefs.getFloat("capsule_x", defaultX / screen().density)));
        capsuleParams.y = clampY(Ui.dp(this, store.prefs.getFloat("capsule_y", 10)));
        if (capsule.isAttachedToWindow()) wm.updateViewLayout(capsule, capsuleParams);
    }

    private int clampX(int x) { return Math.max(0, Math.min(screen().widthPixels - capsuleParams.width, x)); }
    private int clampY(int y) { return Math.max(0, Math.min(screen().heightPixels - capsuleParams.height - Ui.dp(this, 60), y)); }

    private void showCapsule() {
        capsule = Ui.label(this, counts, 14, 0xfff5f8ff, true);
        capsule.setGravity(Gravity.CENTER);
        capsule.setBackground(Ui.shape(this, 0xee142643, 25, 0xff607da6));
        capsule.setElevation(Ui.dp(this, 6));
        capsule.setOnClickListener(v -> {
            if (android.os.SystemClock.uptimeMillis() - lastOutsideClose < 250) return;
            if (panel == null) showPanel();
            else hidePanel();
        });
        capsuleParams = params(Math.min(Ui.dp(this, 222), screen().widthPixels), Ui.dp(this, 43),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        capsule.setOnTouchListener(new View.OnTouchListener() {
            private float x, y;
            private int left, top;
            private boolean moved;
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x = event.getRawX(); y = event.getRawY();
                        left = capsuleParams.x; top = capsuleParams.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - x, dy = event.getRawY() - y;
                        if (moved || Math.hypot(dx, dy) > ViewConfiguration.get(OverlayService.this).getScaledTouchSlop()) {
                            moved = true;
                            hidePanel();
                            capsuleParams.x = clampX(left + Math.round(dx));
                            capsuleParams.y = clampY(top + Math.round(dy));
                            wm.updateViewLayout(capsule, capsuleParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            float density = screen().density;
                            store.prefs.edit().putFloat("capsule_x", capsuleParams.x / density)
                                    .putFloat("capsule_y", capsuleParams.y / density).apply();
                        } else capsule.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return false;
                }
            }
        });
        placeCapsule();
        wm.addView(capsule, capsuleParams);
    }

    private void showPanel() {
        int width = Math.min(Ui.dp(this, 520), screen().widthPixels - Ui.dp(this, 20));
        int height = Math.min(Ui.dp(this, 450), screen().heightPixels * 2 / 3);
        WindowManager.LayoutParams p = params(width, height, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN;
        p.x = Math.max(Ui.dp(this, 8), Math.min(screen().widthPixels - width - Ui.dp(this, 8),
                capsuleParams.x + (capsuleParams.width - width) / 2));
        int below = capsuleParams.y + capsuleParams.height + Ui.dp(this, 6);
        p.y = below + height < screen().heightPixels - Ui.dp(this, 58)
                ? below : Math.max(0, capsuleParams.y - height - Ui.dp(this, 6));
        panel = new ScrollView(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                    lastOutsideClose = android.os.SystemClock.uptimeMillis();
                    hidePanel();
                    return true;
                }
                return super.dispatchTouchEvent(event);
            }
        };
        panel.setFillViewport(true);
        panel.setBackground(Ui.shape(this, Ui.BACK, 23, 0xff8da7cc));
        panel.setElevation(Ui.dp(this, 9));
        LinearLayout content = Ui.column(this);
        content.setFocusableInTouchMode(true);
        Ui.pad(content, 12);
        LinearLayout header = Ui.row(this);
        Ui.weight(header, Ui.label(this, "待办岛", 20, Ui.INK, true));
        TextView close = Ui.button(this, "收起", false, this::hidePanel);
        header.addView(close);
        content.addView(header);
        Ui.gap(content, 9);
        board = new TodoBoard(this, false, true, this::redraw);
        content.addView(board, Ui.MATCH, Ui.WRAP);
        panel.addView(content);
        content.requestFocus();
        try {
            wm.addView(panel, p);
        } catch (RuntimeException e) {
            android.util.Log.w("TodoIslandOverlay", "Could not expand overlay", e);
            hidePanel();
        }
    }

    private void hidePanel() {
        if (panel == null) return;
        if (panel.isAttachedToWindow()) {
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(panel.getWindowToken(), 0);
            wm.removeView(panel);
        }
        panel = null;
        board = null;
    }

    private void redraw() {
        if (capsule == null) return;
        lastDay = LocalDate.now();
        List<Store.Task> tasks = store.tasks(lastDay);
        counts = "日待办 " + Store.remaining(tasks, false) + " · 周待办 " + Store.remaining(tasks, true);
        String text = "●  " + (store.prefs.getBoolean(SHOW_COUNTS, true) ? counts : "待办岛");
        capsule.setText(text);
        capsule.setContentDescription(text + "，点按展开待办，可拖动");
        if (board != null) board.refresh();
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification());
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        hidePanel();
        placeCapsule();
    }

    @Override public void onDestroy() {
        timer.removeCallbacksAndMessages(null);
        store.prefs.unregisterOnSharedPreferenceChangeListener(prefs);
        hidePanel();
        if (capsule != null && capsule.isAttachedToWindow()) wm.removeView(capsule);
        capsule = null;
        running = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
