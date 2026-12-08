package com.todoisland.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

public final class TaskWidgetSettings extends Activity {
    static final String STYLE = "task_widget_style";
    static final String FONT = "task_widget_serif";
    static final String MODE = "task_widget_mode";
    static final String HIDE_DONE = "task_widget_hide_done";
    private static final String[] FONTS = {"系统默认", "衬线体"};
    private static final String[] MODES = {"日待办与周待办", "只显示日待办", "只显示周待办"};

    static String key(String name, int id) { return id < 0 ? name : name + ":" + id; }

    static TaskWidgetAppearance appearance(Store store, int id) {
        int base = store.prefs.getInt(STYLE, TaskWidgetAppearance.SOFT.id);
        return TaskWidgetAppearance.saved(id < 0 ? base : store.prefs.getInt(key(STYLE, id), base));
    }

    static boolean serif(Store store, int id) {
        boolean base = store.prefs.getBoolean(FONT, false);
        return id < 0 ? base : store.prefs.getBoolean(key(FONT, id), base);
    }

    static String fontName(Store store) { return FONTS[serif(store, -1) ? 1 : 0]; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id);
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || info == null) {
            finish();
            return;
        }
        boolean isList = HomeWidgets.component(this, HomeWidgets.TASK_LIST).equals(info.provider);
        if (!isList && !HomeWidgets.component(this, HomeWidgets.TASK_COUNTS).equals(info.provider)) {
            finish();
            return;
        }
        show(this, new Store(this), id, isList, () -> {
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
            finish();
        }, this::finish);
    }

    static void show(Activity app, Store store, Runnable saved) {
        show(app, store, -1, true, saved, () -> {});
    }

    private static void show(Activity app, Store store, int id, boolean isList, Runnable saved, Runnable cancelled) {
        LinearLayout form = Ui.column(app);
        TaskWidgetAppearance[] options = TaskWidgetAppearance.values();
        String[] titles = Arrays.stream(options).map(style -> style.title).toArray(String[]::new);
        int selected = Arrays.asList(options).indexOf(appearance(store, id));
        int mode = store.prefs.getInt(key(MODE, id), store.prefs.getInt(MODE, 0));
        boolean hide = store.prefs.getBoolean(key(HIDE_DONE, id), store.prefs.getBoolean(HIDE_DONE, false));
        Spinner styles = TaskDialogs.choices(app, titles, selected);
        TaskDialogs.field(form, "卡片材质", styles);
        TextView note = Ui.label(app, "", 12, Ui.MUTED, false);
        form.addView(note);
        Spinner fonts = TaskDialogs.choices(app, FONTS, serif(store, id) ? 1 : 0);
        TaskDialogs.field(form, "字体", fonts);
        Ui.gap(form, 10);

        FrameLayout stage = stage(app);
        LinearLayout displayed = Ui.column(app);
        Ui.pad(displayed, 10);
        stage.addView(displayed, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        int stageHeight = 20 + (isList ? TaskWidgetViews.LIST_HEIGHT : 0)
                + (id < 0 || !isList ? TaskWidgetViews.COUNTS_HEIGHT + (isList ? 8 : 0) : 0);
        form.addView(stage, Ui.MATCH, Ui.dp(app, stageHeight));
        CheckBox paleWallpaper = new CheckBox(app);
        paleWallpaper.setText("用浅色壁纸预览");
        paleWallpaper.setOnCheckedChangeListener((view, checked) -> {
            ImageView wallpaper = (ImageView) stage.getChildAt(0);
            if (checked) wallpaper.setColorFilter(0xB6FFF8EF, PorterDuff.Mode.SRC_ATOP);
            else wallpaper.clearColorFilter();
        });
        form.addView(paleWallpaper);

        Spinner groups = TaskDialogs.choices(app, MODES, mode);
        CheckBox completed = new CheckBox(app);
        completed.setText("隐藏已完成项");
        completed.setChecked(hide);
        if (isList) {
            TaskDialogs.field(form, "4×2 清单显示", groups);
            form.addView(completed);
        }

        List<Store.Task> tasks = store.tasks(LocalDate.now());
        if (tasks.isEmpty()) tasks = exampleTasks();
        List<Store.Task> sample = tasks;
        Runnable preview = () -> {
            TaskWidgetAppearance style = options[Math.max(0, styles.getSelectedItemPosition())];
            boolean useSerif = fonts.getSelectedItemPosition() == 1;
            note.setText(style.description);
            displayed.removeAllViews();
            if (isList) {
                addCard(app, displayed, HomeWidgets.TASK_LIST, sample, style, groups.getSelectedItemPosition(),
                        completed.isChecked(), useSerif, Ui.MATCH);
            }
            if (id < 0 || !isList) {
                if (isList) Ui.gap(displayed, 8);
                addCard(app, displayed, HomeWidgets.TASK_COUNTS, sample, style, 0, false, useSerif, Ui.dp(app, 134));
            }
        };
        AdapterView.OnItemSelectedListener changes = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long stableId) { preview.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
        styles.setOnItemSelectedListener(changes);
        fonts.setOnItemSelectedListener(changes);
        groups.setOnItemSelectedListener(changes);
        completed.setOnCheckedChangeListener((view, checked) -> preview.run());
        preview.run();

        String header = id < 0 ? "个性化" : isList ? "待办清单外观" : "待办计数外观";
        new AlertDialog.Builder(app).setTitle(header)
                .setView(TaskDialogs.scroll(form)).setOnCancelListener(d -> cancelled.run())
                .setNegativeButton("取消", (d, w) -> cancelled.run())
                .setPositiveButton("保存", (d, w) -> {
                    android.content.SharedPreferences.Editor editor = store.prefs.edit()
                            .putInt(key(STYLE, id), options[styles.getSelectedItemPosition()].id)
                            .putBoolean(key(FONT, id), fonts.getSelectedItemPosition() == 1);
                    if (isList) editor.putInt(key(MODE, id), groups.getSelectedItemPosition())
                            .putBoolean(key(HIDE_DONE, id), completed.isChecked());
                    editor.apply();
                    HomeWidgets.updateTasks(app);
                    saved.run();
                }).show();
    }

    static FrameLayout stage(Context c) {
        FrameLayout stage = new FrameLayout(c);
        stage.setBackground(Ui.shape(c, 0xff15374c, 15, 0));
        stage.setClipToOutline(true);
        ImageView wallpaper = new ImageView(c);
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0xff143657, 0xff3a6370, 0xff4f446c});
        wallpaper.setImageDrawable(background);
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        stage.addView(wallpaper, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        return stage;
    }

    static void addCard(Context c, LinearLayout group, int type, List<Store.Task> tasks,
                        TaskWidgetAppearance style, int mode, boolean hide, boolean serif, int width) {
        int height = type == HomeWidgets.TASK_LIST ? TaskWidgetViews.LIST_HEIGHT : TaskWidgetViews.COUNTS_HEIGHT;
        View card = TaskWidgetViews.preview(c, type, tasks, height, style, mode, hide, serif).apply(c, group);
        group.addView(card, width, Ui.dp(c, height));
    }

    static List<Store.Task> exampleTasks() {
        LocalDate today = LocalDate.now();
        return Arrays.asList(
                new Store.Task("preview-1", "读二十页", false, today, 1, false, 0),
                new Store.Task("preview-2", "整理课堂笔记", false, today, 2, false, 0),
                new Store.Task("preview-3", "准备周末清单", true, today, 3, false, 0),
                new Store.Task("preview-4", "收拾书桌", false, today, 4, true, 0));
    }
}
