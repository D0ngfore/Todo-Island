package com.todoisland.mobile;

enum TaskWidgetAppearance {
    SOFT(3, "轻雾玻璃", "壁纸颜色透进来，浅色字适合深色或渐变壁纸。",
            R.drawable.widget_glass_soft, 0xfff9fcff, 0xffe1edf6, 0xffd0ebff, 0x55f0f7ff, 0x60f0f7ff),
    CLEAR(4, "清透玻璃", "透底最明显，细亮边适合颜色均匀的深色壁纸。",
            R.drawable.widget_glass_clear, 0xfffbfdff, 0xffedf4fa, 0xffd9f1ff, 0x55f5fbff, 0x62f5fbff),
    MILK(5, "奶白磨砂", "乳白半透底配深色字，适合明亮或花纹较多的壁纸。",
            R.drawable.widget_glass_milk, 0xff182831, 0xff354650, 0xff214f72, 0x66213745, 0x70213745),
    ORIGINAL_DARK(1, "原版深雾", "沿用上一版的深蓝灰卡片。",
            R.drawable.widget_frost_dark, 0xfff5f8ff, 0xffc7d3e2, 0xffbcd8ff, 0xffc8d8ee, 0xff536582),
    ORIGINAL_LIGHT(0, "原版浅雾", "沿用上一版的浅蓝白卡片。",
            R.drawable.widget_frost_light, Ui.INK, Ui.MUTED, Ui.BLUE, 0xffc8d8ee, 0xff536582),
    ORIGINAL_PAPER(2, "实底暖白", "暖白实底，适合纹理密集、明暗变化大的壁纸。",
            R.drawable.widget_task_paper, Ui.INK, Ui.MUTED, Ui.BLUE, 0xffc8d8ee, 0xff536582);

    final int id, background, ink, muted, accent, listSeparator, countSeparator;
    final String title, description;

    TaskWidgetAppearance(int id, String title, String description, int background, int ink, int muted,
                         int accent, int listSeparator, int countSeparator) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.background = background;
        this.ink = ink;
        this.muted = muted;
        this.accent = accent;
        this.listSeparator = listSeparator;
        this.countSeparator = countSeparator;
    }

    static TaskWidgetAppearance saved(int id) {
        for (TaskWidgetAppearance style : values()) if (style.id == id) return style;
        return SOFT;
    }
}
