package com.todoisland.mobile;

import android.icu.util.Calendar;
import android.icu.util.ChineseCalendar;
import android.icu.util.TimeZone;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;

final class Almanac {
    private static final String[] WEEK = {"一", "二", "三", "四", "五", "六", "日"};
    private static final String[] MONTH = {"正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊"};
    private static final String[] DAYS = {
        "初一","初二","初三","初四","初五","初六","初七","初八","初九","初十",
        "十一","十二","十三","十四","十五","十六","十七","十八","十九","二十",
        "廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十"
    };
    private static final String[] TERMS = {
        "小寒","大寒","立春","雨水","惊蛰","春分","清明","谷雨","立夏","小满","芒种","夏至",
        "小暑","大暑","立秋","处暑","白露","秋分","寒露","霜降","立冬","小雪","大雪","冬至"
    };
    private static final double[] TERM_C = {
        5.4055,20.12,3.87,18.73,5.63,20.646,4.81,20.1,5.52,21.04,5.678,21.37,
        7.108,22.83,7.5,23.13,7.646,23.042,8.318,23.438,7.438,22.36,7.18,21.94
    };

    static String week(LocalDate d) { return "周" + WEEK[d.getDayOfWeek().getValue() - 1]; }
    static String display(LocalDate d) { return d.getMonthValue() + "月" + d.getDayOfMonth() + "日"; }

    private static ChineseCalendar lunar(LocalDate date) {
        String zone = "Asia/Shanghai";
        ChineseCalendar lunar = new ChineseCalendar(TimeZone.getTimeZone(zone), Locale.CHINA);
        lunar.setTimeInMillis(date.atTime(12, 0).atZone(ZoneId.of(zone)).toInstant().toEpochMilli());
        return lunar;
    }

    static String lunarText(LocalDate date) {
        ChineseCalendar lunar = lunar(date);
        return "农历" + (lunar.get(Calendar.IS_LEAP_MONTH) == 1 ? "闰" : "")
                + MONTH[lunar.get(Calendar.MONTH)] + "月" + DAYS[lunar.get(Calendar.DAY_OF_MONTH) - 1];
    }

    static String zodiac(LocalDate date) {
        int cycle = lunar(date).get(Calendar.YEAR) - 1;
        int year = date.getYear() - (date.getMonthValue() <= 2 && lunar(date).get(Calendar.MONTH) >= 10 ? 1 : 0);
        return year + " " + "甲乙丙丁戊己庚辛壬癸".charAt(cycle % 10)
                + "子丑寅卯辰巳午未申酉戌亥".charAt(cycle % 12)
                + "鼠牛虎兔龙蛇马羊猴鸡狗猪".charAt(cycle % 12) + "年";
    }

    private static String festival(LocalDate d) {
        switch (d.getMonthValue() * 100 + d.getDayOfMonth()) {
            case 101: return "元旦";
            case 214: return "情人节";
            case 308: return "妇女节";
            case 312: return "植树节";
            case 401: return "愚人节";
            case 501: return "劳动节";
            case 504: return "青年节";
            case 601: return "儿童节";
            case 701: return "建党节";
            case 801: return "建军节";
            case 910: return "教师节";
            case 1001: return "国庆节";
            case 1224: return "平安夜";
            case 1225: return "圣诞节";
            default: break;
        }
        ChineseCalendar c = lunar(d);
        if (c.get(Calendar.IS_LEAP_MONTH) == 1) return "";
        int month = c.get(Calendar.MONTH) + 1;
        switch (month * 100 + c.get(Calendar.DAY_OF_MONTH)) {
            case 101: return "春节";
            case 115: return "元宵节";
            case 202: return "龙抬头";
            case 505: return "端午节";
            case 707: return "七夕节";
            case 715: return "中元节";
            case 815: return "中秋节";
            case 909: return "重阳节";
            case 1208: return "腊八节";
            case 1223: return "小年";
            default: break;
        }
        if (month == 12) {
            ChineseCalendar tomorrow = lunar(d.plusDays(1));
            if (tomorrow.get(Calendar.MONTH) == 0 && tomorrow.get(Calendar.DAY_OF_MONTH) == 1) return "除夕";
        }
        return "";
    }

    private static String term(LocalDate d) {
        if (d.getYear() < 2000 || d.getYear() > 2099) return "";
        int year = d.getYear() % 100;
        int start = (d.getMonthValue() - 1) * 2;
        for (int i = start; i < start + 2; i++) {
            int leapCorrection = i < 4 ? (year - 1) / 4 : year / 4;
            int day = (int)(year * .2422 + TERM_C[i]) - leapCorrection;
            if (i == 21 && d.getYear() == 2026) day = 22;
            if (day == d.getDayOfMonth()) return TERMS[i];
        }
        return "";
    }

    static String event(LocalDate d) {
        String fest = festival(d), solar = term(d);
        if (fest.isEmpty()) return solar;
        return solar.isEmpty() ? fest : fest + " · " + solar;
    }

    static String next(LocalDate today) {
        for (int i = 1; i <= 90; i++) {
            String event = event(today.plusDays(i));
            if (!event.isEmpty()) return "距 " + event + " 还有 " + i + " 天";
        }
        return "";
    }
}
