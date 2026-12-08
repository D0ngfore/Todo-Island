package com.todoisland.mobile;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class QuickTaskText {
    private static final String DIGITS = "0-9０-９零〇一二两三四五六七八九十";
    private static final String ARABIC = "0-9０-９";
    private static final String NUMBER = "[" + DIGITS + "]{1,4}";
    private static final String RANGE_SEPARATOR = "[-－–—~～至到]";
    private static final String WEEK_PREFIX = "(下(?:个)?|本|这(?:个)?)?";
    private static final String WEEK = WEEK_PREFIX + "(?:周|星期|礼拜)\\s*([一二三四五六日天1-7１-７])";
    private static final String WEEKEND = WEEK_PREFIX + "(?:周末|星期末|礼拜末)";
    private static final String DATE = "今天|今日|今早|今晚|明天|明日|明早|明晚|大后天|后天";
    private static final String PERIOD_NAME = "凌晨|清晨|早晨|早上|上午|中午|下午|傍晚|晚上|夜里";
    private static final String REMIND = "(?:提醒(?:我(?:一下)?|一下(?:我)?)?|叫我|通知我)";
    private static final Pattern URGENT_START = Pattern.compile("^紧急(?:事项)?[\\s,，、:：]+");
    private static final Pattern URGENT_END = Pattern.compile("(?:[\\s,，、;；]+紧急(?:事项)?|[（(]紧急(?:事项)?[）)])\\s*[。！!]?$");
    private static final Pattern RELATIVE = Pattern.compile("^(半(?:个)?小时后|(" + NUMBER + ")\\s*(?:个)?(分钟|小时)后)");
    private static final Pattern ISO = Pattern.compile("^([" + ARABIC + "]{4})[-/.．](" + NUMBER + ")[-/.．](" + NUMBER + ")(?![" + DIGITS + ".．])");
    private static final Pattern DOT_DATE = Pattern.compile("^([" + ARABIC + "]{1,2})[.．]([" + ARABIC
            + "]{1,2})(?![" + ARABIC + ".．a-zA-Z]|\\s*(?:元|倍|升|毫升|克|千克|公斤|斤|米|厘米|毫米|公里|%|％))");
    private static final Pattern MONTH_DAY = Pattern.compile("^(?:(" + NUMBER + ")年)?(" + NUMBER + ")月(" + NUMBER + ")[日号]");
    private static final Pattern WEEKDAY = Pattern.compile("^" + WEEK);
    private static final Pattern END_OF_WEEK = Pattern.compile("^" + WEEKEND);
    private static final Pattern LESSON = Pattern.compile("(?:第\\s*)?" + NUMBER
            + "\\s*(?:" + RANGE_SEPARATOR + "\\s*" + NUMBER + "\\s*)?节(?!奏|目|省|约|假)");
    private static final Pattern DAY = Pattern.compile("^(?:" + DATE + ")");
    private static final Pattern PERIOD = Pattern.compile("^(?:" + PERIOD_NAME + ")");
    private static final Pattern CLOCK_PREFIX = Pattern.compile("^" + NUMBER + "\\s*[:：](?=[0-9０-９])");
    private static final Pattern CLOCK = Pattern.compile("^(" + NUMBER + ")\\s*(?:[:：]\\s*([0-9０-９]{2})(?![0-9０-９])"
            + "|(?:点钟?|时)\\s*(?:(半|一刻|三刻)|(" + NUMBER + ")(?:分|(?![" + DIGITS + ":：]))?)?)");
    private static final Pattern BARE_HOUR = Pattern.compile("^(" + NUMBER + ")");
    private static final Pattern RANGE = Pattern.compile("\\s*" + RANGE_SEPARATOR + "\\s*");
    private static final Pattern BEFORE = Pattern.compile("\\s*(?:之前|前)(?!后|往|面|方)");
    private static final Pattern DOT_CLOCK = Pattern.compile("^([" + ARABIC + "]{1,2})\\s*[.．]\\s*([" + ARABIC
            + "]{2})(?=" + BEFORE.pattern() + ")");
    private static final Pattern LEADING = Pattern.compile("^(?:请(?:帮我)?|麻烦(?:你)?|帮我)?\\s*(?:" + REMIND + ")?");
    private static final Pattern GROUP_MENTION = Pattern.compile("^[@＠](?:所有人|全体成员|全体)[\\s\\p{Z}\\p{Cf}、，,：:]*");
    private static final Pattern SEPARATOR = Pattern.compile("^[\\s\\p{Z}\\p{Cf}、，,。；;：:]+");
    private static final Pattern TRAILING = Pattern.compile("[\\s\\p{Z}\\p{Cf}、，,。；;：:！!]+$");
    private static final Pattern REMIND_START = Pattern.compile("^(?:的?时候)?(?:请(?:帮我)?|帮我)?\\s*" + REMIND);
    private static final Pattern REMIND_END = Pattern.compile("^(?:" + REMIND + ")?[\\s　。！!，,；;]*$");
    private static final Pattern TIME_START = Pattern.compile(DATE + "|" + WEEKEND + "|" + WEEK + "|" + PERIOD_NAME
            + "|半(?:个)?小时后|(?<![a-zA-Z" + ARABIC + ".．])" + NUMBER
            + "(?=\\s*(?:[:：点时年月/.．]|" + RANGE_SEPARATOR + "|(?:个)?(?:分钟|小时)后))");
    private static final Pattern CLAUSES = Pattern.compile("[，,；;\\r\\n]+");
    private static final DateTimeFormatter REMINDER_LABEL = DateTimeFormatter.ofPattern("M月d日 E HH:mm", Locale.CHINA);
    private static final DateTimeFormatter CLOCK_LABEL = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);

    enum DefaultTime {
        DATE("", 6, 30), EARLY("早上", 6, 30), MORNING("上午", 9, 0), NOON("中午", 12, 0),
        AFTERNOON("下午", 13, 0), DUSK("傍晚", 18, 0), EVENING("晚上", 20, 0), NIGHT("夜里", 22, 0),
        BEFORE_DAWN("凌晨", 2, 0), DAWN("清晨", 7, 0);

        final String period;
        final int minutes;

        DefaultTime(String period, int hour, int minute) {
            this.period = period;
            this.minutes = hour * 60 + minute;
        }

        static DefaultTime forPeriod(String period) {
            if ("早晨".equals(period)) return EARLY;
            for (DefaultTime time : values()) if (time.period.equals(period)) return time;
            return DATE;
        }
    }

    final List<Entry> entries;
    final boolean urgent, invalid;

    private QuickTaskText(List<Entry> entries, boolean urgent, boolean invalid) {
        this.entries = entries;
        this.urgent = urgent;
        this.invalid = invalid;
    }

    static QuickTaskText plain(String source) {
        return new QuickTaskText(Collections.singletonList(new Entry(source.trim(), null, null, false, false, 0)), false, false);
    }

    boolean hasReminder() { return entries.get(0).reminder != null; }
    boolean recognized() { return hasReminder() || urgent || invalid; }
    boolean multiple() { return entries.size() > 1; }

    QuickTaskText withReminder(ZonedDateTime reminder) {
        Entry entry = entries.get(0);
        return new QuickTaskText(Collections.singletonList(new Entry(entry.title, reminder, null, false, false,
                entry.durationMinutes)), urgent, false);
    }

    boolean hasSchedulableReminder(ZonedDateTime now) {
        return entries.stream().anyMatch(entry -> entry.canSchedule(entry.reminder, now) || entry.canSchedule(entry.secondReminder, now));
    }

    String reminderPreview(boolean showTitle, ZonedDateTime now) {
        StringBuilder preview = new StringBuilder();
        for (Entry entry : entries) {
            if (preview.length() > 0) preview.append("\n\n");
            if (showTitle) preview.append(entry.title).append('\n');
            preview.append(entry.reminderLabel(now));
        }
        return preview.toString();
    }

    static QuickTaskText parse(String source, ZonedDateTime now) {
        return parse(source, now, time -> time.minutes);
    }

    static QuickTaskText parse(String source, ZonedDateTime now, ToIntFunction<DefaultTime> defaultMinutes) {
        QuickTaskText raw = plain(source);
        String original = raw.entries.get(0).title;
        String title = URGENT_START.matcher(original).replaceFirst("");
        title = URGENT_END.matcher(title).replaceFirst("").trim();
        boolean urgent = !title.equals(original);
        if (title.isEmpty()) return raw;

        String notice = GROUP_MENTION.matcher(title).replaceFirst("");
        try {
            List<Entry> combined = combineClauses(notice, now, defaultMinutes);
            if (!combined.isEmpty()) return new QuickTaskText(combined, urgent, false);
            Hit hit = findTime(notice, now, null, defaultMinutes);
            if (hit != null && hit.hasContent()) {
                return new QuickTaskText(Collections.singletonList(hit.entry("")), urgent, false);
            }
        } catch (DateTimeException | NumberFormatException invalid) {
            return new QuickTaskText(raw.entries, false, true);
        }
        return new QuickTaskText(Collections.singletonList(new Entry(title, null, null, false, false, 0)), urgent, false);
    }

    private static List<Entry> combineClauses(String text, ZonedDateTime now, ToIntFunction<DefaultTime> defaultMinutes) {
        String[] parts = CLAUSES.split(text);
        if (parts.length < 2) return Collections.emptyList();
        List<Hit> hits = new ArrayList<>();
        String clause = "";
        String leadingText = "";
        String sharedBody = "";
        LocalDate week = null;
        for (String part : parts) {
            String segment = GROUP_MENTION.matcher(part.trim()).replaceFirst("");
            Hit hit = findTime(segment, now, week, defaultMinutes);
            if (hit != null && (hit.schedule.hasDate || hit.schedule.deadline || hit.schedule.durationMinutes > 0)) {
                clause = segment;
                hits.add(hit);
                Matcher expressedWeek = WEEKDAY.matcher(hit.time);
                if (expressedWeek.lookingAt() && expressedWeek.group(1) != null) {
                    week = monday(now, expressedWeek.group(1));
                }
            } else if (!hits.isEmpty()) {
                clause += "，" + segment;
                hits.set(hits.size() - 1, findTime(clause, now, week, defaultMinutes));
            } else if (!segment.isEmpty()) {
                leadingText += (leadingText.isEmpty() ? "" : "，") + segment;
            }
        }
        if (hits.size() < 2) return Collections.emptyList();
        for (Hit hit : hits) {
            if (!hit.body.isEmpty()) sharedBody = hit.body;
            else if (sharedBody.isEmpty() && hit.hasContent()) {
                sharedBody = " " + TRAILING.matcher(hit.prefix).replaceFirst("");
            }
        }
        if (sharedBody.isEmpty() && !leadingText.isEmpty()) sharedBody = "，" + leadingText;
        if (sharedBody.isEmpty()) return Collections.emptyList();
        List<Entry> entries = new ArrayList<>();
        for (Hit hit : hits) {
            Entry entry = hit.entry(sharedBody);
            if (entry.title.length() > 400) return Collections.emptyList();
            entries.add(entry);
        }
        return entries;
    }

    private static Hit findTime(String text, ZonedDateTime now, LocalDate week, ToIntFunction<DefaultTime> defaultMinutes) {
        Matcher lead = LEADING.matcher(text);
        lead.lookingAt();
        int start = skipSeparators(text, lead.end());
        Schedule first = schedule(text.substring(start), now, week, defaultMinutes);
        if (first != null) return new Hit(text, "", start, first);

        Matcher candidates = TIME_START.matcher(text);
        while (candidates.find()) {
            int at = candidates.start();
            if (at <= start) continue;
            String before = text.substring(start, at);
            String tail = text.substring(at);
            Schedule found;
            try { found = schedule(tail, now, week, defaultMinutes); }
            catch (DateTimeException | NumberFormatException ex) {
                if (tail.contains("提醒")) throw ex;
                continue;
            }
            if (found == null) continue;
            String after = tail.substring(found.end);
            if (!found.hasDate && !found.deadline && found.durationMinutes == 0
                    && !PERIOD.matcher(tail).lookingAt() && !REMIND_END.matcher(after).matches()
                    && !REMIND_START.matcher(stripStart(after)).lookingAt()) continue;
            return new Hit(text, before, at, found);
        }
        return null;
    }

    static final class Entry {
        final String title;
        final ZonedDateTime reminder, secondReminder;
        final boolean defaultTime, deadline;
        final int durationMinutes;

        Entry(String title, ZonedDateTime reminder, ZonedDateTime secondReminder, boolean defaultTime, boolean deadline,
              int durationMinutes) {
            this.title = title;
            this.reminder = reminder;
            this.secondReminder = secondReminder;
            this.defaultTime = defaultTime;
            this.deadline = deadline;
            this.durationMinutes = durationMinutes;
        }

        boolean canSchedule(ZonedDateTime time, ZonedDateTime now) {
            return time != null && (time.isAfter(now) || deadline && time.plusHours(1).isAfter(now));
        }

        long reminderMillis(ZonedDateTime time, ZonedDateTime now) {
            return canSchedule(time, now) ? time.toInstant().toEpochMilli() : 0;
        }

        String reminderLabel(ZonedDateTime now) {
            if (reminder == null) return "无提醒";
            return formatReminder(reminder, now)
                    + (secondReminder == null ? "" : "、" + formatReminder(secondReminder, now))
                    + (deadline ? "（提前 1 小时）" : defaultTime ? "（默认时间）" : "");
        }

        private String formatReminder(ZonedDateTime time, ZonedDateTime now) {
            if (durationMinutes > 0) {
                ZonedDateTime finish = time.plusMinutes(durationMinutes);
                String range = time.format(REMINDER_LABEL) + "–" + finish.format(
                        finish.toLocalDate().equals(time.toLocalDate()) ? CLOCK_LABEL : REMINDER_LABEL);
                return range + (time.isAfter(now) ? " 开始时提醒" : " 已过");
            }
            String status = time.isAfter(now) ? " 提醒" : canSchedule(time, now) ? " 已过，将立即提醒" : " 已过";
            return time.format(REMINDER_LABEL) + status;
        }
    }

    private static final class Hit {
        final String prefix, time, body;
        final Schedule schedule;

        Hit(String text, String prefix, int start, Schedule schedule) {
            this.prefix = prefix;
            this.schedule = schedule;
            int end = start + schedule.end;
            time = text.substring(start, end);
            String after = text.substring(end);
            String stripped = stripStart(after);
            Matcher cue = REMIND_START.matcher(stripped);
            if (cue.lookingAt()) body = stripStart(stripped.substring(cue.end()));
            else body = stripped.isEmpty() ? "" : after;
        }

        boolean hasContent() {
            return !TRAILING.matcher(prefix).replaceFirst("").isEmpty() || !body.isEmpty();
        }

        Entry entry(String sharedBody) {
            return new Entry((prefix + time + (hasContent() ? body : sharedBody)).trim(),
                    schedule.reminder, schedule.secondReminder, schedule.defaultTime, schedule.deadline,
                    schedule.durationMinutes);
        }
    }

    private static String stripStart(String value) {
        return SEPARATOR.matcher(value).replaceFirst("").trim();
    }

    private static Schedule schedule(String text, ZonedDateTime now, LocalDate weekContext, ToIntFunction<DefaultTime> defaultMinutes) {
        Matcher relative = RELATIVE.matcher(text);
        if (relative.find()) {
            int minutes = relative.group(2) == null ? 30 : number(relative.group(2)) * ("小时".equals(relative.group(3)) ? 60 : 1);
            if (minutes <= 0) throw new DateTimeException("Invalid relative time");
            return new Schedule(now.plusMinutes(minutes), null, relative.end(), false, false, false, 0);
        }

        LocalDate today = now.toLocalDate(), day = today;
        int dayEnd = 0;
        String period = "";
        boolean floatingWeekday = false;
        Matcher iso = ISO.matcher(text), dotted = DOT_DATE.matcher(text), monthDay = MONTH_DAY.matcher(text);
        Matcher weekday = WEEKDAY.matcher(text), weekend = END_OF_WEEK.matcher(text), date = DAY.matcher(text);
        boolean twice = false;
        if (iso.find()) {
            day = LocalDate.of(number(iso.group(1)), number(iso.group(2)), number(iso.group(3)));
            dayEnd = iso.end();
        } else if (monthDay.find()) {
            int month = number(monthDay.group(2)), dayOfMonth = number(monthDay.group(3));
            day = monthDay.group(1) == null ? nextDate(today, month, dayOfMonth)
                    : LocalDate.of(number(monthDay.group(1)), month, dayOfMonth);
            dayEnd = monthDay.end();
        } else if (!DOT_CLOCK.matcher(text).lookingAt() && dotted.find()) {
            day = nextDate(today, number(dotted.group(1)), number(dotted.group(2)));
            dayEnd = dotted.end();
        } else if (weekend.find()) {
            String week = weekend.group(1);
            day = (week == null && weekContext != null ? weekContext : monday(now, week)).plusDays(5);
            dayEnd = weekend.end();
            twice = true;
        } else if (weekday.find()) {
            String value = weekday.group(2), week = weekday.group(1);
            DayOfWeek target = DayOfWeek.of(value.equals("日") || value.equals("天") ? 7 : number(value));
            floatingWeekday = week == null && weekContext == null;
            if (floatingWeekday) day = today.with(TemporalAdjusters.nextOrSame(target));
            else day = (week == null ? weekContext : monday(now, week)).plusDays(target.getValue() - 1);
            dayEnd = weekday.end();
        } else if (date.find()) {
            String value = date.group();
            if (value.startsWith("明")) day = today.plusDays(1);
            else if (value.equals("后天")) day = today.plusDays(2);
            else if (value.equals("大后天")) day = today.plusDays(3);
            if (value.endsWith("早")) period = "早上";
            if (value.endsWith("晚")) period = "晚上";
            dayEnd = date.end();
        }

        int end = dayEnd;
        int start = skipSeparators(text, end);
        Matcher marker = PERIOD.matcher(text).region(start, text.length());
        if (marker.lookingAt()) {
            period = marker.group();
            end = marker.end();
            start = skipSeparators(text, end);
        }
        Clock clock = readClock(text, start);
        if (clock == null && CLOCK_PREFIX.matcher(text).region(start, text.length()).lookingAt()) {
            throw new DateTimeException("Invalid clock");
        }
        Clock first = clock;
        if (first == null) {
            Matcher sharedHour = BARE_HOUR.matcher(text).region(start, text.length());
            if (sharedHour.lookingAt()) first = new Clock(number(sharedHour.group(1)), 0, sharedHour.end());
        }
        Clock last = null;
        String endPeriod = period;
        if (first != null) {
            Matcher range = RANGE.matcher(text).region(first.end, text.length());
            if (range.lookingAt()) {
                int finish = range.end();
                Matcher periodAtEnd = PERIOD.matcher(text).region(finish, text.length());
                if (periodAtEnd.lookingAt()) {
                    endPeriod = periodAtEnd.group();
                    finish = skipSeparators(text, periodAtEnd.end());
                }
                last = readClock(text, finish);
                if (last != null) clock = first;
                else if (CLOCK_PREFIX.matcher(text).region(finish, text.length()).lookingAt()) {
                    throw new DateTimeException("Invalid range end");
                }
            }
        }
        if (clock == null && dayEnd == 0 && period.isEmpty()) return null;
        if (last != null) end = last.end;
        else if (clock != null) end = clock.end;
        else if (dayEnd > 0) {
            Matcher lesson = LESSON.matcher(text).region(start, text.length());
            if (lesson.lookingAt()) end = lesson.end();
        }
        Matcher before = BEFORE.matcher(text).region(end, text.length());
        boolean deadline = clock != null && last == null && before.lookingAt();
        if (deadline) end = before.end();
        ZoneId zone = now.getZone();
        LocalTime defaultClock = clock == null
                ? LocalTime.ofSecondOfDay(defaultMinutes.applyAsInt(DefaultTime.forPeriod(period)) * 60L) : null;
        ZonedDateTime due = atTime(day, clock, period, zone, defaultClock);
        if (!due.isAfter(now)) {
            if (floatingWeekday || dayEnd == 0 && period.isEmpty()) {
                day = day.plusDays(floatingWeekday ? 7 : 1);
                due = atTime(day, clock, period, zone, defaultClock);
            }
        }
        ZonedDateTime second = twice ? atTime(day.plusDays(1), clock, period, zone, defaultClock) : null;
        int duration = 0;
        if (last != null) {
            ZonedDateTime finish = atTime(day, last, endPeriod, zone, null);
            if (finish.isBefore(due) && due.getHour() >= 18 && finish.getHour() < 6) {
                finish = atTime(day.plusDays(1), last, endPeriod, zone, null);
            }
            duration = (int) Duration.between(due, finish).toMinutes();
            if (duration <= 0) throw new DateTimeException("Invalid time range");
        }
        if (deadline) {
            due = due.minusHours(1);
            if (second != null) second = second.minusHours(1);
        }
        return new Schedule(due, second, end, clock == null, dayEnd > 0, deadline, duration);
    }

    private static Clock readClock(String text, int start) {
        Matcher dotted = DOT_CLOCK.matcher(text).region(start, text.length());
        if (dotted.lookingAt()) return new Clock(number(dotted.group(1)), number(dotted.group(2)), dotted.end());
        Matcher clock = CLOCK.matcher(text).region(start, text.length());
        if (!clock.lookingAt()) return null;
        int end = clock.end();
        int minute = 0;
        String colonMinute = clock.group(2), quarter = clock.group(3), minutes = clock.group(4);
        if (colonMinute != null) minute = number(colonMinute);
        else if (minutes != null) {
            if (minutes.length() == 1 && text.charAt(end - 1) != '分'
                    && !BEFORE.matcher(text).region(end, text.length()).lookingAt()
                    && !RANGE.matcher(text).region(end, text.length()).lookingAt()) end = clock.start(4);
            else minute = number(minutes);
        } else if ("半".equals(quarter)) minute = 30;
        else if ("一刻".equals(quarter)) minute = 15;
        else if ("三刻".equals(quarter)) minute = 45;
        return new Clock(number(clock.group(1)), minute, end);
    }

    private static ZonedDateTime atTime(LocalDate day, Clock clock, String period, ZoneId zone, LocalTime defaultClock) {
        if (clock == null) return day.atTime(defaultClock).atZone(zone);
        if ((period.equals("晚上") || period.equals("夜里")) && (clock.hour == 0 || clock.hour == 12)) {
            return day.plusDays(1).atTime(0, clock.minute).atZone(zone);
        }
        return day.atTime(clockHour(clock.hour, period), clock.minute).atZone(zone);
    }

    private static LocalDate monday(ZonedDateTime now, String week) {
        return now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .plusWeeks(week != null && week.startsWith("下") ? 1 : 0);
    }

    private static LocalDate nextDate(LocalDate today, int month, int day) {
        MonthDay annual = MonthDay.of(month, day);
        int year = today.getYear();
        while (!annual.isValidYear(year) || annual.atYear(year).isBefore(today)) year++;
        return annual.atYear(year);
    }

    private static int skipSeparators(String text, int start) {
        Matcher separator = SEPARATOR.matcher(text).region(start, text.length());
        return separator.lookingAt() ? separator.end() : start;
    }

    private static int clockHour(int hour, String period) {
        if (period.equals("凌晨") && hour == 12) return 0;
        if (hour >= 1 && hour <= 11 && (period.equals("下午") || period.equals("晚上")
                || period.equals("傍晚") || period.equals("夜里"))) return hour + 12;
        if (hour >= 1 && hour <= 3 && period.equals("中午")) return hour + 12;
        return hour;
    }

    private static int number(String token) {
        int ten = token.indexOf('十');
        if (ten >= 0) {
            int tens = ten == 0 ? 1 : number(token.substring(0, ten));
            return tens * 10 + (ten == token.length() - 1 ? 0 : number(token.substring(ten + 1)));
        }
        int value = 0;
        for (int i = 0; i < token.length(); i++) {
            char ch = token.charAt(i);
            int digit = Character.digit(ch, 10);
            if (digit < 0) digit = ch == '〇' ? 0 : ch == '两' ? 2 : "零一二三四五六七八九".indexOf(ch);
            if (digit < 0) throw new NumberFormatException(token);
            value = value * 10 + digit;
        }
        return value;
    }

    private static final class Clock {
        final int hour, minute, end;

        Clock(int hour, int minute, int end) {
            this.hour = hour;
            this.minute = minute;
            this.end = end;
        }
    }

    private static final class Schedule {
        final ZonedDateTime reminder, secondReminder;
        final int end, durationMinutes;
        final boolean defaultTime, hasDate, deadline;

        Schedule(ZonedDateTime reminder, ZonedDateTime secondReminder, int end, boolean defaultTime, boolean hasDate,
                 boolean deadline, int durationMinutes) {
            this.reminder = reminder;
            this.secondReminder = secondReminder;
            this.end = end;
            this.defaultTime = defaultTime;
            this.hasDate = hasDate;
            this.deadline = deadline;
            this.durationMinutes = durationMinutes;
        }
    }
}
