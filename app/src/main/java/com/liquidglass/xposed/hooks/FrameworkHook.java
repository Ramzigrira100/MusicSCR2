package com.liquidglass.xposed.hooks;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.view.Window;

import com.liquidglass.xposed.LiquidGlassConfig;
import com.liquidglass.xposed.render.GlassAttachmentHelper;
import com.liquidglass.xposed.safety.SafetyWatchdog;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class FrameworkHook {

    private static final String TAG = "LiquidGlass-Framework";

    private FrameworkHook() {}

    public static void hook(XC_LoadPackage.LoadPackageParam lpparam, LiquidGlassConfig config) {
        hookDialogShow(lpparam.classLoader, config);
        hookAlertController(lpparam.classLoader, config);
    }

    public static void hookAppDialogs(XC_LoadPackage.LoadPackageParam lpparam, LiquidGlassConfig config) {
        hookDialogShow(lpparam.classLoader, config);
    }

    private static void hookDialogShow(ClassLoader cl, LiquidGlassConfig config) {
        try {
            XposedBridge.hookAllMethods(Dialog.class, "show", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (SafetyWatchdog.isSafeModeTripped()) return;
                    try {
                        config.reloadIfNeeded(false);
                        if (!config.hookDialogs) return;
                        if (!(param.thisObject instanceof Dialog)) return;

                        Dialog dialog = (Dialog) param.thisObject;
                        Window window = dialog.getWindow();
                        if (window != null) {
                            SystemUIHook.applyWindowBlur(window, config);
                            View decor = window.getDecorView();
                            if (decor != null) {
                                View content = decor.findViewById(android.R.id.content);
                                if (content != null) {
                                    GlassAttachmentHelper.attachCrystalGlass(content, config, config.cornerRadiusDp);
                                }
                            }
                        }
                    } catch (Throwable t) {
                        SafetyWatchdog.reportHookError(TAG, t);
                    }
                }
            });
        } catch (Throwable t) {
            SafetyWatchdog.reportHookError(TAG, t);
        }
    }

    private static void hookAlertController(ClassLoader cl, LiquidGlassConfig config) {
        Class<?> alertCls = XposedHelpers.findClassIfExists(
            "com.android.internal.app.AlertController", cl
        );
        if (alertCls == null) return;

        try {
            XposedBridge.hookAllMethods(alertCls, "setupView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (SafetyWatchdog.isSafeModeTripped()) return;
                    try {
                        config.reloadIfNeeded(false);
                        if (!config.hookDialogs) return;
                        Object windowObj = XposedHelpers.getObjectField(param.thisObject, "mWindow");
                        if (windowObj instanceof Window) {
                            Window w = (Window) windowObj;
                            SystemUIHook.applyWindowBlur(w, config);
                            Context ctx = w.getContext();
                            int parentPanelId = ctx.getResources().getIdentifier("parentPanel", "id", "android");
                            if (parentPanelId != 0) {
                                View panel = w.findViewById(parentPanelId);
                                if (panel != null) {
                                    GlassAttachmentHelper.attachCrystalGlass(panel, config, config.cornerRadiusDp);
                                }
                            }
                        }
                    } catch (Throwable t) {
                        SafetyWatchdog.reportHookError(TAG, t);
                    }
                }
            });
        } catch (Throwable t) {
            SafetyWatchdog.reportHookError(TAG, t);
        }
    }
}
