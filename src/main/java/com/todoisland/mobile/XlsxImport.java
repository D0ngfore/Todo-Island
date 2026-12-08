package com.todoisland.mobile;

import android.util.Xml;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class XlsxImport {
    private static final Pattern WEEK = Pattern.compile("第(\\d+)周");
    private static final Pattern RANGE = Pattern.compile("[（(](\\d{1,2})\\.(\\d{1,2})\\s*[-–—]\\s*(\\d{1,2})\\.(\\d{1,2})[）)]");
    private static final Pattern TIME = Pattern.compile("(\\d{1,2}:\\d{2})\\s*[-–—~～]\\s*(\\d{1,2}:\\d{2})");
    private static final Pattern USED_CELL = Pattern.compile("A1|[A-H][3-7]");
    private static final Pattern PERIOD = Pattern.compile("(?:第\\s*)?\\d{1,2}(?:\\s*[-–—~～至到]\\s*\\d{1,2})?\\s*节");
    private static final Pattern ROOM = Pattern.compile("教\\d|楼|室|馆|场|中心");
    private static final Pattern WEEKS = Pattern.compile("\\d+\\s*-\\s*\\d+\\s*周|单周|双周");

    static JSONObject parse(InputStream source, String filename, int year) throws Exception {
        Map<String, byte[]> parts = unzip(source);
        XmlPullParser book = xml(parts, "xl/workbook.xml");
        Map<String, String> targets = new HashMap<>();
        XmlPullParser rels = xml(parts, "xl/_rels/workbook.xml.rels");
        while (rels.next() != XmlPullParser.END_DOCUMENT) {
            if (!tag(rels, "Relationship")) continue;
            String id = attr(rels, "Id"), target = attr(rels, "Target");
            if (id == null || target == null || "External".equals(attr(rels, "TargetMode"))) continue;
            URI path = URI.create("/xl/").resolve(target).normalize();
            if (path.getScheme() == null && path.getAuthority() == null && path.getPath().startsWith("/xl/")) {
                targets.put(id, path.getPath().substring(1));
            }
        }
        List<String> shared = new ArrayList<>();
        if (parts.containsKey("xl/sharedStrings.xml")) {
            XmlPullParser strings = xml(parts, "xl/sharedStrings.xml");
            while (strings.next() != XmlPullParser.END_DOCUMENT) {
                if (tag(strings, "si")) shared.add(readTextNodes(strings));
            }
        }

        JSONArray lessons = new JSONArray();
        Map<String, JSONObject> slots = new LinkedHashMap<>();
        while (book.next() != XmlPullParser.END_DOCUMENT) {
            if (!tag(book, "sheet")) continue;
            String name = attr(book, "name"), path = targets.get(attr(book, "id"));
            if (name == null || path == null) continue;
            Matcher week = WEEK.matcher(name);
            if (!week.matches()) continue;
            Map<String, String> cells = cells(xml(parts, path), shared);
            Matcher dates = RANGE.matcher(cells.getOrDefault("A1", ""));
            if (!dates.find()) continue;
            LocalDate start = LocalDate.of(year, Integer.parseInt(dates.group(1)), Integer.parseInt(dates.group(2)));
            LocalDate end = LocalDate.of(year, Integer.parseInt(dates.group(3)), Integer.parseInt(dates.group(4)));
            if (end.isBefore(start)) end = end.plusYears(1);
            for (int row = 3; row <= 7; row++) {
                String label = cells.getOrDefault("A" + row, "");
                Matcher times = TIME.matcher(label);
                if (!times.find()) continue;
                String from = standardTime(times.group(1)), to = standardTime(times.group(2));
                Matcher period = PERIOD.matcher(label.substring(0, times.start()) + " " + label.substring(times.end()));
                String slotKey = from + "–" + to;
                JSONObject slot = slots.get(slotKey);
                if (slot == null) {
                    slot = new JSONObject().put("start", from).put("end", to);
                    slots.put(slotKey, slot);
                }
                if (!slot.has("period") && period.find()) slot.put("period", period.group().trim());
                for (char column = 'B'; column <= 'H'; column++) {
                    String value = cells.getOrDefault("" + column + row, "").trim();
                    LocalDate date = start.plusDays(column - 'B');
                    if (value.isEmpty() || date.isAfter(end)) continue;
                    String[] lines = value.split("\\r?\\n");
                    String room = "";
                    for (int line = 1; line < lines.length; line++) {
                        String candidate = lines[line].trim();
                        if (!WEEKS.matcher(candidate).find() && ROOM.matcher(candidate).find()) room = candidate;
                    }
                    lessons.put(new JSONObject().put("date", date.toString()).put("week", Integer.parseInt(week.group(1)))
                            .put("start", from).put("end", to).put("name", bounded(lines[0].trim(), 240)).put("room", bounded(room, 120)));
                }
            }
        }
        if (lessons.length() == 0) throw new IOException("未找到课程。请使用第 N 周工作表和原版排课格式。");
        return new JSONObject().put("source", bounded(filename, 140)).put("lessons", lessons).put("slots", new JSONArray(slots.values()));
    }

    private static String bounded(String text, int limit) {
        int count = text.codePointCount(0, text.length());
        return count > limit ? text.substring(0, text.offsetByCodePoints(0, limit)) : text;
    }

    private static String standardTime(String text) {
        return LocalTime.parse(text.length() == 4 ? "0" + text : text).toString();
    }

    private static Map<String, byte[]> unzip(InputStream in) throws IOException {
        Map<String, byte[]> parts = new HashMap<>();
        int total = 0, count = 0;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++count > 1600) throw new IOException("工作簿包含过多文件");
                byte[] content = Courses.read(zip, Math.min(6_000_000, 24_000_000 - total));
                total += content.length;
                String name = entry.getName();
                if (name.startsWith("xl/") && (name.endsWith(".xml") || name.endsWith(".rels"))) {
                    parts.put(name, content);
                }
            }
        }
        return parts;
    }

    private static XmlPullParser xml(Map<String, byte[]> book, String part) throws Exception {
        byte[] bytes = book.get(part);
        if (bytes == null) throw new IOException("工作簿缺少 " + part);
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        parser.setInput(new ByteArrayInputStream(bytes), null);
        return parser;
    }

    private static Map<String, String> cells(XmlPullParser parser, List<String> shared) throws Exception {
        Map<String, String> cells = new HashMap<>();
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (!tag(parser, "c")) continue;
            String address = attr(parser, "r"), type = attr(parser, "t");
            if (address == null) continue;
            if (!USED_CELL.matcher(address.toUpperCase(Locale.ROOT)).matches()) continue;
            String value = readTextNodes(parser);
            if ("s".equals(type) && !value.isEmpty()) value = shared.get(Integer.parseInt(value));
            cells.put(address.toUpperCase(Locale.ROOT), value);
        }
        return cells;
    }

    private static String readTextNodes(XmlPullParser parser) throws Exception {
        int depth = parser.getDepth();
        StringBuilder text = new StringBuilder();
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() == XmlPullParser.END_TAG && parser.getDepth() == depth) break;
            if (tag(parser, "t") || tag(parser, "v")) text.append(parser.nextText());
        }
        return text.toString();
    }

    private static String attr(XmlPullParser parser, String name) {
        for (int i = 0; i < parser.getAttributeCount(); i++) {
            if (name.equals(parser.getAttributeName(i))) return parser.getAttributeValue(i);
        }
        return null;
    }

    private static boolean tag(XmlPullParser parser, String name) throws org.xmlpull.v1.XmlPullParserException {
        return parser.getEventType() == XmlPullParser.START_TAG && name.equals(parser.getName());
    }
}
