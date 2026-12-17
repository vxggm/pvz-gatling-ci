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
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

final class StartupDiagnostics {
    private StartupDiagnostics() {}

    private static File file(Context context, boolean legacy) {
        String name = legacy ? "startup-vk10.txt" : "startup-vk13.txt";
        // 优先写外部私有目录（/storage/emulated/0/Android/data/<pkg>/files），用户可读；
        // 失败回退内部 filesDir。这样秒退后也能从文件里看到启动轨迹。
        File external = context.getExternalFilesDir(null);
        if (external != null) {
            File f = new File(external, name);
            try {
                File parent = f.getParentFile();
                if (parent != null && (parent.exists() || parent.mkdirs())) return f;
            } catch (SecurityException ignored) { }
        }
        return new File(context.getFilesDir(), name);
    }

    static void begin(Context context, boolean legacy, int vulkanVersion) {
        final String version = (vulkanVersion >>> 22) + "." + ((vulkanVersion >>> 12) & 0x3ff)
                + "." + (vulkanVersion & 0xff);
        write(context, legacy, "Launcher selected backend; advertised Vulkan " + version, false);
    }

    static void note(Context context, boolean legacy, String message) {
        write(context, legacy, message, true);
    }

    // 实时抓取 logcat 到外部私有目录，native 层崩溃堆栈也能被记录。
    // 每次启动覆盖，采集 pvz_perf/AndroidRuntime/DEBUG 相关行。
    static void startLogcatCapture(Context context) {
        File external = context.getExternalFilesDir(null);
        if (external == null) return;
        final File out = new File(external, "logcat.txt");
        new Thread(() -> {
            java.lang.Process process = null;
            try {
                // 清空旧日志，避免上次残留
                try { Runtime.getRuntime().exec("logcat -c").waitFor(); } catch (Exception ignored) { }
                process = Runtime.getRuntime().exec(new String[]{
                        "logcat", "-v", "threadtime", "pvz_perf:V",
                        "AndroidRuntime:V", "DEBUG:V", "*:S"});
                java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
                try (FileOutputStream fos = new FileOutputStream(out, false)) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                        fos.flush();
                    }
                }
            } catch (Exception ignored) {
                write(context, false, "logcat capture failed: " + ignored, true);
            } finally {
                if (process != null) process.destroy();
            }
        }, "pvz-logcat").start();
    }

    // 全局未捕获异常处理器：Java/native 崩溃堆栈写进外部私有目录 crash.txt，
    // 不依赖 logcat 权限。安装一次即可，之后所有线程异常都会落盘。
    static void installCrashHandler(final Context context) {
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        final Thread.UncaughtExceptionHandler previous = prev;
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                File external = context.getExternalFilesDir(null);
                if (external != null) {
                    File crash = new File(external, "crash.txt");
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("Thread: " + thread.getName());
                    throwable.printStackTrace(pw);
                    pw.flush();
                    try (FileOutputStream out = new FileOutputStream(crash, false)) {
                        out.write(sw.toString().getBytes(StandardCharsets.UTF_8));
                    }
                }
            } catch (Exception ignored) { }
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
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
