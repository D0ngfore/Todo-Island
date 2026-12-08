package com.todoisland.mobile;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Locale;

final class CardDrawing {
    static final int INK = 0xff182f52, MUTED = 0xff4f6686, BLUE = 0xff235ce2;
    static final int PALE = 0xffe2ebfc, LINE = 0xffc7d7ef, RED = 0xffa64234;
    private static final int WHITE = 0xffFFFFFF;
    private static final Typeface NORMAL = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private final Canvas canvas;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float w, h;

    private CardDrawing(Canvas c, float width, float height) {
        canvas = c;
        w = width;
        h = height;
    }

    static Bitmap widget(Context c, int type, int dpWidth, int dpHeight, LocalDate today) {
        float scale = Math.min(2f, c.getResources().getDisplayMetrics().density);
        float w = Math.max(120, Math.min(520, dpWidth));
        float h = Math.max(86, Math.min(370, dpHeight));
        Bitmap bitmap = Bitmap.createBitmap(Math.round(w * scale), Math.round(h * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        CardDrawing art = new CardDrawing(canvas, w, h);
        if (type == 0) art.date(today);
        if (type == 1) art.calendar(today, YearMonth.from(today), today);
        if (type == 2) art.system(c, SystemSample.recentCpu());
        return bitmap;
    }

    static void draw(Canvas c, Context context, int type, float w, float h, LocalDate today, YearMonth month, LocalDate selected) {
        CardDrawing art = new CardDrawing(c, w, h);
        switch (type) {
            case 0: art.date(today); break;
            case 1: art.calendar(today, month, selected); break;
            case 2: art.system(context, SystemSample.recentCpu()); break;
            default: break;
        }
    }

    private void text(String text, float x, float baseline, float size, int color, boolean bold, Paint.Align align) {
        paint.setTextSize(size);
        paint.setColor(color);
        paint.setTypeface(bold ? BOLD : NORMAL);
        paint.setTextAlign(align);
        canvas.drawText(text, x, baseline, paint);
    }

    private void left(String t, float x, float y, float size, int color, boolean bold) {
        text(t, x, y, size, color, bold, Paint.Align.LEFT);
    }

    private void right(String t, float x, float y, float size, int color, boolean bold) {
        text(t, x, y, size, color, bold, Paint.Align.RIGHT);
    }

    private void center(String t, float x, float y, float size, int color, boolean bold) {
        text(t, x, y, size, color, bold, Paint.Align.CENTER);
    }

    private void round(float l, float t, float r, float b, float radius, int color) {
        paint.setColor(color);
        canvas.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    private void date(LocalDate d) {
        boolean compact = h < 135;
        float pad = 14;
        left(Almanac.week(d) + " " + d.getMonthValue() + "月", pad, 24, w < 175 ? 12 : 15, INK, true);
        if (w >= 235) {
            right(Almanac.lunarText(d), w - pad, 24, 13, INK, true);
            right(Almanac.zodiac(d), w - pad, 43, 11, MUTED, false);
        } else {
            right(Almanac.lunarText(d).replace("农历", ""), w - pad, 24, 11, MUTED, false);
            if (w >= 155) right(Almanac.zodiac(d), w - pad, 43, 10, MUTED, false);
        }
        float boxTop = h - (compact ? 30 : 53);
        float numberSize = Math.min(76, Math.max(26, (boxTop - 24) * .92f));
        left(Integer.toString(d.getDayOfMonth()), pad, boxTop - 2, numberSize, INK, true);
        String event = Almanac.event(d);
        round(pad - 2, boxTop + 2, w - pad + 2, h - 8, 11, PALE);
        if (!compact) left(event.isEmpty() ? "今日无节日" : event, pad + 6, boxTop + 20, 13, BLUE, true);
        String next = Almanac.next(d);
        String line = !compact && next.isEmpty() ? "" : compact && !event.isEmpty() ? event : next;
        left(line, pad + 6, h - 13, w < 155 ? 10 : 11, MUTED, false);
    }

    private void calendar(LocalDate today, YearMonth month, LocalDate selected) {
        left(month.getYear() + "年" + month.getMonthValue() + "月", 14, 23, w >= 200 ? 16 : 13, INK, true);
        if (month.equals(YearMonth.from(today))) right("今天 " + today.getDayOfMonth(), w - 14, 23, 11, MUTED, false);
        float col = (w - 22) / 7, first = 11 + col / 2;
        float row = (h - 66) / 6;
        for (int i = 0; i < 7; i++) center("一二三四五六日".substring(i, i + 1), first + col * i, 42, 10, MUTED, true);
        int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
        for (int d = 1; d <= month.lengthOfMonth(); d++) {
            int cell = offset + d - 1;
            float x = first + cell % 7 * col, y = 47 + (cell / 7 + .5f) * row;
            boolean active = month.atDay(d).equals(selected), weekend = cell % 7 >= 5;
            if (active) round(x - col * .43f, y - row * .44f, x + col * .43f, y + row * .44f, row / 2, BLUE);
            float size = Math.min(15, row * .69f);
            center(Integer.toString(d), x, y + size * .34f, size, active ? WHITE : weekend ? RED : INK, active);
            if (!Almanac.event(month.atDay(d)).isEmpty()) {
                paint.setColor(active ? WHITE : BLUE);
                canvas.drawCircle(x + col * .25f, y + row * .33f, 1.4f, paint);
            }
        }
        String event = Almanac.event(selected);
        String lunar = Almanac.lunarText(selected);
        center(event.isEmpty() ? lunar + " · " + Almanac.week(selected) : lunar + " · " + event,
                w / 2, h - 7, w >= 200 ? 11 : 9, MUTED, false);
    }

    private void ring(float x, float y, float r, int progress) {
        RectF bounds = new RectF(x - r, y - r, x + r, y + r);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(4, r * .19f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(LINE);
        canvas.drawOval(bounds, paint);
        if (progress > 0) {
            paint.setColor(BLUE);
            canvas.drawArc(bounds, -90, progress * 3.6f, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        center(progress < 0 ? "—" : progress + "%", x, y + r * .18f, Math.min(23, r * .57f), INK, true);
    }

    private void system(Context c, int cpu) {
        ActivityManager.MemoryInfo memory = SystemSample.memory(c);
        int pct = memory.totalMem == 0 ? 0 : (int)Math.round(100d * (memory.totalMem - memory.availMem) / memory.totalMem);
        left("系统", 14, 24, 16, INK, true);
        right(cpu < 0 ? "点按查看实时数据" : "应用 CPU · 设备内存", w - 14, 23, 11, MUTED, false);
        float r = Math.min(Math.min(w * .156f, 42), (h - 57) * .42f);
        float y = (h + 1) / 2;
        ring(w * .27f, y, r, cpu);
        ring(w * .73f, y, r, pct);
        center("应用 CPU", w * .27f, h - 12, 11, MUTED, false);
        center(SystemSample.memoryLabel(memory), w * .73f, h - 12, 11, MUTED, false);
    }

    static String accessible(Context context, int type, LocalDate today) {
        switch (type) {
            case 0: return Almanac.display(today) + " " + Almanac.week(today) + " " + Almanac.lunarText(today)
                    + " " + Almanac.event(today) + " " + Almanac.next(today);
            case 1: return "月历 " + today.getMonthValue() + "月。点按打开日历";
            case 2: return "设备内存 " + SystemSample.memoryLabel(SystemSample.memory(context)) + "。点按查看实时设备信息";
            default: return "";
        }
    }
}
