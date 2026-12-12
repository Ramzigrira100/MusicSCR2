package com.liquidglass.xposed.safety;

import android.app.AndroidAppHelper;
import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XposedBridge;

/**
 * Circuit-breaker & crash watchdog for Xposed hooks.
 * Automatically disables all Liquid Glass hooks if:
 *  1) A hooked system process crashes/restarts >= 3 times within 45 seconds.
 *  2) An uncaught exception originates from com.liquidglass.xposed.
 *  3) Runtime hook error count exceeds MAX_HOOK_ERRORS.
 */
public final class SafetyWatchdog {

    private static final String TAG = "LiquidGlass-Watchdog";
    private static final String WATCHDOG_FILE = ".liquidglass_watchdog";
    private static final long WINDOW_MS = 45_000L;
    private static final int MAX_RESTARTS_IN_WINDOW = 3;
    private static final int MAX_HOOK_ERRORS = 12;

    private static volatile boolean safeModeTripped = false;
    private static volatile String tripReason = "";
    private static final AtomicInteger hookErrorCount = new AtomicInteger(0);
    private static volatile boolean uncaughtHandlerInstalled = false;

    private SafetyWatchdog() {}

    public static boolean isSafeModeTripped() {
        return safeModeTripped;
    }

    public static String getTripReason() {
        return tripReason;
    }

    public static synchronized void initForProcess(String packageName) {
        if (safeModeTripped) return;

        installUncaughtExceptionGuard();

        // Track rapid process restarts on critical system processes (SystemUI / Launcher)
        if ("com.android.systemui".equals(packageName)) {
            checkAndRecordBootWindow();
        }
    }

    public static void reportHookError(String source, Throwable t) {
        int count = hookErrorCount.incrementAndGet();
        XposedBridge.log(TAG + " [" + source + "] error #" + count + ": " + (t != null ? t.getMessage() : "unknown"));
        if (count >= MAX_HOOK_ERRORS && !safeModeTripped) {
            tripSafeMode("Exceeded " + MAX_HOOK_ERRORS + " hook errors in " + source);
        }
    }

    public static synchronized void tripSafeMode(String reason) {
        safeModeTripped = true;
        tripReason = reason;
        XposedBridge.log(TAG + ": SAFE MODE ACTIVATED! Hooks disabled automatically. Reason: " + reason);
        persistTripFlag(reason);
    }

    public static void clearSafeModeOnContext(Context ctx) {
        safeModeTripped = false;
        tripReason = "";
        hookErrorCount.set(0);
        try {
            File f = new File(ctx.getNoBackupFilesDir(), WATCHDOG_FILE);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void installUncaughtExceptionGuard() {
        if (uncaughtHandlerInstalled) return;
        uncaughtHandlerInstalled = true;

        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            if (isFromLiquidGlass(throwable)) {
                tripSafeMode("Uncaught exception in LiquidGlass: " + throwable.getClass().getSimpleName());
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        });
    }

    private static boolean isFromLiquidGlass(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 6) {
            for (StackTraceElement el : cur.getStackTrace()) {
                if (el.getClassName().startsWith("com.liquidglass.xposed")) {
                    return true;
                }
            }
            cur = cur.getCause();
            depth++;
        }
        return false;
    }

    private static void checkAndRecordBootWindow() {
        try {
            Context appCtx = AndroidAppHelper.currentApplication();
            if (appCtx == null) return;
            File file = new File(appCtx.getNoBackupFilesDir(), WATCHDOG_FILE);
            long now = System.currentTimeMillis();

            List<Long> timestamps = new ArrayList<>();
            boolean alreadyTripped = false;

            if (file.exists()) {
                try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.startsWith("TRIPPED:")) {
                            alreadyTripped = true;
                            tripReason = line.substring("TRIPPED:".length());
                        } else {
                            try {
                                long ts = Long.parseLong(line.trim());
                                if ((now - ts) <= WINDOW_MS) {
                                    timestamps.add(ts);
                                }
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                }
            }

            if (alreadyTripped) {
                // Auto-recover after 5 minutes, otherwise remain safely disabled
                if ((now - file.lastModified()) < 300_000L) {
                    safeModeTripped = true;
                    XposedBridge.log(TAG + ": Safe Mode active from prior crash (" + tripReason + ")");
                    return;
                } else {
                    timestamps.clear();
                }
            }

            timestamps.add(now);
            if (timestamps.size() >= MAX_RESTARTS_IN_WINDOW) {
                tripSafeMode("SystemUI restarted " + timestamps.size() + " times in 45s");
                return;
            }

            try (FileWriter fw = new FileWriter(file, false)) {
                for (Long ts : timestamps) {
                    fw.write(ts + "\n");
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void persistTripFlag(String reason) {
        try {
            Context appCtx = AndroidAppHelper.currentApplication();
            if (appCtx == null) return;
            File file = new File(appCtx.getNoBackupFilesDir(), WATCHDOG_FILE);
            try (FileWriter fw = new FileWriter(file, false)) {
                fw.write("TRIPPED:" + reason + "\n");
            }
        } catch (Throwable ignored) {
        }
    }
}
