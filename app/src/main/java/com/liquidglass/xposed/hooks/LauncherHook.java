package com.liquidglass.xposed.hooks;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.liquidglass.xposed.LiquidGlassConfig;
import com.liquidglass.xposed.anim.IconAnimator;
import com.liquidglass.xposed.render.GlassAttachmentHelper;
import com.liquidglass.xposed.safety.SafetyWatchdog;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class LauncherHook {

    private static final String TAG = "LiquidGlass-Launcher";
    private static final int TAG_ICON_WATCHED = 0x7F110210;

    private LauncherHook() {}

    public static void hook(XC_LoadPackage.LoadPackageParam lpparam, LiquidGlassConfig config) {
        ClassLoader cl = lpparam.classLoader;

        // 1. Crystal Liquid Glass Dock (Hotseat) — supports XOS 16, AOSP, Pixel, MIUI, OneUI
        String[] hotseatClasses = {
            "com.android.launcher3.Hotseat",
            "com.transsion.launcher3.Hotseat",
            "com.transsion.XOSLauncher.Hotseat",
            "com.miui.home.launcher.Hotseat",
            "com.sec.android.app.launcher.Hotseat"
        };

        for (String clsName : hotseatClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;

            try {
                XposedBridge.hookAllMethods(cls, "onFinishInflate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            config.reloadIfNeeded(false);
                            if (param.thisObject instanceof View) {
                                View dock = (View) param.thisObject;
                                dock.post(() -> {
                                    if (config.hookLauncherDock) {
                                        SystemUIHook.applyLiquidGlassToView(
                                            dock, config, Math.max(26, config.cornerRadiusDp)
                                        );
                                    }
                                    if (dock instanceof ViewGroup) {
                                        scanContainerIcons((ViewGroup) dock, config, 0);
                                        if (config.iconAnimations) {
                                            animateChildIconsOnAttach((ViewGroup) dock);
                                        }
                                    }
                                });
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

        // 2. QSB Search Pill in Launcher3 / XOS Launcher
        String[] qsbClasses = {
            "com.android.launcher3.qsb.QsbContainerView",
            "com.transsion.launcher3.qsb.QsbContainerView"
        };
        for (String qsbName : qsbClasses) {
            Class<?> qsbCls = XposedHelpers.findClassIfExists(qsbName, cl);
            if (qsbCls == null) continue;
            try {
                XposedBridge.hookAllMethods(qsbCls, "onFinishInflate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            config.reloadIfNeeded(false);
                            if (!config.hookLauncherDock) return;
                            if (param.thisObject instanceof View) {
                                View qsb = (View) param.thisObject;
                                qsb.post(() -> SystemUIHook.applyLiquidGlassToView(qsb, config, 999));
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

        // 3. Workspace / CellLayout containers (catches custom XOS 16 icon wrappers as pages load)
        String[] workspaceClasses = {
            "com.android.launcher3.CellLayout",
            "com.transsion.launcher3.CellLayout",
            "com.android.launcher3.ShortcutAndWidgetContainer",
            "com.transsion.launcher3.ShortcutAndWidgetContainer",
            "com.android.launcher3.Workspace",
            "com.transsion.launcher3.Workspace"
        };
        for (String wsName : workspaceClasses) {
            Class<?> wsCls = XposedHelpers.findClassIfExists(wsName, cl);
            if (wsCls == null) continue;
            try {
                XposedBridge.hookAllMethods(wsCls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (!config.glassIcons) return;
                        if (param.thisObject instanceof ViewGroup) {
                            ViewGroup vg = (ViewGroup) param.thisObject;
                            vg.postDelayed(() -> scanContainerIcons(vg, config, 0), 220L);
                        }
                    }
                });
            } catch (Throwable t) {
                SafetyWatchdog.reportHookError(TAG, t);
            }
        }

        // 4. Watery Liquid Glass Icons + Spring Touch Animations on XOS 16 & Launcher3 Icons
        String[] iconClasses = {
            "com.android.launcher3.BubbleTextView",
            "com.transsion.launcher3.BubbleTextView",
            "com.android.launcher3.folder.FolderIcon",
            "com.transsion.launcher3.folder.FolderIcon",
            "com.miui.home.launcher.ShortcutIcon",
            "com.sec.android.app.launcher.common.view.IconView"
        };

        String[] iconBindMethods = {
            "applyFromShortcutInfo",
            "applyFromApplicationInfo",
            "applyFromItemInfo",
            "applyIconAndLabel",
            "setIcon",
            "onFinishInflate",
            "onAttachedToWindow"
        };

        for (String clsName : iconClasses) {
            Class<?> iconCls = XposedHelpers.findClassIfExists(clsName, cl);
            if (iconCls == null) continue;

            for (String mName : iconBindMethods) {
                try {
                    XposedBridge.hookAllMethods(iconCls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (SafetyWatchdog.isSafeModeTripped()) return;
                            try {
                                config.reloadIfNeeded(false);
                                if (!config.glassIcons) return;
                                if (param.thisObject instanceof View) {
                                    applyWateryGlassToIconView((View) param.thisObject, config);
                                }
                            } catch (Throwable t) {
                                SafetyWatchdog.reportHookError(TAG, t);
                            }
                        }
                    });
                } catch (Throwable ignored) {
                }
            }

            try {
                XposedBridge.hookAllMethods(iconCls, "onTouchEvent", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (!config.iconAnimations) return;
                            if (param.thisObject instanceof View && param.args.length > 0 && param.args[0] instanceof MotionEvent) {
                                View icon = (View) param.thisObject;
                                MotionEvent ev = (MotionEvent) param.args[0];
                                switch (ev.getActionMasked()) {
                                    case MotionEvent.ACTION_DOWN:
                                        IconAnimator.animatePressDown(icon, config.iconAnimStyle);
                                        break;
                                    case MotionEvent.ACTION_UP:
                                        IconAnimator.animateSpringRelease(icon, config.iconAnimStyle);
                                        break;
                                    case MotionEvent.ACTION_CANCEL:
                                        IconAnimator.animateSettle(icon);
                                        break;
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

    private static void applyWateryGlassToIconView(View v, LiquidGlassConfig config) {
        if (v == null || !config.glassIcons) return;
        String cls = v.getClass().getSimpleName().toLowerCase();
        if (cls.contains("folder")) {
            GlassAttachmentHelper.attachCrystalGlass(v, config, Math.min(config.cornerRadiusDp, 22), false);
            return;
        }
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            tv.post(() -> GlassAttachmentHelper.wrapTextViewTopIcon(tv, config));
        } else if (v instanceof ImageView) {
            ImageView iv = (ImageView) v;
            iv.post(() -> GlassAttachmentHelper.wrapImageViewIcon(iv, config));
        } else if (v instanceof ViewGroup) {
            scanContainerIcons((ViewGroup) v, config, 0);
        }
    }

    private static void scanContainerIcons(ViewGroup group, LiquidGlassConfig config, int depth) {
        if (group == null || depth > 4 || !config.glassIcons) return;
        float density = group.getResources().getDisplayMetrics().density;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            if (child instanceof TextView) {
                GlassAttachmentHelper.wrapTextViewTopIcon((TextView) child, config);
                if (config.iconAnimations && !Boolean.TRUE.equals(child.getTag(TAG_ICON_WATCHED))) {
                    child.setTag(TAG_ICON_WATCHED, Boolean.TRUE);
                    IconAnimator.attachSpringTouch(child, config.iconAnimStyle);
                }
            } else if (child instanceof ImageView) {
                float wDp = child.getWidth() / Math.max(1f, density);
                float hDp = child.getHeight() / Math.max(1f, density);
                if (wDp >= 38f && wDp <= 92f && Math.abs(wDp - hDp) <= 12f) {
                    GlassAttachmentHelper.wrapImageViewIcon((ImageView) child, config);
                }
            } else if (child instanceof ViewGroup) {
                String cName = child.getClass().getSimpleName().toLowerCase();
                if (cName.contains("folder")) {
                    GlassAttachmentHelper.attachCrystalGlass(child, config, Math.min(config.cornerRadiusDp, 22), false);
                } else {
                    scanContainerIcons((ViewGroup) child, config, depth + 1);
                }
            }
        }
    }

    private static void animateChildIconsOnAttach(ViewGroup vg) {
        int idx = 0;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child instanceof ViewGroup) {
                ViewGroup inner = (ViewGroup) child;
                for (int j = 0; j < inner.getChildCount(); j++) {
                    IconAnimator.playEntranceSpring(inner.getChildAt(j), idx++);
                }
            } else if (child != null) {
                IconAnimator.playEntranceSpring(child, idx++);
            }
        }
    }
}
