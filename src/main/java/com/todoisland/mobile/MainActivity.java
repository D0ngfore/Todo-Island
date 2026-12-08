package com.todoisland.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int OVERLAY_PERMISSION = 11, IMPORT = 12, AGENDA_PERMISSION = 15;
    private static final int TASK_NOTIFICATIONS = 16, BACKUP_EXPORT = 17, BACKUP_RESTORE = 18;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Preview> previews = new ArrayList<>();
    private final String[] tabs = {"待办", "剪贴板", "小组件", "设置"};
    private final int[] tabScroll = new int[tabs.length];
    private Store store;
    private LinearLayout root, content;
    private ScrollView scroll;
    private TodoBoard board;
    private ClipboardPage clipboardPage;
    private TextView dailyOverview, weeklyOverview;
    private View taskListPreview, taskCountsPreview;
    private AgendaSettings agendaSettings;
    private WidgetPinFlow widgetPins;
    private final SystemSample system = new SystemSample();
    private LocalDate lastDay = LocalDate.now();
    private LocalDate selected = lastDay;
    private YearMonth month = YearMonth.from(lastDay);
    private int page;
    private int renderedPage = -1;
    private int importYear;
    private Bundle taskDrafts;
    private Bundle clipboardFilter;
    private boolean visible;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            system.updateCpu();
            for (Preview preview : previews) if (preview.type == 2) preview.invalidate();
            LocalDate today = LocalDate.now();
            if (!lastDay.equals(today)) {
                lastDay = today;
                selected = today;
                month = YearMonth.from(today);
                HomeWidgets.updateAll(MainActivity.this);
                TaskRefresh.request(MainActivity.this);
                render();
            }
            main.postDelayed(this, 1500);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, key) -> {
        if ("tasks".equals(key)) {
            if (board != null) board.refresh();
            updateOverview();
            refreshTaskPreviews();
        }
        if (agendaSettings != null && (DailyAgenda.STATUS.equals(key) || DailyAgenda.ENABLED.equals(key) || PrivacyNotice.CALENDAR.equals(key))) agendaSettings.refresh();
        if (HomeWidgets.PIN_RESULT.equals(key)) widgetPins.acknowledge();
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        widgetPins = new WidgetPinFlow(this, main, store);
        if (state != null) {
            page = state.getInt("page");
            importYear = state.getInt("importYear");
            taskDrafts = state.getBundle("taskDrafts");
            clipboardFilter = state.getBundle("clipboardFilter");
            int[] positions = state.getIntArray("tabScroll");
            if (positions != null && positions.length == tabScroll.length) {
                System.arraycopy(positions, 0, tabScroll, 0, tabScroll.length);
            }
        }
        handleIntent(getIntent());
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        rememberPage();
        super.onSaveInstanceState(state);
        state.putInt("page", page);
        state.putInt("importYear", importYear);
        state.putBundle("taskDrafts", taskDrafts);
        state.putBundle("clipboardFilter", clipboardFilter);
        state.putIntArray("tabScroll", tabScroll.clone());
    }

    @Override public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        int card = intent.getIntExtra(HomeWidgets.OPEN_CARD, -1);
        boolean openWidgetPreview = card >= 0 && card < HomeWidgets.TASK_LIST && card != 3;
        if (openWidgetPreview) page = 2;
        if (HomeWidgets.isTaskWidget(card)) page = 0;
        if ("com.todoisland.mobile.OPEN_TASKS".equals(intent.getAction())) page = 0;
        String shared = PrivacyNotice.sharedText(intent, 20_000);
        if (shared != null) {
            intent.setAction(null);
            page = 1;
        }
        render();
        if (shared != null) PrivacyNotice.requireClipboard(this, store, () -> {
            if (ClipboardPage.save(store, shared)) {
                render(true);
                toast("已保存共享文字");
            }
        });
        else PrivacyNotice.first(this, store);
        if (openWidgetPreview) {
            View target = content.findViewWithTag("card-" + card);
            if (target != null) {
                ScrollView destination = scroll;
                afterScrollLayout(destination, () -> destination.scrollTo(0, target.getTop()));
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        store.prefs.registerOnSharedPreferenceChangeListener(listener);
        if (board != null) board.refresh();
        updateOverview();
        refreshTaskPreviews();
        if (agendaSettings != null) agendaSettings.refresh();
        TaskRefresh.request(this);
        main.post(tick);
    }

    @Override protected void onPause() {
        main.removeCallbacks(tick);
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener);
        visible = false;
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && widgetPins != null) widgetPins.focused();
    }

    @Override protected void onDestroy() {
        widgetPins.dispose();
        super.onDestroy();
    }

    private void show(int next) {
        if (page != next) {
            View focus = getCurrentFocus();
            if (focus instanceof EditText) {
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
            page = next;
            render();
        } else {
            scroll.smoothScrollTo(0, 0);
        }
    }

    private void rememberPage() {
        if (renderedPage < 0) return;
        if (scroll.isLaidOut()) tabScroll[renderedPage] = scroll.getScrollY();
        if (board != null) taskDrafts = board.saveDrafts();
        if (clipboardPage != null) clipboardFilter = clipboardPage.saveFilter();
    }

    private void render() {
        render(false);
    }

    private void render(boolean revealNewClip) {
        rememberPage();
        if (revealNewClip) {
            tabScroll[1] = 0;
            clipboardFilter = null;
        }
        renderedPage = page;
        board = null;
        clipboardPage = null;
        dailyOverview = weeklyOverview = null;
        taskListPreview = null;
        taskCountsPreview = null;
        agendaSettings = null;
        previews.clear();
        root = Ui.column(this);
        root.setBackgroundColor(Ui.BACK);
        root.setFocusableInTouchMode(true);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
        addHeader();
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        content = Ui.column(this);
        Ui.padding(content, 17, 10, 17, 23);
        scroll.addView(content, Ui.MATCH, Ui.WRAP);
        if (page == 0) addTasks();
        if (page == 1) {
            clipboardPage = new ClipboardPage(this, store, clipboardFilter);
            content.addView(clipboardPage, Ui.MATCH, Ui.WRAP);
        }
        if (page == 2) addWidgets();
        if (page == 3) addSettings();
        int savedY = tabScroll[page];
        if (savedY > 0) {
            ScrollView destination = scroll;
            afterScrollLayout(destination, () -> destination.scrollTo(0, savedY));
        }
    }

    private void afterScrollLayout(ScrollView destination, Runnable action) {
        destination.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                destination.removeOnLayoutChangeListener(this);
                if (scroll == destination) action.run();
            }
        });
    }

    private void addHeader() {
        LinearLayout heading = Ui.row(this);
        Ui.padding(heading, 17, 9, 17, 8);
        android.widget.ImageView emblem = new android.widget.ImageView(this);
        emblem.setImageResource(R.drawable.island);
        heading.addView(emblem, Ui.dp(this, 36), Ui.dp(this, 36));
        Ui.gap(heading, 10);
        Ui.weight(heading, Ui.label(this, "待办岛", 25, Ui.INK, true));
        LocalDate today = LocalDate.now();
        TextView when = Ui.label(this, Almanac.display(today) + "  " + Almanac.week(today), 12, Ui.MUTED, false);
        when.setGravity(Gravity.CENTER);
        Ui.padding(when, 9, 6, 9, 6);
        when.setBackground(Ui.shape(this, Ui.SURFACE, 12, Ui.STROKE));
        heading.addView(when);
        root.addView(heading);
        LinearLayout navigation = Ui.row(this);
        navigation.setBackground(Ui.shape(this, 0xffeeebe4, 14, 0));
        Ui.pad(navigation, 3);
        for (int i = 0; i < tabs.length; i++) {
            int current = i;
            boolean selectedTab = page == i;
            TextView tab = Ui.label(this, tabs[i], 14, selectedTab ? Ui.BLUE : Ui.MUTED, selectedTab);
            tab.setGravity(Gravity.CENTER);
            tab.setMinimumHeight(Ui.dp(this, 44));
            tab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x19285a9d),
                    Ui.shape(this, selectedTab ? Ui.SURFACE : 0, 11, selectedTab ? Ui.STROKE : 0),
                    Ui.shape(this, 0xffffffff, 11, 0)));
            tab.setOnClickListener(v -> show(current));
            tab.setFocusable(true);
            tab.setSelected(selectedTab);
            Ui.weight(navigation, tab);
            if (i < tabs.length - 1) Ui.gap(navigation, 3);
        }
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        placement.setMargins(Ui.dp(this, 17), 0, Ui.dp(this, 17), Ui.dp(this, 3));
        root.addView(navigation, placement);
    }

    private void addTasks() {
        LinearLayout hero = Ui.card(this);
        Ui.padding(hero, 12, 6, 12, 11);
        LinearLayout tools = Ui.row(this);
        TextView heading = Ui.label(this, "待办总览", 15, Ui.INK, true);
        TextView search = overviewAction("查找待办", () -> TaskSearch.show(this, store, this::updateOverview));
        TextView reminders = overviewAction("提醒", () -> ReminderList.show(this, store, this::updateOverview));
        reminders.setContentDescription("提醒一览");
        TextView history = overviewAction("完成记录", () -> TaskDialogs.history(this, store));
        android.content.res.Configuration config = getResources().getConfiguration();
        if (config.screenWidthDp / config.fontScale < 285) {
            Ui.padding(heading, 3, 5, 3, 0);
            hero.addView(heading);
            Ui.weight(tools, search);
            Ui.weight(tools, reminders);
            Ui.weight(tools, history);
        } else {
            Ui.weight(tools, heading);
            tools.addView(search);
            tools.addView(reminders);
            tools.addView(history);
        }
        hero.addView(tools);
        Ui.gap(hero, 4);
        LinearLayout counts = Ui.row(this);
        dailyOverview = Ui.button(this, "", false, () -> jumpToSection(false));
        weeklyOverview = Ui.button(this, "", false, () -> jumpToSection(true));
        Ui.weight(counts, dailyOverview);
        Ui.gap(counts, 8);
        Ui.weight(counts, weeklyOverview);
        hero.addView(counts, Ui.MATCH, Ui.WRAP);
        content.addView(hero, Ui.MATCH, Ui.WRAP);
        Ui.gap(content, 12);
        board = new TodoBoard(this, getResources().getConfiguration().screenWidthDp >= 640, false, this::updateOverview);
        board.restoreDrafts(taskDrafts);
        content.addView(board, Ui.MATCH, Ui.WRAP);
        updateOverview();
    }

    private TextView overviewAction(String title, Runnable action) {
        TextView button = Ui.button(this, title, false, action);
        button.setTextSize(13);
        Ui.padding(button, 8, 4, 8, 4);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x19285a9d),
                null, Ui.shape(this, 0xffffffff, 10, 0)));
        return button;
    }

    private void jumpToSection(boolean weekly) {
        if (board == null) return;
        View section = board.sectionView(weekly);
        Rect bounds = new Rect();
        section.getDrawingRect(bounds);
        scroll.offsetDescendantRectToMyCoords(section, bounds);
        scroll.smoothScrollTo(0, Math.max(0, bounds.top - Ui.dp(this, 6)));
    }

    private void updateOverview() {
        if (dailyOverview == null) return;
        List<Store.Task> tasks = store.tasks(LocalDate.now());
        updateOverviewCount(dailyOverview, "日待办", Store.remaining(tasks, false));
        updateOverviewCount(weeklyOverview, "周待办", Store.remaining(tasks, true));
    }

    private void updateOverviewCount(TextView view, String title, int count) {
        view.setText(title + " " + count);
        view.setContentDescription("跳到" + title + "，" + count + " 项未完成");
    }

    private void addWidgets() {
        content.addView(Ui.button(this, "待办小组件外观与显示", false,
                () -> TaskWidgetSettings.show(this, store, this::render)));
        Ui.gap(content, 11);
        List<Store.Task> tasks = store.tasks(LocalDate.now());
        taskListPreview = addTaskWidgetPreview(HomeWidgets.TASK_LIST, "4 × 2", TaskWidgetViews.LIST_HEIGHT, Ui.MATCH, tasks);
        taskCountsPreview = addTaskWidgetPreview(HomeWidgets.TASK_COUNTS, "2 × 1", TaskWidgetViews.COUNTS_HEIGHT, Ui.dp(this, 144), tasks);
        int[] heights = {152, 230, 145, 194};
        for (int type : HomeWidgets.INFO_TYPES) {
            LinearLayout item = widgetCard(type, null);
            if (type < 4) {
                Preview preview = new Preview(type);
                previews.add(preview);
                item.addView(preview, Ui.MATCH, Ui.dp(this, heights[type]));
                if (type == 1) addMonthControls(item, preview);
                if (type == 2) {
                    Ui.gap(item, 9);
                    item.addView(Ui.label(this, "应用 CPU 每 1.5 秒采样。设备内存由安卓系统提供。", 12, Ui.MUTED, false));
                }
            } else addCourses(item);
            content.addView(item, Ui.MATCH, Ui.WRAP);
            Ui.gap(content, 12);
        }
    }

    private LinearLayout widgetCard(int type, String size) {
        LinearLayout item = Ui.card(this);
        item.setTag("card-" + type);
        LinearLayout head = Ui.row(this);
        LinearLayout title = Ui.column(this);
        title.addView(Ui.label(this, HomeWidgets.TITLES[type], 18, Ui.INK, true));
        if (size != null) {
            Ui.gap(title, 3);
            title.addView(Ui.label(this, size, 12, Ui.MUTED, false));
        }
        Ui.weight(head, title);
        head.addView(Ui.button(this, "添加到桌面", false, () -> widgetPins.pin(type)));
        item.addView(head);
        Ui.gap(item, 8);
        return item;
    }

    private View addTaskWidgetPreview(int type, String size, int height, int width, List<Store.Task> tasks) {
        LinearLayout item = widgetCard(type, size);
        View sample = TaskWidgetViews.create(this, type, tasks, height).apply(this, item);
        android.widget.FrameLayout stage = TaskWidgetSettings.stage(this);
        LinearLayout group = Ui.column(this);
        Ui.pad(group, 9);
        group.addView(sample, width, Ui.dp(this, height));
        stage.addView(group, new android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        item.addView(stage, Ui.MATCH, Ui.dp(this, height + 18));
        content.addView(item, Ui.MATCH, Ui.WRAP);
        Ui.gap(content, 12);
        return sample;
    }

    private void refreshTaskPreviews() {
        if (taskListPreview == null || taskCountsPreview == null) return;
        List<Store.Task> tasks = store.tasks(LocalDate.now());
        TaskWidgetViews.create(this, HomeWidgets.TASK_LIST, tasks, TaskWidgetViews.LIST_HEIGHT)
                .reapply(this, taskListPreview);
        TaskWidgetViews.create(this, HomeWidgets.TASK_COUNTS, tasks, TaskWidgetViews.COUNTS_HEIGHT)
                .reapply(this, taskCountsPreview);
    }

    private void addMonthControls(LinearLayout item, Preview preview) {
        Ui.gap(item, 9);
        LinearLayout controls = Ui.row(this);
        Ui.weight(controls, Ui.button(this, "上个月", false, () -> moveMonth(-1, preview)));
        Ui.gap(controls, 8);
        Ui.weight(controls, Ui.button(this, "今天", false, () -> {
            selected = LocalDate.now();
            month = YearMonth.from(selected);
            preview.invalidate();
        }));
        Ui.gap(controls, 8);
        Ui.weight(controls, Ui.button(this, "下个月", false, () -> moveMonth(1, preview)));
        item.addView(controls);
    }

    private void moveMonth(int by, Preview preview) {
        month = month.plusMonths(by);
        selected = month.equals(YearMonth.now()) ? LocalDate.now() : month.atDay(1);
        preview.invalidate();
    }

    private final class Preview extends View {
        final int type;
        Preview(int type) {
            super(MainActivity.this);
            this.type = type;
            setBackground(Ui.shape(MainActivity.this, 0xfff0f5ff, 17, Ui.STROKE));
            setContentDescription(CardDrawing.accessible(MainActivity.this, type, LocalDate.now()));
        }
        @Override protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            canvas.save();
            canvas.scale(density, density);
            CardDrawing.draw(canvas, MainActivity.this, type, getWidth() / density, getHeight() / density,
                    LocalDate.now(), month, selected);
            canvas.restore();
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (type != 1) return super.onTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                float density = getResources().getDisplayMetrics().density;
                float x = event.getX() / density, y = event.getY() / density;
                float width = getWidth() / density, height = getHeight() / density;
                int col = (int)Math.floor((x - 11) / ((width - 22) / 7));
                int row = (int)Math.floor((y - 47) / ((height - 66) / 6));
                int day = row * 7 + col - month.atDay(1).getDayOfWeek().getValue() + 2;
                if (col >= 0 && col < 7 && row >= 0 && row < 6 && day >= 1 && day <= month.lengthOfMonth()) {
                    selected = month.atDay(day);
                    setContentDescription(Almanac.display(selected) + " " + Almanac.lunarText(selected) + " " + Almanac.event(selected));
                    invalidate();
                    performClick();
                }
            }
            return true;
        }
        @Override public boolean performClick() { super.performClick(); return true; }
    }

    private void addCourses(LinearLayout card) {
        Courses courses = new Courses(this);
        LocalDate today = LocalDate.now();
        courses.pruneChecks(store, today);
        if (!courses.hasCourses()) {
            card.addView(Ui.label(this, "暂无课表", 14, Ui.MUTED, false));
            Ui.gap(card, 9);
            card.addView(Ui.button(this, "导入 Excel", false, this::chooseYear));
            return;
        }
        CourseDialogs schedule = new CourseDialogs(this, store, this::updateCourses);
        LinearLayout scheduleActions = Ui.row(this);
        Ui.weight(scheduleActions, Ui.button(this, "查看课表", false, schedule::browse));
        Ui.gap(scheduleActions, 7);
        Ui.weight(scheduleActions, Ui.button(this, "调整记录", false, schedule::history));
        card.addView(scheduleActions);
        Ui.gap(card, 10);
        for (int n = 0; n < 2; n++) {
            LocalDate day = today.plusDays(n);
            List<Courses.Lesson> lessons = courses.on(day);
            String week = lessons.isEmpty() || lessons.get(0).week < 1 ? "" : " · 第 " + lessons.get(0).week + " 周";
            TextView heading = Ui.label(this, (n == 0 ? "今天" : "明天") + " · " + Almanac.week(day)
                    + " " + Almanac.display(day) + week, 14, Ui.BLUE, true);
            card.addView(heading);
            Ui.gap(card, 4);
            if (lessons.isEmpty()) card.addView(Ui.label(this, "没有课程", 13, Ui.MUTED, false));
            boolean midday = false;
            for (Courses.Lesson lesson : lessons) {
                if (!midday && lesson.start.compareTo("12:00") >= 0) {
                    divider(card);
                    midday = true;
                }
                LinearLayout line = Ui.row(this);
                LinearLayout words = Ui.column(this);
                TextView time = Ui.label(this, lesson.time() + CourseDialogs.changeLabel(courses, lesson), 11, Ui.MUTED, false);
                TextView title = Ui.label(this, lesson.title(), 14, Ui.INK, false);
                words.addView(time);
                Ui.gap(words, 3);
                words.addView(title);
                Ui.padding(words, 0, 5, 0, 5);
                words.setOnClickListener(v -> schedule.menu(lesson));
                Ui.weight(line, words);
                TextView adjust = Ui.label(this, "调整", 12, Ui.BLUE, true);
                adjust.setGravity(Gravity.CENTER);
                adjust.setContentDescription("调整 " + lesson.name);
                adjust.setOnClickListener(v -> schedule.menu(lesson));
                line.addView(adjust, Ui.dp(this, 44), Ui.dp(this, 42));
                CheckBox box = new CheckBox(this);
                boolean done = Courses.checked(store, lesson);
                box.setChecked(done);
                box.setContentDescription("标记 " + Almanac.display(day) + " " + lesson.name);
                courseStyle(title, done);
                box.setOnCheckedChangeListener((v, checked) -> {
                    Courses.toggle(store, lesson);
                    courseStyle(title, checked);
                    HomeWidgets.update(this, 4);
                });
                line.addView(box, Ui.dp(this, 44), Ui.dp(this, 42));
                card.addView(line);
            }
            if (!midday && !lessons.isEmpty()) divider(card);
            Ui.gap(card, 11);
        }
        if (!courses.source().isEmpty()) {
            card.addView(Ui.label(this, "数据 · " + courses.source(), 12, Ui.MUTED, false));
            Ui.gap(card, 9);
        }
        LinearLayout controls = Ui.row(this);
        Ui.weight(controls, Ui.button(this, "导入 Excel", false, this::chooseYear));
        Ui.gap(controls, 7);
        Ui.weight(controls, Ui.button(this, "清空课表", false, () ->
                new AlertDialog.Builder(this).setTitle("清空课表")
                        .setMessage("将移除已导入的课程、调整记录和勾选记录。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清空", (d, w) -> {
                            SharedPreferences.Editor changes = store.prefs.edit().remove(Courses.DATA);
                            for (String key : store.prefs.getAll().keySet()) {
                                if (key.startsWith("checked:")) changes.remove(key);
                            }
                            changes.apply();
                            updateCourses();
                        }).show()));
        card.addView(controls);
    }

    private void courseStyle(TextView title, boolean done) {
        int flags = title.getPaintFlags();
        title.setPaintFlags(done ? flags | Paint.STRIKE_THRU_TEXT_FLAG : flags & ~Paint.STRIKE_THRU_TEXT_FLAG);
        title.setTextColor(done ? Ui.MUTED : Ui.INK);
    }

    private void divider(LinearLayout card) {
        TextView mark = Ui.label(this, "────────────   12:00   ────────────", 11, Ui.MUTED, false);
        mark.setGravity(Gravity.CENTER);
        Ui.padding(mark, 0, 1, 0, 4);
        card.addView(mark);
    }

    private void chooseYear() {
        EditText year = Ui.input(this, "四位年份", false);
        year.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        year.setText(Integer.toString(LocalDate.now().getYear()));
        year.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("课表起始年份").setMessage("请使用「第N周」工作表，A1 填日期范围，A3–A7 填节次，B–H 为周一至周日。")
                .setView(year).setNegativeButton("取消", null).setPositiveButton("选择文件", (d, w) -> {
                    try { importYear = Integer.parseInt(year.getText().toString().trim()); }
                    catch (NumberFormatException e) { importYear = 0; }
                    if (importYear < 1900 || importYear > 2200) { toast("请输入 1900–2200 之间的年份"); return; }
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                    try { startActivityForResult(pick, IMPORT); }
                    catch (android.content.ActivityNotFoundException e) { toast("手机没有可用的文件选择器"); }
                }).show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == OVERLAY_PERMISSION) {
            if (Settings.canDrawOverlays(this)) startOverlay();
            else toast("可在设置中随时开启悬浮窗权限");
        }
        if (request == IMPORT && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            int year = importYear;
            new Thread(() -> importFile(uri, year), "course-import").start();
        }
        if ((request == BACKUP_EXPORT || request == BACKUP_RESTORE) && result == RESULT_OK
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            new Thread(() -> backupFile(uri, request == BACKUP_EXPORT), "task-backup").start();
        }
    }

    private void importFile(Uri uri, int year) {
        try (InputStream stream = getContentResolver().openInputStream(uri)) {
            if (stream == null) throw new java.io.IOException("文件无法读取");
            String filename = "导入课表.xlsx";
            try (android.database.Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) filename = c.getString(0);
            }
            org.json.JSONObject parsed = XlsxImport.parse(stream, filename, year);
            String json = parsed.toString();
            main.post(() -> {
                store.prefs.edit().putString(Courses.DATA, json).apply();
                updateCourses();
                toast("已导入 " + parsed.optJSONArray("lessons").length() + " 节课");
            });
        } catch (Exception e) {
            main.post(() -> toast("导入失败 · " + (e.getMessage() == null ? "请检查课表格式" : e.getMessage())));
        }
    }

    private void updateCourses() {
        HomeWidgets.update(this, 4);
        if (page == 2) render();
    }

    private void addSettings() {
        LinearLayout appearance = Ui.card(this);
        appearance.addView(Ui.label(this, "个性化", 18, Ui.INK, true));
        Ui.gap(appearance, 7);
        appearance.addView(Ui.label(this, "字体和待办小组件外观", 13, Ui.MUTED, false));
        Ui.gap(appearance, 9);
        appearance.addView(Ui.button(this, "字体 · " + TaskWidgetSettings.fontName(store), false,
                () -> TaskWidgetSettings.show(this, store, this::render)), Ui.MATCH, Ui.WRAP);
        content.addView(appearance, Ui.MATCH, Ui.WRAP);
        settingsGroup("日历与提醒");
        agendaSettings = new AgendaSettings(this, store);
        content.addView(agendaSettings.card, Ui.MATCH, Ui.WRAP);
        Ui.gap(content, 11);
        content.addView(Ui.button(this, "默认提醒时间", false, () -> ReminderDefaults.show(this, store)), Ui.MATCH, Ui.WRAP);
        Ui.gap(content, 11);
        addLockSummarySettings();
        settingsGroup("悬浮与备份");
        LinearLayout overlay = Ui.card(this);
        overlay.addView(Ui.label(this, "悬浮待办", 19, Ui.INK, true));
        Ui.gap(overlay, 8);
        overlay.addView(Ui.label(this, "允许显示在其他应用上层后，可拖动胶囊，点按展开日待办与周待办。", 14, Ui.MUTED, false));
        Ui.gap(overlay, 13);
        overlay.addView(Ui.button(this, OverlayService.running ? "关闭悬浮待办" : "开启悬浮待办", true, () -> {
            if (OverlayService.running) {
                stopService(new Intent(this, OverlayService.class));
                main.postDelayed(this::render, 240);
            } else enableOverlay();
        }));
        Ui.gap(overlay, 5);
        CheckBox counts = new CheckBox(this);
        counts.setText("在胶囊显示未完成数量");
        counts.setTextColor(Ui.INK);
        counts.setChecked(store.prefs.getBoolean(OverlayService.SHOW_COUNTS, true));
        counts.setOnCheckedChangeListener((v, checked) -> store.prefs.edit().putBoolean(OverlayService.SHOW_COUNTS, checked).apply());
        overlay.addView(counts);
        overlay.addView(Ui.button(this, "重置胶囊位置", false, () -> {
            store.prefs.edit().remove("capsule_x").remove("capsule_y").apply();
            if (OverlayService.running) startService(new Intent(this, OverlayService.class).setAction(OverlayService.RESET));
            toast("已重置位置");
        }));
        content.addView(overlay);
        Ui.gap(content, 11);
        LinearLayout backup = Ui.card(this);
        backup.addView(Ui.label(this, "本地待办备份", 18, Ui.INK, true));
        Ui.gap(backup, 8);
        LinearLayout files = Ui.row(this);
        Ui.weight(files, Ui.button(this, "导出", false, () -> chooseBackup(true)));
        Ui.gap(files, 8);
        Ui.weight(files, Ui.button(this, "导入并合并", false, () -> chooseBackup(false)));
        backup.addView(files);
        content.addView(backup, Ui.MATCH, Ui.WRAP);
        Ui.gap(content, 11);
        LinearLayout privacy = Ui.card(this);
        privacy.addView(Ui.label(this, "隐私与数据", 18, Ui.INK, true));
        Ui.gap(privacy, 8);
        privacy.addView(Ui.button(this, "隐私政策", false, () -> PrivacyNotice.policy(this)), Ui.MATCH, Ui.WRAP);
        Ui.gap(privacy, 8);
        privacy.addView(Ui.button(this, "隐私选项", false, () -> PrivacyNotice.options(this, store)), Ui.MATCH, Ui.WRAP);
        Ui.gap(privacy, 8);
        privacy.addView(Ui.button(this, "清除本机内容", false, () -> new AlertDialog.Builder(this)
                .setTitle("清除本机内容")
                .setMessage("这会删除待办、剪贴板历史和已导入的课表。日历权限可用时，应用也会清理自己生成的日程。导出的文件可在所选位置另行删除。")
                .setNegativeButton("取消", null).setPositiveButton("清除", (d, w) -> {
                    store.clearLocalContent();
                    taskDrafts = clipboardFilter = null;
                    render();
                }).show()), Ui.MATCH, Ui.WRAP);
        Ui.gap(privacy, 8);
        privacy.addView(Ui.button(this, "使用许可", false, this::showUseTerms), Ui.MATCH, Ui.WRAP);
        content.addView(privacy, Ui.MATCH, Ui.WRAP);
        Ui.gap(content, 13);
        content.addView(Ui.label(this, "待办岛 · GitHub 版 1.3.20", 12, Ui.MUTED, false));
    }

    private void showUseTerms() {
        try (InputStream in = getAssets().open("use-terms.txt")) {
            String terms = new String(Courses.read(in, 40_000), java.nio.charset.StandardCharsets.UTF_8);
            LinearLayout form = Ui.column(this);
            form.addView(Ui.label(this, terms, 14, Ui.INK, false));
            new AlertDialog.Builder(this).setTitle("使用许可").setView(TaskDialogs.scroll(form))
                    .setPositiveButton("关闭", null).show();
        } catch (java.io.IOException e) {
            toast("暂时无法读取使用许可");
        }
    }


    private void settingsGroup(String title) {
        TextView label = Ui.label(this, title, 13, Ui.MUTED, true);
        Ui.padding(label, 3, 17, 3, 8);
        content.addView(label, Ui.MATCH, Ui.WRAP);
    }

    private void addLockSummarySettings() {
        LinearLayout card = Ui.card(this);
        android.widget.Switch lock = new android.widget.Switch(this);
        lock.setText("锁屏待办摘要");
        lock.setTextSize(17);
        lock.setMinHeight(Ui.dp(this, 44));
        lock.setChecked(store.prefs.getBoolean(TaskRefresh.LOCK_ENABLED, false));
        card.addView(lock);
        CheckBox names = new CheckBox(this);
        names.setText("在展开的锁屏通知中显示待办标题");
        names.setChecked(store.prefs.getBoolean(TaskRefresh.LOCK_TITLES, false));
        names.setEnabled(lock.isChecked());
        names.setOnCheckedChangeListener((v, checked) -> {
            store.prefs.edit().putBoolean(TaskRefresh.LOCK_TITLES, checked).apply();
            TaskRefresh.request(this);
        });
        card.addView(names);
        lock.setOnCheckedChangeListener((v, checked) -> {
            names.setEnabled(checked);
            store.prefs.edit().putBoolean(TaskRefresh.LOCK_ENABLED, checked).apply();
            TaskRefresh.request(this);
            if (checked && !TaskRefresh.notificationsAllowed(this)) enableTaskNotifications();
        });
        card.addView(Ui.button(this, "系统通知设置", false, this::notificationSettings));
        content.addView(card, Ui.MATCH, Ui.WRAP);
    }

    private void chooseBackup(boolean export) {
        Intent pick = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(export ? "application/json" : "*/*");
        if (export) pick.putExtra(Intent.EXTRA_TITLE, "待办岛备份-" + LocalDate.now() + ".json");
        try { startActivityForResult(pick, export ? BACKUP_EXPORT : BACKUP_RESTORE); }
        catch (android.content.ActivityNotFoundException e) { toast("手机没有提供文件选择器"); }
    }

    private void backupFile(Uri uri, boolean export) {
        try {
            if (export) {
                try (java.io.OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                    if (output == null) throw new java.io.IOException();
                    output.write(store.backup().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                main.post(() -> toast("待办备份已保存"));
            } else {
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new java.io.IOException();
                    String json = new String(Courses.read(input, 8_000_000), java.nio.charset.StandardCharsets.UTF_8);
                    int added = store.restore(json);
                    main.post(() -> toast(added == 0 ? "备份中的待办已存在" : "已导入 " + added + " 项待办"));
                }
            }
        } catch (Exception e) { main.post(() -> toast(export ? "无法写入备份文件" : "无法读取有效的待办岛备份")); }
    }

    void requestCalendarPermissions() {
        requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, AGENDA_PERMISSION);
    }

    void enableTaskNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, TASK_NOTIFICATIONS);
        } else notificationSettings();
    }

    void allowExactReminders() {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.fromParts("package", getPackageName(), null)));
        } catch (android.content.ActivityNotFoundException e) {
            toast("请在系统设置中允许待办岛使用闹钟和提醒");
        }
    }

    private void notificationSettings() {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        try { startActivity(intent); }
        catch (android.content.ActivityNotFoundException e) { toast("请在手机设置中开启待办岛的通知"); }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == AGENDA_PERMISSION && agendaSettings != null) {
            if (DailyAgenda.permitted(this)) agendaSettings.configure();
            else toast("授权日历读写后可以开启同步");
        }
        if (request == TASK_NOTIFICATIONS) TaskRefresh.request(this);
    }

    private void enableOverlay() {
        if (Settings.canDrawOverlays(this)) { startOverlay(); return; }
        try {
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())), OVERLAY_PERMISSION);
        } catch (android.content.ActivityNotFoundException e) {
            toast("系统没有提供悬浮窗权限入口");
        }
    }

    private void startOverlay() {
        startForegroundService(new Intent(this, OverlayService.class));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && !store.prefs.getBoolean("notification_prompted", false)) {
            store.prefs.edit().putBoolean("notification_prompted", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 14);
        }
        main.postDelayed(() -> { if (visible && (page == 0 || page == 3)) render(); }, 360);
    }

    void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }
}
