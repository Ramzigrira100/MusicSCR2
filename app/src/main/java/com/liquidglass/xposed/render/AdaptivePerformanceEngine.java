package com.liquidglass.xposed.render;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.view.Display;
import android.view.Surface;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import com.liquidglass.xposed.LiquidGlassConfig;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Arrays;
import java.util.TreeSet;

/**
 * On-device AI Adaptive Performance & Display Refresh Engine.
 * Continuously profiles CPU capability & load, RAM headroom, Battery & Thermal status,
 * and display refresh modes (60 / 90 / 120 / 144 Hz) to scale Liquid Glass rendering
 * up on capable hardware and smoothly scale down under heavy load or low battery.
 */
public final class AdaptivePerformanceEngine {

    public static final int TIER_ECO_BOOST = 0;
    public static final int TIER_EFFICIENT = 1;
    public static final int TIER_BALANCED = 2;
    public static final int TIER_ULTRA = 3;

    public static final class TelemetrySnapshot {
        public final int cpuCores;
        public final int maxCpuMhz;
        public final int cpuLoadPct;
        public final long totalRamMb;
        public final long availRamMb;
        public final int ramUsedPct;
        public final int batteryPct;
        public final boolean isCharging;
        public final float batteryTempC;
        public final boolean powerSaveMode;
        public final int thermalStatus;
        public final int maxDisplayHz;
        public final int currentDisplayHz;
        public final int[] supportedFps;
        public final int aiScore;
        public final int tier;
        public final int effectiveFps;
        public final float blurScale;
        public final boolean agslAllowed;
        public final boolean hwBlurAllowed;
        public final boolean lensBevelAllowed;
        public final long gyroIntervalMs;

        TelemetrySnapshot(
            int cpuCores,
            int maxCpuMhz,
            int cpuLoadPct,
            long totalRamMb,
            long availRamMb,
            int ramUsedPct,
            int batteryPct,
            boolean isCharging,
            float batteryTempC,
            boolean powerSaveMode,
            int thermalStatus,
            int maxDisplayHz,
            int currentDisplayHz,
            int[] supportedFps,
            int aiScore,
            int tier,
            int effectiveFps,
            float blurScale,
            boolean agslAllowed,
            boolean hwBlurAllowed,
            boolean lensBevelAllowed,
            long gyroIntervalMs
        ) {
            this.cpuCores = cpuCores;
            this.maxCpuMhz = maxCpuMhz;
            this.cpuLoadPct = cpuLoadPct;
            this.totalRamMb = totalRamMb;
            this.availRamMb = availRamMb;
            this.ramUsedPct = ramUsedPct;
            this.batteryPct = batteryPct;
            this.isCharging = isCharging;
            this.batteryTempC = batteryTempC;
            this.powerSaveMode = powerSaveMode;
            this.thermalStatus = thermalStatus;
            this.maxDisplayHz = maxDisplayHz;
            this.currentDisplayHz = currentDisplayHz;
            this.supportedFps = supportedFps;
            this.aiScore = aiScore;
            this.tier = tier;
            this.effectiveFps = effectiveFps;
            this.blurScale = blurScale;
            this.agslAllowed = agslAllowed;
            this.hwBlurAllowed = hwBlurAllowed;
            this.lensBevelAllowed = lensBevelAllowed;
            this.gyroIntervalMs = gyroIntervalMs;
        }
    }

    private static volatile Context appContext;
    private static volatile boolean hardwareProbed = false;

    private static int cpuCores = 8;
    private static int maxCpuMhz = 2200;
    private static long totalRamMb = 4096L;
    private static int maxDisplayHz = 60;
    private static int currentDisplayHz = 60;
    private static int[] supportedHzList = new int[]{60};

    private static long lastSampleMs = 0L;
    private static long lastWallMs = 0L;
    private static long lastProcCpuMs = 0L;

    // Live cached readings
    private static volatile int cachedCpuLoadPct = 28;
    private static volatile long cachedAvailRamMb = 2048L;
    private static volatile int cachedRamUsedPct = 45;
    private static volatile int cachedBatteryPct = 80;
    private static volatile boolean cachedCharging = false;
    private static volatile float cachedBatteryTempC = 32.0f;
    private static volatile boolean cachedPowerSave = false;
    private static volatile int cachedThermalStatus = 0;

    // Derived AI decision
    private static volatile int aiScore = 82;
    private static volatile int currentTier = TIER_ULTRA;
    private static volatile float blurScale = 1.0f;
    private static volatile boolean agslAllowed = true;
    private static volatile boolean hwBlurAllowed = true;
    private static volatile boolean lensBevelAllowed = true;

    private AdaptivePerformanceEngine() {}

    public static void init(Context context) {
        if (context == null) return;
        Context ac = context.getApplicationContext();
        appContext = ac != null ? ac : context;
        if (!hardwareProbed) {
            probeHardwareOnce(appContext);
        }
        sampleIfNeeded(false);
    }

    private static synchronized void probeHardwareOnce(Context ctx) {
        if (hardwareProbed) return;
        hardwareProbed = true;
        try {
            cpuCores = Math.max(1, Runtime.getRuntime().availableProcessors());
            maxCpuMhz = readMaxCpuMhz(cpuCores);

            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                if (mi.totalMem > 0L) {
                    totalRamMb = Math.max(512L, mi.totalMem / (1024L * 1024L));
                }
            }

            probeDisplayModes(ctx);
        } catch (Throwable ignored) {}
    }

    private static void probeDisplayModes(Context ctx) {
        try {
            Display display = null;
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                display = dm.getDisplay(Display.DEFAULT_DISPLAY);
            }
            if (display == null) {
                WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) {
                    //noinspection deprecation
                    display = wm.getDefaultDisplay();
                }
            }
            if (display == null) return;

            currentDisplayHz = Math.max(60, Math.round(display.getRefreshRate()));
            Display.Mode[] modes = display.getSupportedModes();
            if (modes != null && modes.length > 0) {
                TreeSet<Integer> rates = new TreeSet<>();
                int maxHz = currentDisplayHz;
                for (Display.Mode m : modes) {
                    int hz = Math.round(m.getRefreshRate());
                    if (hz >= 50 && hz <= 240) {
                        rates.add(snapCommonHz(hz));
                        if (hz > maxHz) maxHz = hz;
                    }
                }
                maxDisplayHz = snapCommonHz(maxHz);
                if (!rates.isEmpty()) {
                    int[] arr = new int[rates.size()];
                    int idx = 0;
                    for (Integer r : rates) arr[idx++] = r;
                    supportedHzList = arr;
                }
            } else {
                maxDisplayHz = snapCommonHz(currentDisplayHz);
                supportedHzList = new int[]{maxDisplayHz};
            }
        } catch (Throwable ignored) {}
    }

    private static int snapCommonHz(int hz) {
        if (hz >= 140) return 144;
        if (hz >= 116) return 120;
        if (hz >= 86) return 90;
        return 60;
    }

    public static void sampleIfNeeded(boolean force) {
        Context ctx = appContext;
        if (ctx == null) return;
        long now = SystemClock.uptimeMillis();
        if (!force && (now - lastSampleMs) < 2500L) return;
        lastSampleMs = now;

        if (!hardwareProbed) {
            probeHardwareOnce(ctx);
        }

        try {
            // 1. RAM headroom
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            boolean lowRamFlag = false;
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                lowRamFlag = mi.lowMemory;
                if (mi.totalMem > 0L) {
                    totalRamMb = Math.max(512L, mi.totalMem / (1024L * 1024L));
                    cachedAvailRamMb = Math.max(0L, mi.availMem / (1024L * 1024L));
                    long used = Math.max(0L, mi.totalMem - mi.availMem);
                    cachedRamUsedPct = (int) Math.max(5L, Math.min(99L, (used * 100L) / mi.totalMem));
                }
            }

            // 2. Battery & Thermal
            Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, 80);
                int scale = Math.max(1, bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                cachedBatteryPct = Math.max(1, Math.min(100, (level * 100) / scale));
                int plugged = bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                cachedCharging = plugged != 0;
                int tempTenths = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 320);
                cachedBatteryTempC = tempTenths / 10f;
            }

            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                cachedPowerSave = pm.isPowerSaveMode();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cachedThermalStatus = pm.getCurrentThermalStatus();
                }
            }

            // 3. CPU load estimation via scaling frequency ratio + process CPU delta
            int freqLoad = readCpuScalingLoadPct(cpuCores, maxCpuMhz);
            long curCpuMs = Process.getElapsedCpuTime();
            int procLoad = 0;
            if (lastWallMs > 0L && now > lastWallMs) {
                long dWall = now - lastWallMs;
                long dCpu = Math.max(0L, curCpuMs - lastProcCpuMs);
                procLoad = (int) Math.min(100L, (dCpu * 100L) / Math.max(1L, dWall * Math.max(1, cpuCores / 2)));
            }
            lastWallMs = now;
            lastProcCpuMs = curCpuMs;

            int rawLoad = freqLoad >= 0 ? Math.max(freqLoad, procLoad) : Math.max(18, procLoad);
            cachedCpuLoadPct = Math.max(5, Math.min(99, Math.round(cachedCpuLoadPct * 0.45f + rawLoad * 0.55f)));

            // 4. Refresh current display Hz cheaply
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
                if (d != null) {
                    currentDisplayHz = Math.max(60, Math.round(d.getRefreshRate()));
                }
            }

            recomputeAiTier(lowRamFlag);
        } catch (Throwable ignored) {}
    }

    private static void recomputeAiTier(boolean lowRamFlag) {
        // Hardware baseline score (0..40)
        int hwScore = 18;
        if (cpuCores >= 8) hwScore += 10;
        else if (cpuCores >= 6) hwScore += 6;
        else if (cpuCores <= 4) hwScore -= 4;

        if (maxCpuMhz >= 2800) hwScore += 8;
        else if (maxCpuMhz >= 2200) hwScore += 5;
        else if (maxCpuMhz < 1800) hwScore -= 5;

        if (totalRamMb >= 7500L) hwScore += 8;
        else if (totalRamMb >= 5500L) hwScore += 5;
        else if (totalRamMb < 3500L) hwScore -= 6;

        // Live headroom score (0..60)
        int liveScore = 60;
        if (cachedCpuLoadPct > 85) liveScore -= 24;
        else if (cachedCpuLoadPct > 68) liveScore -= 14;
        else if (cachedCpuLoadPct > 50) liveScore -= 6;

        if (lowRamFlag || cachedRamUsedPct > 90) liveScore -= 24;
        else if (cachedRamUsedPct > 82) liveScore -= 14;
        else if (cachedRamUsedPct > 72) liveScore -= 6;

        if (!cachedCharging) {
            if (cachedBatteryPct <= 15) liveScore -= 26;
            else if (cachedBatteryPct <= 25) liveScore -= 14;
            else if (cachedBatteryPct <= 40) liveScore -= 6;
        } else {
            liveScore += 8;
        }

        if (cachedPowerSave) liveScore -= 28;

        if (cachedThermalStatus >= 4 || cachedBatteryTempC >= 44.0f) liveScore -= 30;
        else if (cachedThermalStatus == 3 || cachedBatteryTempC >= 41.5f) liveScore -= 20;
        else if (cachedThermalStatus == 2 || cachedBatteryTempC >= 39.0f) liveScore -= 10;

        int total = Math.max(0, Math.min(100, hwScore + liveScore));
        aiScore = total;

        if (cachedPowerSave || cachedThermalStatus >= 4 || total < 28 || (!cachedCharging && cachedBatteryPct <= 12) || lowRamFlag) {
            currentTier = TIER_ECO_BOOST;
            blurScale = 0.38f;
            agslAllowed = false;
            hwBlurAllowed = false;
            lensBevelAllowed = false;
        } else if (total < 50) {
            currentTier = TIER_EFFICIENT;
            blurScale = 0.58f;
            agslAllowed = false;
            hwBlurAllowed = true;
            lensBevelAllowed = true;
        } else if (total < 74) {
            currentTier = TIER_BALANCED;
            blurScale = 0.80f;
            agslAllowed = true;
            hwBlurAllowed = true;
            lensBevelAllowed = true;
        } else {
            currentTier = TIER_ULTRA;
            blurScale = 1.0f;
            agslAllowed = true;
            hwBlurAllowed = true;
            lensBevelAllowed = true;
        }
    }

    public static int getEffectiveBlurRadius(LiquidGlassConfig config) {
        if (config == null) return 44;
        sampleIfNeeded(false);
        if (!config.aiAdaptiveMode) {
            return Math.max(4, config.blurRadius);
        }
        return Math.max(6, Math.round(config.blurRadius * blurScale));
    }

    public static boolean isAgslAllowed(LiquidGlassConfig config) {
        if (config == null) return false;
        sampleIfNeeded(false);
        return config.refractionEnabled && (!config.aiAdaptiveMode || agslAllowed);
    }

    public static boolean isHardwareBlurAllowed(LiquidGlassConfig config, boolean callerRequested) {
        if (!callerRequested || config == null) return false;
        sampleIfNeeded(false);
        return !config.aiAdaptiveMode || hwBlurAllowed;
    }

    public static boolean isLensBevelAllowed(LiquidGlassConfig config, boolean callerRequested) {
        if (!callerRequested || config == null || !config.ccLensBevel) return false;
        sampleIfNeeded(false);
        return !config.aiAdaptiveMode || lensBevelAllowed;
    }

    public static int getEffectiveFps(LiquidGlassConfig config) {
        sampleIfNeeded(false);
        int requested = (config != null && config.targetFps > 0) ? config.targetFps : Math.max(60, maxDisplayHz);
        int cappedToDisplay = clampToSupportedOrRequested(requested);
        if (config == null || !config.aiAdaptiveMode) {
            return cappedToDisplay;
        }
        switch (currentTier) {
            case TIER_ECO_BOOST:
                return 60;
            case TIER_EFFICIENT:
                return Math.min(cappedToDisplay, 90);
            case TIER_BALANCED:
                return Math.min(cappedToDisplay, maxDisplayHz >= 144 ? 120 : cappedToDisplay);
            default:
                return cappedToDisplay;
        }
    }

    private static int clampToSupportedOrRequested(int requested) {
        if (requested >= 140) return maxDisplayHz >= 140 ? 144 : (maxDisplayHz >= 116 ? 120 : (maxDisplayHz >= 86 ? 90 : 60));
        if (requested >= 116) return maxDisplayHz >= 116 ? 120 : (maxDisplayHz >= 86 ? 90 : 60);
        if (requested >= 86) return maxDisplayHz >= 86 ? 90 : 60;
        return 60;
    }

    public static long getGyroIntervalMs(LiquidGlassConfig config) {
        int fps = getEffectiveFps(config);
        long baseMs;
        if (fps >= 140) baseMs = 14L;
        else if (fps >= 116) baseMs = 16L;
        else if (fps >= 86) baseMs = 22L;
        else baseMs = 33L;

        if (config != null && config.aiAdaptiveMode) {
            if (currentTier == TIER_ECO_BOOST) return 80L;
            if (currentTier == TIER_EFFICIENT) return Math.max(45L, baseMs * 2L);
            if (currentTier == TIER_BALANCED) return Math.max(24L, (long) (baseMs * 1.35f));
        }
        return baseMs;
    }

    public static float getGyroMinAngleDelta(LiquidGlassConfig config) {
        int fps = getEffectiveFps(config);
        if (config != null && config.aiAdaptiveMode && currentTier <= TIER_EFFICIENT) {
            return currentTier == TIER_ECO_BOOST ? 3.2f : 2.3f;
        }
        if (fps >= 116) return 1.0f;
        if (fps >= 86) return 1.4f;
        return 2.0f;
    }

    public static float getAnimDurationScale(LiquidGlassConfig config) {
        int fps = getEffectiveFps(config);
        float hzScale = fps >= 140 ? 0.88f : (fps >= 116 ? 0.92f : 1.0f);
        if (config != null && config.aiAdaptiveMode) {
            if (currentTier == TIER_ECO_BOOST) return 0.78f;
            if (currentTier == TIER_EFFICIENT) return 0.86f;
        }
        return hzScale;
    }

    public static boolean isHighRefreshPreferred(LiquidGlassConfig config) {
        return getEffectiveFps(config) >= 90;
    }

    public static void applyWindowRefreshRate(Window window, LiquidGlassConfig config) {
        if (window == null || config == null) return;
        try {
            int targetHz = getEffectiveFps(config);
            Display display = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display = window.getContext().getDisplay();
            }
            if (display == null) {
                DisplayManager dm = (DisplayManager) window.getContext().getSystemService(Context.DISPLAY_SERVICE);
                if (dm != null) display = dm.getDisplay(Display.DEFAULT_DISPLAY);
            }
            if (display == null) return;

            Display.Mode currentMode = display.getMode();
            Display.Mode[] modes = display.getSupportedModes();
            Display.Mode bestMode = currentMode;
            float bestDiff = Float.MAX_VALUE;
            if (modes != null) {
                for (Display.Mode m : modes) {
                    if (currentMode != null
                        && (m.getPhysicalWidth() != currentMode.getPhysicalWidth()
                        || m.getPhysicalHeight() != currentMode.getPhysicalHeight())) {
                        continue;
                    }
                    float diff = Math.abs(m.getRefreshRate() - targetHz);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        bestMode = m;
                    }
                }
            }

            WindowManager.LayoutParams lp = window.getAttributes();
            if (bestMode != null) {
                boolean changed = lp.preferredDisplayModeId != bestMode.getModeId()
                    || Math.abs(lp.preferredRefreshRate - bestMode.getRefreshRate()) > 0.5f;
                if (changed) {
                    lp.preferredDisplayModeId = bestMode.getModeId();
                    lp.preferredRefreshRate = bestMode.getRefreshRate();
                    window.setAttributes(lp);
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                View decor = window.peekDecorView();
                if (decor != null) {
                    try {
                        Object vri = View.class.getMethod("getViewRootImpl").invoke(decor);
                        if (vri != null) {
                            Surface s = null;
                            try {
                                Object sObj = vri.getClass().getField("mSurface").get(vri);
                                if (sObj instanceof Surface) s = (Surface) sObj;
                            } catch (Throwable ignored) {}
                            if (s != null && s.isValid()) {
                                s.setFrameRate((float) targetHz, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    public static int getMaxDisplayHz() {
        return maxDisplayHz;
    }

    public static TelemetrySnapshot getSnapshot(Context ctx, LiquidGlassConfig cfg) {
        if (ctx != null && appContext == null) {
            init(ctx);
        } else {
            sampleIfNeeded(true);
        }
        int effFps = getEffectiveFps(cfg);
        boolean ai = cfg == null || cfg.aiAdaptiveMode;
        return new TelemetrySnapshot(
            cpuCores,
            maxCpuMhz,
            cachedCpuLoadPct,
            totalRamMb,
            cachedAvailRamMb,
            cachedRamUsedPct,
            cachedBatteryPct,
            cachedCharging,
            cachedBatteryTempC,
            cachedPowerSave,
            cachedThermalStatus,
            maxDisplayHz,
            currentDisplayHz,
            Arrays.copyOf(supportedHzList, supportedHzList.length),
            aiScore,
            currentTier,
            effFps,
            ai ? blurScale : 1.0f,
            !ai || agslAllowed,
            !ai || hwBlurAllowed,
            !ai || lensBevelAllowed,
            getGyroIntervalMs(cfg)
        );
    }

    private static int readMaxCpuMhz(int cores) {
        int bestKhz = 0;
        for (int i = 0; i < Math.min(cores, 12); i++) {
            int khz = readIntFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (khz <= 0) {
                khz = readIntFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_max_freq");
            }
            if (khz > bestKhz) bestKhz = khz;
        }
        return bestKhz > 100_000 ? bestKhz / 1000 : 2200;
    }

    private static int readCpuScalingLoadPct(int cores, int maxMhz) {
        int sumPct = 0;
        int count = 0;
        for (int i = 0; i < Math.min(cores, 8); i++) {
            int curKhz = readIntFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
            int coreMaxKhz = readIntFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (curKhz > 0) {
                int denom = coreMaxKhz > 0 ? coreMaxKhz : maxMhz * 1000;
                int pct = Math.max(8, Math.min(100, (int) ((curKhz * 100L) / Math.max(1, denom))));
                sumPct += pct;
                count++;
            }
        }
        return count > 0 ? (sumPct / count) : -1;
    }

    private static int readIntFile(String path) {
        File f = new File(path);
        if (!f.canRead()) return -1;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line = br.readLine();
            if (line != null) return Integer.parseInt(line.trim());
        } catch (Throwable ignored) {}
        return -1;
    }
}
