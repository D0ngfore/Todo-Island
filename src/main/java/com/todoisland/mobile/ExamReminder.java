package com.todoisland.mobile;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ExamReminder {
    static final String SUPPLIES = "带：准考证、身份证、听力耳机、涂卡笔、学生证";
    static final int COLOR = 0xffb42318;

    private static final Pattern EXAM = Pattern.compile("期[中末]考(?:试)?|考试|补考|缓考|参加[四六]级|开考");
    private static final Pattern ADMIN_BEFORE = Pattern.compile("(?:复习|查询|查看|报名|打印|下载|取消|没有)[^，。！？；,;]{0,12}$");
    private static final Pattern ADMIN_AFTER = Pattern.compile("^\\s*(?:报名|复习|范围|大纲|资料|真题|成绩|名单|取消|延期)");

    static boolean matches(String text) {
        Matcher exam = EXAM.matcher(text);
        while (exam.find()) {
            if (!ADMIN_BEFORE.matcher(text.substring(0, exam.start())).find()
                    && !ADMIN_AFTER.matcher(text.substring(exam.end())).find()) return true;
        }
        return false;
    }
}
