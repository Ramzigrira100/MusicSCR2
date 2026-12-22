package com.orbit.menu;

import android.content.Context;

import com.bytedance.shadowhook.ShadowHook;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.Method;

import top.canyie.pine.Pine;
import top.canyie.pine.PineConfig;
import top.canyie.pine.callback.MethodHook;

/**
 * Initializes the bundled Android hook stack:
 * - HiddenApiBypass 6.1 (hidden API policy bypass)
 * - Pine 0.3.0 (Java/ART method hooking in the current process)
 * - ShadowHook 1.1.1 (native inline hook library, arm64-v8a / armeabi-v7a)
 *
 * Pine and ShadowHook only affect the process they are loaded in. Cross-game
 * Java hooks are delivered by the LibXposed module when LSPosed loads it
 * inside the game process; cross-process memory patch uses root.
 */
final class HookEngine {
    private static boolean initialized;
    private static volatile boolean demoHookEnabled;

    static volatile boolean pineReady;
    static volatile boolean shadowReady;
    static volatile boolean hiddenReady;
    static volatile String pineStatus = "Pine: لم تُهيّأ بعد";
    static volatile String shadowStatus = "ShadowHook: لم تُهيّأ بعد";
    static volatile String hiddenStatus = "HiddenApiBypass: لم تُهيّأ بعد";
    static volatile String demoOutput = "";
    static volatile int demoCalls;

    private static MethodHook.Unhook demoUnhook;

    private HookEngine() { }

    static synchronized void init(Context context) {
        if (initialized) return;
        initialized = true;

        // 1) Hidden API bypass
        try {
            boolean ok = HiddenApiBypass.addHiddenApiExemptions(new String[]{"L"});
            hiddenReady = true;
            hiddenStatus = "HiddenApiBypass 6.1: "
                    + (ok ? "تم تجاوز قيود الـ API المخفية" : "مفعّل");
        } catch (Throwable t) {
            hiddenStatus = "HiddenApiBypass: خطأ " + simpleError(t);
        }

        // 2) Pine (ART method hooking in this process)
        try {
            PineConfig.debug = false;
            PineConfig.debuggable = false;
            PineConfig.antiChecks = false;
            PineConfig.disableHiddenApiPolicy = true;
            PineConfig.disableHiddenApiPolicyForPlatformDomain = true;
            Pine.ensureInitialized();
            pineReady = Pine.isInitialized();
            pineStatus = pineReady
                    ? "Pine 0.3.0: جاهز (ART/Java hooks في هذا التطبيق)"
                    : "Pine 0.3.0: لم يكتمل التهيئة";
            if (pineReady) installDemoHook();
        } catch (Throwable t) {
            pineStatus = "Pine 0.3.0: فشل " + simpleError(t);
        }

        // 3) ShadowHook (native inline hook library)
        try {
            ShadowHook.Config cfg = new ShadowHook.ConfigBuilder()
                    .setMode(ShadowHook.Mode.SHARED)
                    .build();
            int errno = ShadowHook.init(cfg);
            if (errno == 0) {
                shadowReady = true;
                shadowStatus = "ShadowHook " + ShadowHook.getVersion()
                        + " (" + ShadowHook.getArch() + "): جاهز";
            } else {
                shadowStatus = "ShadowHook: فشل (" + errno + ") "
                        + ShadowHook.toErrmsg(errno);
            }
        } catch (Throwable t) {
            shadowStatus = "ShadowHook: فشل " + simpleError(t);
        }

        try {
            LogStore log = new LogStore(context);
            log.add("Hook init — Pine:" + (pineReady ? "ok" : "no")
                    + " ShadowHook:" + (shadowReady ? "ok" : "no")
                    + " HiddenAPI:" + (hiddenReady ? "ok" : "no"));
        } catch (Throwable ignored) { }
    }

    private static synchronized void installDemoHook() {
        if (demoUnhook != null) return;
        try {
            Method m = HookDemo.class.getDeclaredMethod("target", int.class);
            demoUnhook = Pine.hook(m, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    demoCalls++;
                    if (demoHookEnabled && callFrame != null) {
                        callFrame.setResult(999);
                    }
                }
            });
        } catch (Throwable t) {
            pineStatus = pineStatus + " (تعذّر تثبيت Hook تجريبي: " + simpleError(t) + ")";
        }
    }

    static synchronized void setDemoHookEnabled(boolean enabled) {
        demoHookEnabled = enabled;
        if (enabled && demoUnhook == null && pineReady) installDemoHook();
    }

    static synchronized boolean isDemoHookEnabled() {
        return demoHookEnabled;
    }

    static String runDemoTest() {
        try {
            Method m = HookDemo.class.getDeclaredMethod("target", int.class);
            Object r = m.invoke(null, 41);
            String out = "HookDemo.target(41) = " + r
                    + (demoHookEnabled ? "  [Pine hook مفعّل]" : "  [الأصلي]")
                    + "\nنداءات الهوك: " + demoCalls;
            demoOutput = out;
            return out;
        } catch (Throwable t) {
            demoOutput = "فشل الاختبار: " + simpleError(t);
            return demoOutput;
        }
    }

    static String summary() {
        return pineStatus + "\n" + shadowStatus + "\n" + hiddenStatus;
    }

    static String simpleError(Throwable t) {
        if (t == null) return "unknown";
        String msg = t.getMessage();
        return t.getClass().getSimpleName() + (msg == null || msg.isEmpty() ? "" : ": " + msg);
    }
}
