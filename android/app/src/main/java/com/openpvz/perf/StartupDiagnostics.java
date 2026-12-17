package com.openpvz.perf;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Process;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class StartupDiagnostics {
    private StartupDiagnostics() {}

    private static File file(Context context, boolean legacy) {
        return new File(context.getFilesDir(), legacy ? "startup-vk10.txt" : "startup-vk13.txt");
    }

    static void begin(Context context, boolean legacy, int vulkanVersion) {
        final String version = (vulkanVersion >>> 22) + "." + ((vulkanVersion >>> 12) & 0x3ff)
                + "." + (vulkanVersion & 0xff);
        write(context, legacy, "Launcher selected backend; advertised Vulkan " + version, false);
    }

    static void note(Context context, boolean legacy, String message) {
        write(context, legacy, message, true);
    }

    private static void write(Context context, boolean legacy, String message, boolean append) {
        try (FileOutputStream output = new FileOutputStream(file(context, legacy), append)) {
            output.write((message + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException | SecurityException ignored) {
            android.util.Log.w("pvz_perf", message);
        }
    }

    static String report(Context context, String resources) {
        StringBuilder report = new StringBuilder(BuildConfig.VERSION_NAME).append(" | ")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" | Android API ").append(Build.VERSION.SDK_INT).append(" | ")
                .append(Process.is64Bit() ? "64-bit" : "32-bit")
                .append("\n").append(resources);
        for (boolean legacy : new boolean[]{false, true}) {
            report.append(legacy ? "\n\nVulkan 1.0\n" : "\n\nVulkan 1.3\n");
            File record = file(context, legacy);
            try (FileInputStream input = new FileInputStream(record)) {
                byte[] bytes = new byte[8192];
                int total = 0;
                while (total < bytes.length) {
                    int count = input.read(bytes, total, bytes.length - total);
                    if (count == -1) break;
                    total += count;
                }
                report.append(new String(bytes, 0, total, StandardCharsets.UTF_8).trim());
            } catch (IOException | SecurityException ignored) {
                report.append("此后端尚无启动记录");
            }
            if (Build.VERSION.SDK_INT >= 30)
                appendProcessExit(context, legacy, record.lastModified(), report);
        }
        return report.toString();
    }

    private static void appendProcessExit(Context context, boolean legacy, long lastWrite,
                                          StringBuilder report) {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        if (manager == null) return;
        String process = context.getPackageName() + (legacy ? ":game_vk10" : ":game_vk13");
        try {
            for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(
                    context.getPackageName(), 0, 16)) {
                if (process.equals(exit.getProcessName()) && exit.getTimestamp() >= lastWrite) {
                    report.append("\nAndroid process exit reason ").append(exit.getReason())
                            .append(", status ").append(exit.getStatus());
                    return;
                }
            }
        } catch (RuntimeException error) {
            report.append("\nAndroid process exit record unavailable");
        }
    }
}
