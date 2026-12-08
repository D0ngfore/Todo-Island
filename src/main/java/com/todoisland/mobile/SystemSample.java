package com.todoisland.mobile;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Process;
import android.os.SystemClock;
import java.util.Locale;

final class SystemSample {
    private long wall = SystemClock.elapsedRealtime(), cpu = Process.getElapsedCpuTime();
    private static int lastCpu = -1;
    private static long lastSample;

    void updateCpu() {
        long now = SystemClock.elapsedRealtime(), used = Process.getElapsedCpuTime();
        if (now <= wall) return;
        int cpuPercent = (int)Math.min(100, Math.round(100d * (used - cpu) / ((now - wall) * Runtime.getRuntime().availableProcessors())));
        cpu = used;
        wall = now;
        lastCpu = cpuPercent;
        lastSample = now;
    }

    static int recentCpu() {
        return SystemClock.elapsedRealtime() - lastSample < 18_000 ? lastCpu : -1;
    }

    static ActivityManager.MemoryInfo memory(Context c) {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ActivityManager am = c.getSystemService(ActivityManager.class);
        if (am != null) am.getMemoryInfo(info);
        return info;
    }

    static String memoryLabel(ActivityManager.MemoryInfo m) {
        double gb = 1024d * 1024 * 1024;
        return String.format(Locale.US, "%.1f / %.1f GB", (m.totalMem - m.availMem) / gb, m.totalMem / gb);
    }
}
