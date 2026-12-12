package com.liquidglass.xposed;

import com.liquidglass.xposed.hooks.FrameworkHook;
import com.liquidglass.xposed.hooks.LauncherHook;
import com.liquidglass.xposed.hooks.SystemUIHook;
import com.liquidglass.xposed.safety.SafetyWatchdog;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class LiquidGlassHook implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || lpparam.packageName == null) return;

        String pkg = lpparam.packageName;
        if (LiquidGlassConfig.PACKAGE_NAME.equals(pkg)) {
            try {
                XposedHelpers.findAndHookMethod(
                    "com.liquidglass.xposed.ui.MainActivity",
                    lpparam.classLoader,
                    "isModuleActive",
                    XC_MethodReplacement.returnConstant(true)
                );
            } catch (Throwable ignored) {
            }
            return;
        }

        LiquidGlassConfig config = LiquidGlassConfig.createForXposed();
        if (config.safetyWatchdog) {
            SafetyWatchdog.initForProcess(pkg);
            if (SafetyWatchdog.isSafeModeTripped()) return;
        }

        if ("com.android.systemui".equals(pkg)) {
            SystemUIHook.hook(lpparam, config);
        } else if ("android".equals(pkg)) {
            FrameworkHook.hook(lpparam, config);
        } else if (isSupportedLauncher(pkg)) {
            LauncherHook.hook(lpparam, config);
        } else if ("com.android.settings".equals(pkg)) {
            FrameworkHook.hookAppDialogs(lpparam, config);
        } else if (isSupportedSidebar(pkg)) {
            SystemUIHook.hookSidebarPackage(lpparam, config);
        }
    }

    private static boolean isSupportedLauncher(String pkg) {
        return pkg.contains("launcher")
            || "com.miui.home".equals(pkg)
            || "com.transsion.XOSLauncher".equals(pkg)
            || "com.transsion.hilauncher".equals(pkg);
    }

    private static boolean isSupportedSidebar(String pkg) {
        return pkg.contains("smartpanel")
            || pkg.contains("sidebar")
            || "com.transsion.floatwindow".equals(pkg);
    }
}
