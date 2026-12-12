package com.liquidglass.xposed.hooks;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableContainer;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import com.liquidglass.xposed.LiquidGlassConfig;
import com.liquidglass.xposed.anim.IconAnimator;
import com.liquidglass.xposed.render.AdaptivePerformanceEngine;
import com.liquidglass.xposed.render.AdaptiveTintManager;
import com.liquidglass.xposed.render.GlassAttachmentHelper;
import com.liquidglass.xposed.safety.SafetyWatchdog;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class SystemUIHook {

    private static final String TAG = "LiquidGlass-SystemUI";
    private static final int TAG_CC_STYLED = 0x7F110150;
    private static final int TAG_CC_WATCHER = 0x7F110151;
    private static final int TAG_CC_LAST_SCAN = 0x7F110152;
    private static final int TAG_CC_STATE_VER = 0x7F110153;
    private static final int TAG_CC_ICON_TINTED = 0x7F110154;
    private static final int TAG_CC_ACTIVE_BRIGHT = 0x7F110155;
    private static final int TAG_CC_ROOT_HINT = 0x7F110156;
    private static final int TAG_OVERLAY_WATCHER = 0x7F110157;
    private static final int TAG_OVERLAY_LAST_SCAN = 0x7F110158;
    private static final int TAG_VOL_STYLED = 0x7F110159;
    private static final int TAG_VOL_STATE_VER = 0x7F11015A;
    private static final int TAG_SIDEBAR_STYLED = 0x7F11015B;
    private static final int TAG_SIDEBAR_STATE_VER = 0x7F11015C;
    private static final int TAG_HIERARCHY_HOOKED = 0x7F11015D;
    private static final int TAG_RES_NAME_CACHE = 0x7F11015E;
    private static final int TAG_NOTIF_STATE_VER = 0x7F11015F;
    private static final int TAG_LS_STATE_VER = 0x7F110160;
    private static final int TAG_LS_OWN_SHADER = 0x7F110161;
    private static final int[] RGB_ICON_CYCLE = new int[]{
        Color.parseColor("#FF3B5C"),
        Color.parseColor("#FF9F1C"),
        Color.parseColor("#22E58A"),
        Color.parseColor("#00E5FF"),
        Color.parseColor("#5B8CFF"),
        Color.parseColor("#E040FB")
    };
    private static int rgbCycleCounter = 0;

    private SystemUIHook() {}

    public static void hook(XC_LoadPackage.LoadPackageParam lpparam, LiquidGlassConfig config) {
        ClassLoader cl = lpparam.classLoader;

        hookNotifications(cl, config);
        hookMediaPlayer(cl, config);
        hookControlCenterAndQS(cl, config);
        hookVolumeDialog(cl, config);
        hookLockscreenShortcuts(cl, config);
        hookNotificationShadeTransparency(cl, config);
    }

    public static void hookSidebarPackage(XC_LoadPackage.LoadPackageParam lpparam, LiquidGlassConfig config) {
        if (lpparam == null || lpparam.classLoader == null || config == null) return;
        ClassLoader cl = lpparam.classLoader;

        try {
            Class<?> wmgCls = XposedHelpers.findClassIfExists("android.view.WindowManagerGlobal", cl);
            if (wmgCls != null) {
                XposedBridge.hookAllMethods(wmgCls, "addView", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (param.args == null || param.args.length < 2) return;
                            if (!(param.args[0] instanceof View) || !(param.args[1] instanceof WindowManager.LayoutParams)) return;
                            View root = (View) param.args[0];
                            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) param.args[1];
                            String title = lp.getTitle() != null ? lp.getTitle().toString().toLowerCase() : "";
                            if (title.contains("toast") || title.contains("inputmethod") || title.contains("navigationbar")) {
                                return;
                            }
                            attachOverlayWatcher(root, config, false);
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            SafetyWatchdog.reportHookError(TAG, t);
        }

        try {
            XposedBridge.hookAllMethods(Dialog.class, "show", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (SafetyWatchdog.isSafeModeTripped()) return;
                    try {
                        if (param.thisObject instanceof Dialog) {
                            Window w = ((Dialog) param.thisObject).getWindow();
                            if (w != null) {
                                applyWindowBlur(w, config);
                                View decor = w.getDecorView();
                                if (decor != null) {
                                    attachOverlayWatcher(decor, config, false);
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

        String[] sidebarClasses = {
            "com.transsion.smartpanel.ui.SmartPanelView",
            "com.transsion.smartpanel.view.SmartPanelView",
            "com.transsion.os.smartpanel.SmartPanelView",
            "com.transsion.xos.smartpanel.SmartPanelView",
            "com.transsion.sidebar.SidebarView",
            "com.transsion.smartsidebar.SmartSidebarView"
        };
        for (String clsName : sidebarClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            try {
                XposedBridge.hookAllMethods(cls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (param.thisObject instanceof View) {
                            attachOverlayWatcher((View) param.thisObject, config, false);
                        }
                    }
                });
            } catch (Throwable t) {
                SafetyWatchdog.reportHookError(TAG, t);
            }
        }
    }

    private static void hookNotifications(ClassLoader cl, LiquidGlassConfig config) {
        String[] rowClasses = {
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
            "com.android.systemui.statusbar.notification.row.MiuiExpandableNotificationRow",
            "com.android.systemui.statusbar.notification.row.ActivatableNotificationView"
        };

        for (String clsName : rowClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;

            try {
                XposedBridge.hookAllMethods(cls, "onFinishInflate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            config.reloadIfNeeded(false);
                            if (!config.hookNotifications) return;
                            if (param.thisObject instanceof View) {
                                styleNotificationRow((View) param.thisObject, config);
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (!config.hookNotifications) return;
                            if (param.thisObject instanceof View) {
                                View row = (View) param.thisObject;
                                row.post(() -> styleNotificationRow(row, config));
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "setNotificationParent", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (!config.hookNotifications) return;
                            if (param.thisObject instanceof View) {
                                styleNotificationRow((View) param.thisObject, config);
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "updateBackgroundColors", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            config.reloadIfNeeded(false);
                            if (!config.hookNotifications) return;
                            if (param.thisObject instanceof View) {
                                styleNotificationRow((View) param.thisObject, config);
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "setActualHeight", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (!config.hookNotifications) return;
                            if (param.thisObject instanceof View && param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                                View row = (View) param.thisObject;
                                if (!isChildNotificationInGroup(row)) {
                                    GlassAttachmentHelper.updateNotificationHeight(row, (Integer) param.args[0]);
                                }
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "setBackgroundTintColor", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (config.hookNotifications && param.args != null && param.args.length > 0) {
                            param.args[0] = Color.TRANSPARENT;
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "onTouchEvent", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (!config.iconAnimations) return;
                            if (param.thisObject instanceof View && param.args.length > 0 && param.args[0] instanceof MotionEvent) {
                                MotionEvent ev = (MotionEvent) param.args[0];
                                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                                    IconAnimator.animatePressDown((View) param.thisObject, "spring_bounce");
                                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                                    IconAnimator.animateSettle((View) param.thisObject);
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

        String[] bgClasses = {
            "com.android.systemui.statusbar.notification.row.NotificationBackgroundView",
            "com.android.systemui.statusbar.notification.row.MiuiNotificationBackgroundView"
        };
        for (String bgClsName : bgClasses) {
            Class<?> notifBgCls = XposedHelpers.findClassIfExists(bgClsName, cl);
            if (notifBgCls == null) continue;
            try {
                XposedBridge.hookAllMethods(notifBgCls, "setTint", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (config.hookNotifications && param.args != null && param.args.length > 0) {
                            param.args[0] = Color.TRANSPARENT;
                        }
                    }
                });
                XposedBridge.hookAllMethods(notifBgCls, "draw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (config.hookNotifications) {
                            param.setResult(null);
                        }
                    }
                });
            } catch (Throwable t) {
                SafetyWatchdog.reportHookError(TAG, t);
            }
        }
    }

    private static void styleNotificationRow(View row, LiquidGlassConfig config) {
        if (row == null) return;

        // Prevent double overlapping glass borders inside grouped notifications (e.g. Chrome group)
        if (isChildNotificationInGroup(row)) {
            if (row.getBackground() != null) {
                row.setBackground(null);
            }
            if (row.getClipToOutline()) {
                row.setClipToOutline(false);
            }
            stripOpaqueNotificationChildren(row);
            return;
        }

        int sig = config.configSignature();
        Object prevVer = row.getTag(TAG_NOTIF_STATE_VER);
        if (row.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable
            && prevVer instanceof Integer && ((Integer) prevVer) == sig) {
            return;
        }
        row.setTag(TAG_NOTIF_STATE_VER, sig);
        GlassAttachmentHelper.attachCrystalGlass(row, config, config.cornerRadiusDp, false);
        stripOpaqueNotificationChildren(row);
    }

    private static boolean isChildNotificationInGroup(View row) {
        if (row == null) return false;
        try {
            Method m = row.getClass().getMethod("isChildInGroup");
            Object res = m.invoke(row);
            if (res instanceof Boolean && (Boolean) res) return true;
        } catch (Throwable ignored) {}

        try {
            Method mParent = row.getClass().getMethod("getNotificationParent");
            if (mParent.invoke(row) != null) return true;
        } catch (Throwable ignored) {}

        ViewParent vp = row.getParent();
        for (int i = 0; i < 3 && vp != null; i++) {
            String pName = vp.getClass().getSimpleName();
            if (pName.contains("NotificationChildrenContainer") || pName.contains("ExpandableNotificationRow")) {
                return true;
            }
            vp = vp.getParent();
        }
        return false;
    }

    private static void stripOpaqueNotificationChildren(View root) {
        if (!(root instanceof ViewGroup)) return;
        ViewGroup vg = (ViewGroup) root;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child == null) continue;
            String name = child.getClass().getSimpleName();
            if (name.contains("Background") || name.contains("NotificationContentView") || name.contains("HybridNotificationView")) {
                Drawable bg = child.getBackground();
                if (bg instanceof ColorDrawable) {
                    child.setBackground(null);
                }
            }
        }
    }

    private static void hookMediaPlayer(ClassLoader cl, LiquidGlassConfig config) {
        String[] mediaClasses = {
            "com.android.systemui.media.controls.ui.controller.MediaControlPanel",
            "com.android.systemui.media.controls.ui.MediaControlPanel",
            "com.android.systemui.media.MediaControlPanel",
            "com.transsion.systemui.media.TranMediaControlPanel",
            "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaControlPanel"
        };

        for (String clsName : mediaClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            try {
                XposedBridge.hookAllMethods(cls, "bindPlayer", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (config.hookNotifications || config.hookQuickSettings) {
                            applyGlassToMediaHolder(param.thisObject, config);
                        }
                    }
                });
                XposedBridge.hookAllMethods(cls, "attachPlayer", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (config.hookNotifications || config.hookQuickSettings) {
                            applyGlassToMediaHolder(param.thisObject, config);
                        }
                    }
                });
                XposedBridge.hookAllMethods(cls, "removePlayer", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!SafetyWatchdog.isSafeModeTripped()) {
                            AdaptiveTintManager.clearMediaTint(config);
                        }
                    }
                });
            } catch (Throwable t) {
                SafetyWatchdog.reportHookError(TAG, t);
            }
        }
    }

    private static void applyGlassToMediaHolder(Object panel, LiquidGlassConfig config) {
        if (panel == null) return;
        try {
            Object holder = XposedHelpers.getObjectField(panel, "mMediaViewHolder");
            if (holder == null) return;
            Object playerViewObj = XposedHelpers.getObjectField(holder, "player");
            if (playerViewObj instanceof View) {
                View playerView = (View) playerViewObj;
                playerView.post(() -> {
                    int corner = Math.min(config.cornerRadiusDp, 28);
                    if (config.ccLensBevel) {
                        GlassAttachmentHelper.attachControlCenterGlass(playerView, config, corner, false);
                    } else {
                        GlassAttachmentHelper.attachCrystalGlass(playerView, config, corner, false);
                    }
                    stripOpaqueNotificationChildren(playerView);
                    applyControlCenterIconColor(playerView, config, false);
                });
                if (config.adaptiveTint) {
                    playerView.postDelayed(() -> {
                        try {
                            Object albumObj = XposedHelpers.getObjectField(holder, "albumView");
                            if (albumObj instanceof ImageView) {
                                AdaptiveTintManager.updateFromMediaDrawable(((ImageView) albumObj).getDrawable(), config);
                            }
                        } catch (Throwable ignored) {}
                    }, 160L);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Hooks Infinix XOS 16 / Transsion Control Center, AOSP Quick Settings, and OEM panels.
     */
    private static void hookControlCenterAndQS(ClassLoader cl, LiquidGlassConfig config) {
        // 1. Direct container & tile hooks (Infinix XOS 16 / Transsion + AOSP + HyperOS)
        String[] tileClasses = {
            "com.android.systemui.qs.tileimpl.QSTileViewImpl",
            "com.android.systemui.qs.tileimpl.QSTileBaseView",
            "com.android.systemui.settings.brightness.BrightnessSliderView",
            "com.android.systemui.settings.brightness.ToggleSliderView",
            "com.transsion.systemui.controlcenter.qs.TranQSTileView",
            "com.transsion.systemui.controlcenter.qs.QSTileView",
            "com.transsion.systemui.controlcenter.tile.BigTileView",
            "com.transsion.systemui.controlcenter.tile.SmallTileView",
            "com.transsion.systemui.controlcenter.panel.main.brightness.BrightnessSliderView",
            "com.transsion.systemui.controlcenter.panel.main.volume.VolumeSliderView",
            "com.transsion.systemui.controlcenter.volume.VolumeSliderView",
            "com.transsion.systemui.controlcenter.brightness.BrightnessSliderView",
            "com.transsion.systemui.controlcenter.slider.VolumeSliderView",
            "com.transsion.systemui.controlcenter.slider.BrightnessSliderView",
            "com.transsion.systemui.qs.TranQSTileView",
            "com.transsion.systemui.qs.XosQSTileView",
            "com.android.systemui.tran.qs.TranQSTileView",
            "com.android.systemui.qs.MiuiQSTileView",
            "com.android.systemui.controlcenter.qs.tileview.CCQSTileView",
            "com.android.systemui.controlcenter.qs.tileview.StandardTileView",
            "com.android.systemui.controlcenter.qs.tileview.MainTileView",
            "com.android.systemui.controlcenter.panel.main.brightness.BrightnessSliderView",
            "com.android.systemui.controlcenter.panel.main.volume.VolumeSliderView",
            "com.android.systemui.controlcenter.panel.main.seekbar.VolumeSeekBar",
            "com.android.systemui.controlcenter.panel.main.seekbar.BrightnessSeekBar"
        };

        for (String clsName : tileClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;

            try {
                XposedBridge.hookAllConstructors(cls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            config.reloadIfNeeded(false);
                            if (param.thisObject instanceof View) {
                                View v = (View) param.thisObject;
                                v.post(() -> styleXosOrQsTile(v, config));
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "onFinishInflate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (param.thisObject instanceof View) {
                                View v = (View) param.thisObject;
                                v.post(() -> styleXosOrQsTile(v, config));
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "handleStateChanged", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (param.thisObject instanceof View) {
                                View v = (View) param.thisObject;
                                v.post(() -> styleXosOrQsTile(v, config));
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "updateBackground", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (param.thisObject instanceof View) {
                                styleXosOrQsTile((View) param.thisObject, config);
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "setSelected", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (param.thisObject instanceof View) {
                                View v = (View) param.thisObject;
                                v.post(() -> styleXosOrQsTile(v, config));
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "setActivated", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (param.thisObject instanceof View) {
                                View v = (View) param.thisObject;
                                v.post(() -> styleXosOrQsTile(v, config));
                            }
                        } catch (Throwable t) {
                            SafetyWatchdog.reportHookError(TAG, t);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "onTouchEvent", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (!config.iconAnimations) return;
                            if (param.thisObject instanceof View && param.args.length > 0 && param.args[0] instanceof MotionEvent) {
                                handleTouchMotion((View) param.thisObject, (MotionEvent) param.args[0], config.iconAnimStyle);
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

        // 2. XOS 16 / SystemUI panel & QS containers (catches Control Center even if Transsion uses custom tile names)
        String[] panelClasses = {
            "com.android.systemui.shade.NotificationShadeWindowView",
            "com.android.systemui.statusbar.phone.NotificationShadeWindowView",
            "com.android.systemui.shade.NotificationPanelView",
            "com.android.systemui.statusbar.phone.NotificationPanelView",
            "com.android.systemui.qs.QSContainerImpl",
            "com.android.systemui.qs.QSPanel",
            "com.android.systemui.qs.QuickQSPanel",
            "com.android.systemui.qs.TileLayout",
            "com.android.systemui.qs.PagedTileLayout",
            "com.transsion.systemui.controlcenter.ControlCenterWindowView",
            "com.transsion.systemui.controlcenter.ControlCenterView",
            "com.transsion.systemui.controlcenter.ControlCenterContainer",
            "com.transsion.systemui.controlcenter.ControlCenterPanel",
            "com.transsion.systemui.controlcenter.panel.ControlCenterPanel",
            "com.transsion.systemui.controlcenter.panel.ControlCenterView",
            "com.transsion.systemui.controlcenter.panel.main.MainPanelView",
            "com.transsion.systemui.controlcenter.panel.main.ControlCenterMainView",
            "com.transsion.systemui.qs.TranQSPanel",
            "com.android.systemui.tran.controlcenter.ControlCenterView",
            "com.android.systemui.xos.controlcenter.ControlCenterView"
        };

        for (String panelClsName : panelClasses) {
            Class<?> panelCls = XposedHelpers.findClassIfExists(panelClsName, cl);
            if (panelCls == null) continue;
            try {
                XposedBridge.hookAllMethods(panelCls, "onFinishInflate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (param.thisObject instanceof View) {
                            attachControlCenterWatcher((View) param.thisObject, config);
                        }
                    }
                });
                XposedBridge.hookAllMethods(panelCls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        if (param.thisObject instanceof View) {
                            attachControlCenterWatcher((View) param.thisObject, config);
                        }
                    }
                });
            } catch (Throwable t) {
                SafetyWatchdog.reportHookError(TAG, t);
            }
        }

        // 3. Universal WindowManagerGlobal.addView fallback for standalone XOS 16 / OEM Control Center windows
        Class<?> wmgCls = XposedHelpers.findClassIfExists("android.view.WindowManagerGlobal", cl);
        if (wmgCls != null) {
            try {
                XposedBridge.hookAllMethods(wmgCls, "addView", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            if (param.args == null || param.args.length < 2) return;
                            if (!(param.args[0] instanceof View) || !(param.args[1] instanceof WindowManager.LayoutParams)) return;

                            View root = (View) param.args[0];
                            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) param.args[1];
                            String title = lp.getTitle() != null ? lp.getTitle().toString().toLowerCase() : "";
                            String clsName = root.getClass().getName().toLowerCase();

                            // Skip non-target system overlays (navigation bar, back gesture, IME, PiP, screenshots, toasts)
                            if (title.contains("navigationbar") || title.contains("edgeback")
                                || title.contains("backgesture") || title.contains("inputmethod")
                                || title.contains("toast") || title.contains("screenshot")
                                || title.contains("pip") || clsName.contains("navigationbar")) {
                                return;
                            }

                            // 1. Volume panel floating windows (compact bar & expanded Média card)
                            if (title.contains("volume") || clsName.contains("volume")) {
                                attachOverlayWatcher(root, config, true);
                                return;
                            }

                            // 2. XOS Smart Panel / Sidebar windows inside SystemUI
                            if (title.contains("smartpanel") || title.contains("sidebar")
                                || title.contains("edgepanel") || title.contains("floatwindow")
                                || clsName.contains("smartpanel") || clsName.contains("sidebar")
                                || clsName.contains("edgepanel") || clsName.contains("floatpanel")) {
                                attachOverlayWatcher(root, config, false);
                                return;
                            }

                            if (title.contains("edge")) {
                                return;
                            }

                            if (title.contains("control") || title.contains("qs") || title.contains("shade")
                                || title.contains("quick") || title.contains("statusbar")
                                || title.contains("xos") || title.contains("tran") || title.contains("panel")
                                || title.contains("systemui") || title.isEmpty()
                                || clsName.contains("control") || clsName.contains("shade")
                                || clsName.contains("qs") || clsName.contains("tran")
                                || clsName.contains("xos") || clsName.contains("panel")) {
                                if ((title.contains("control") || title.contains("qs") || title.contains("quick")
                                        || clsName.contains("control") || clsName.contains("qs"))
                                    && !title.contains("notification") && !clsName.contains("notification")) {
                                    root.setTag(TAG_CC_ROOT_HINT, Boolean.TRUE);
                                }
                                attachControlCenterWatcher(root, config);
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

    private static void attachControlCenterWatcher(View root, LiquidGlassConfig config) {
        if (root == null || Boolean.TRUE.equals(root.getTag(TAG_CC_WATCHER))) return;
        root.setTag(TAG_CC_WATCHER, Boolean.TRUE);

        final boolean[] wasShown = new boolean[]{
            root.isShown() && root.getWidth() > 0 && root.getHeight() > 0
        };
        if (wasShown[0]) {
            root.postDelayed(() -> triggerThrottledControlCenterScan(root, config, true), 220L);
        }

        // Only re-scan on real layout size changes, never during slider drags or steady frames
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (v.isShown() && (r - l) > 0 && (b - t) > 0
                && ((r - l) != (or - ol) || (b - t) != (ob - ot))) {
                triggerThrottledControlCenterScan(v, config, false);
            }
        });

        try {
            ViewTreeObserver vto = root.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                // Edge-triggered visibility detection: 3 primitive checks on steady frames (zero UI lag)
                vto.addOnPreDrawListener(() -> {
                    boolean nowShown = root.isShown() && root.getWidth() > 0 && root.getHeight() > 0;
                    if (nowShown && !wasShown[0]) {
                        wasShown[0] = true;
                        triggerThrottledControlCenterScan(root, config, true);
                        root.postDelayed(() -> triggerThrottledControlCenterScan(root, config, false), 260L);
                    } else if (!nowShown && wasShown[0]) {
                        wasShown[0] = false;
                    }
                    return true;
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void triggerThrottledControlCenterScan(View root, LiquidGlassConfig config, boolean force) {
        if (root == null || SafetyWatchdog.isSafeModeTripped()) return;
        if (!config.hookQuickSettings && !config.hookLockscreen) return;
        long now = SystemClock.uptimeMillis();
        Object prev = root.getTag(TAG_CC_LAST_SCAN);
        if (!force && prev instanceof Long && (now - (Long) prev) < 900L) {
            return;
        }
        root.setTag(TAG_CC_LAST_SCAN, now);
        config.reloadIfNeeded(false);

        int screenW = root.getResources().getDisplayMetrics().widthPixels;
        int screenH = root.getResources().getDisplayMetrics().heightPixels;
        float density = root.getResources().getDisplayMetrics().density;
        if (config.hookQuickSettings) {
            boolean initialInside = Boolean.TRUE.equals(root.getTag(TAG_CC_ROOT_HINT));
            walkAndStyleControlCenter(root, config, initialInside, 0, screenW, screenH, density);
        }
        if (config.hookLockscreen && !Boolean.TRUE.equals(root.getTag(TAG_CC_ROOT_HINT))) {
            styleLockscreenTree(root, config, false, 0, screenW, screenH, density);
        }
    }

    private static void walkAndStyleControlCenter(
        View view,
        LiquidGlassConfig config,
        boolean insideControlPanel,
        int depth,
        int screenW,
        int screenH,
        float density
    ) {
        if (view == null || depth > 22 || SafetyWatchdog.isSafeModeTripped()) return;
        if (view.getVisibility() != View.VISIBLE) return;

        String clsName = view.getClass().getSimpleName().toLowerCase();
        String fullName = view.getClass().getName().toLowerCase();

        // Never intercept notification stack, lockscreen, or status bar elements
        if ((clsName.contains("notification") && !clsName.contains("media") && !clsName.contains("shade"))
            || clsName.contains("keyguard") || clsName.contains("lockicon")
            || clsName.contains("statusbar") || clsName.contains("status_bar")) {
            return;
        }

        String resName = getResEntryNameSafe(view);
        if (resName.contains("notification_stack") || resName.contains("keyguard")
            || resName.contains("status_bar") || resName.contains("statusbar")
            || resName.contains("carrier") || resName.contains("battery")) {
            return;
        }

        boolean isControlContainer = insideControlPanel
            || clsName.contains("controlcenter") || clsName.contains("control_center")
            || clsName.contains("controlpanel") || clsName.contains("control")
            || clsName.contains("qspanel") || clsName.contains("qscontainer")
            || clsName.contains("quickqs") || clsName.contains("quicksettings")
            || clsName.contains("tilelayout") || clsName.contains("xos")
            || clsName.contains("tile") || clsName.contains("slider")
            || clsName.contains("brightness") || clsName.contains("volume")
            || clsName.contains("media") || clsName.contains("joy")
            || fullName.contains(".controlcenter.") || fullName.contains(".control.")
            || fullName.contains(".qs.") || fullName.contains(".tran.")
            || fullName.contains("com.transsion.")
            || resName.contains("control_center") || resName.contains("control_panel")
            || resName.contains("cc_") || resName.contains("qs_panel")
            || resName.contains("qs_container") || resName.contains("quick_settings")
            || resName.contains("tran_control") || resName.contains("xos_control")
            || resName.contains("qs_") || resName.contains("tile")
            || resName.contains("brightness") || resName.contains("volume")
            || resName.contains("media") || resName.contains("joy")
            || resName.contains("wifi") || resName.contains("bluetooth");

        int w = view.getWidth();
        int h = view.getHeight();
        float wDp = w / Math.max(1f, density);
        float hDp = h / Math.max(1f, density);

        // Skip fullscreen backdrops and tiny status-bar badges
        boolean isFullscreen = (w >= screenW * 0.88f && h >= screenH * 0.45f);
        boolean isTiny = (wDp < 30f || hDp < 30f);

        if (isControlContainer && !isFullscreen && !isTiny) {
            boolean matchesKeyword =
                clsName.contains("tile") || clsName.contains("slider") || clsName.contains("brightness")
                || clsName.contains("volume") || clsName.contains("media") || clsName.contains("player")
                || clsName.contains("connect") || clsName.contains("card") || clsName.contains("joy")
                || clsName.contains("seekbar") || clsName.contains("sound") || clsName.contains("audio")
                || clsName.contains("wifi") || clsName.contains("bluetooth") || clsName.contains("mobile")
                || resName.contains("tile") || resName.contains("slider") || resName.contains("brightness")
                || resName.contains("volume") || resName.contains("media") || resName.contains("joy")
                || resName.contains("wifi") || resName.contains("mobile") || resName.contains("cellular")
                || resName.contains("bluetooth") || resName.contains("airplane") || resName.contains("sound")
                || resName.contains("connect") || resName.contains("music") || resName.contains("card");

            boolean looksLikeSlider =
                clsName.contains("slider") || clsName.contains("brightness") || clsName.contains("volume")
                || clsName.contains("seekbar") || resName.contains("brightness") || resName.contains("volume")
                || (wDp >= 34f && wDp <= 105f && hDp >= 95f && hDp > wDp * 1.32f && !isMultiTileContainer(view, density));

            if (looksLikeSlider) {
                styleSliderControl(view, config);
                return;
            }

            boolean looksLikeMediaCard =
                clsName.contains("media") || clsName.contains("player") || resName.contains("media")
                || resName.contains("music") || resName.contains("player")
                || (wDp >= 120f && wDp <= 230f && hDp >= 115f && hDp <= 230f && hasAlbumOrMediaChildren(view) && !isMultiTileContainer(view, density));

            if (looksLikeMediaCard) {
                styleXosOrQsTile(view, config);
                return;
            }

            boolean isWidePillTile =
                hDp >= 42f && hDp <= 94f && wDp >= 115f && wDp >= hDp * 1.45f && !isMultiTileContainer(view, density);

            if (isWidePillTile && (matchesKeyword || view.isClickable() || hasClickableChild(view))) {
                styleXosOrQsTile(view, config);
                return;
            }

            // Check if this is an XOS 16 tile wrapper containing a circular icon button + text label underneath
            if (view instanceof ViewGroup && !isMultiTileContainer(view, density)) {
                View iconChild = findCircularIconChild((ViewGroup) view, density);
                if (iconChild != null) {
                    styleCircularControlTile(iconChild, config);
                    if (config.iconAnimations) {
                        IconAnimator.attachSpringTouch(view, config.iconAnimStyle);
                    }
                    return;
                }
            }

            // Standalone square/circular toggle button (e.g. Bluetooth / Airplane) without label below
            boolean looksLikeStandaloneCircle =
                wDp >= 42f && wDp <= 96f && Math.abs(wDp - hDp) <= 14f
                && (matchesKeyword || view.isClickable() || hasClickableChild(view))
                && !isMultiTileContainer(view, density);

            if (looksLikeStandaloneCircle) {
                styleCircularControlTile(view, config);
                return;
            }

            if (matchesKeyword && !isMultiTileContainer(view, density)) {
                styleXosOrQsTile(view, config);
                if (clsName.contains("media") || resName.contains("media")) {
                    return;
                }
            }
        }

        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                walkAndStyleControlCenter(vg.getChildAt(i), config, isControlContainer, depth + 1, screenW, screenH, density);
            }
        }
    }

    private static boolean isMultiTileContainer(View root, float density) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup vg = (ViewGroup) root;
        int largeTileChildren = 0;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            float cw = c.getWidth() / Math.max(1f, density);
            float ch = c.getHeight() / Math.max(1f, density);
            if (cw >= 40f && ch >= 40f && (c.isClickable() || c instanceof ViewGroup)) {
                largeTileChildren++;
                if (largeTileChildren >= 2) {
                    // Two distinct large clickable/tile containers (e.g. row of tiles) => container, not single tile
                    // Exception: a single vertical circular-icon + label has only 1 large square child and 1 TextView
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasClickableChild(View root) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup vg = (ViewGroup) root;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c != null && c.getVisibility() == View.VISIBLE && c.isClickable()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAlbumOrMediaChildren(View root) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup vg = (ViewGroup) root;
        int imgCount = 0;
        int txtCount = 0;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            if (c instanceof ImageView) imgCount++;
            else if (c instanceof TextView) txtCount++;
            else if (c instanceof ViewGroup) {
                ViewGroup inner = (ViewGroup) c;
                for (int j = 0; j < inner.getChildCount(); j++) {
                    View ic = inner.getChildAt(j);
                    if (ic instanceof ImageView) imgCount++;
                    else if (ic instanceof TextView) txtCount++;
                }
            }
        }
        return imgCount >= 2 && txtCount >= 1;
    }

    private static View findCircularIconChild(ViewGroup group, float density) {
        TextView labelView = null;
        View candidateIcon = null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View c = group.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            if (c instanceof TextView) {
                labelView = (TextView) c;
            } else {
                float cw = c.getWidth() / Math.max(1f, density);
                float ch = c.getHeight() / Math.max(1f, density);
                if (cw >= 38f && cw <= 94f && Math.abs(cw - ch) <= 14f) {
                    candidateIcon = c;
                }
            }
        }
        if (labelView == null || candidateIcon == null) return null;
        // Require the icon to sit ABOVE the label (vertical QS tile), never beside it (horizontal pill)
        if (labelView.getTop() < candidateIcon.getBottom() - (10f * density)) {
            return null;
        }
        return candidateIcon;
    }

    private static void styleSliderControl(View v, LiquidGlassConfig config) {
        if (v == null || !config.hookQuickSettings) return;
        int stateKey = config.configSignature() ^ 0x4100;
        Object prev = v.getTag(TAG_CC_STATE_VER);
        if (v.getForeground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable
            && prev instanceof Integer && ((Integer) prev) == stateKey) {
            return;
        }
        v.setTag(TAG_CC_STATE_VER, stateKey);
        int sliderCorner = config.ccLensBevel ? 999 : Math.min(Math.max(config.cornerRadiusDp, 28), 34);
        GlassAttachmentHelper.attachCrystalGlassForeground(v, config, sliderCorner, config.ccLensBevel);
        applyControlCenterIconColor(v, config, false);
        if (config.iconAnimations) {
            IconAnimator.attachSpringTouch(v, config.iconAnimStyle);
        }
    }

    private static void styleCircularControlTile(View v, LiquidGlassConfig config) {
        if (v == null || !config.hookQuickSettings) return;
        boolean hasGlass = (v.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable);
        boolean parentActive = (v.getParent() instanceof View)
            && (((View) v.getParent()).isActivated() || ((View) v.getParent()).isSelected());
        boolean detectedBright = isBrightSolidBackground(v.getBackground(), v) || hasBrightCircleChild(v);
        if (!(v.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable)) {
            v.setTag(TAG_CC_ACTIVE_BRIGHT, detectedBright ? Boolean.TRUE : Boolean.FALSE);
        } else if (detectedBright) {
            v.setTag(TAG_CC_ACTIVE_BRIGHT, Boolean.TRUE);
        }
        boolean activeBright = v.isActivated() || v.isSelected() || parentActive
            || detectedBright || Boolean.TRUE.equals(v.getTag(TAG_CC_ACTIVE_BRIGHT));
        int stateKey = config.configSignature() ^ (activeBright ? 1 : 0);
        Object prev = v.getTag(TAG_CC_STATE_VER);
        if (hasGlass && prev instanceof Integer && ((Integer) prev) == stateKey && Boolean.TRUE.equals(v.getTag(TAG_CC_STYLED))) {
            return;
        }
        v.setTag(TAG_CC_STYLED, Boolean.TRUE);
        v.setTag(TAG_CC_STATE_VER, stateKey);

        if (config.ccLensBevel) {
            stripBrightCircleLayers(v, v.getWidth(), v.getHeight());
            GlassAttachmentHelper.attachControlCenterGlass(v, config, 999, activeBright);
        } else if (activeBright) {
            GlassAttachmentHelper.attachCrystalGlassForeground(v, config, 999, false);
        } else {
            GlassAttachmentHelper.attachCrystalGlass(v, config, 999, false);
        }
        applyControlCenterIconColor(v, config, activeBright);
        if (config.iconAnimations) {
            IconAnimator.attachSpringTouch(v, config.iconAnimStyle);
        }
    }

    private static void styleXosOrQsTile(View v, LiquidGlassConfig config) {
        if (v == null || !config.hookQuickSettings) return;
        float density = v.getResources().getDisplayMetrics().density;
        float wDp = v.getWidth() / Math.max(1f, density);
        float hDp = v.getHeight() / Math.max(1f, density);

        String cls = v.getClass().getSimpleName().toLowerCase();
        String res = getResEntryNameSafe(v);
        if (cls.contains("slider") || cls.contains("brightness") || cls.contains("volume")
            || cls.contains("seekbar") || res.contains("brightness") || res.contains("volume")) {
            styleSliderControl(v, config);
            return;
        }

        if (v instanceof ViewGroup) {
            float wDpCheck = v.getWidth() / Math.max(1f, density);
            float hDpCheck = v.getHeight() / Math.max(1f, density);
            if (!(hDpCheck >= 42f && hDpCheck <= 94f && wDpCheck >= 115f && wDpCheck >= hDpCheck * 1.45f)) {
                View iconChild = findCircularIconChild((ViewGroup) v, density);
                if (iconChild != null) {
                    styleCircularControlTile(iconChild, config);
                    if (config.iconAnimations) {
                        IconAnimator.attachSpringTouch(v, config.iconAnimStyle);
                    }
                    return;
                }
            }
        }

        if (wDp >= 36f && wDp <= 94f && Math.abs(wDp - hDp) <= 14f) {
            styleCircularControlTile(v, config);
            return;
        }

        boolean isCapsulePill = hDp > 28f && hDp <= 94f && wDp >= hDp * 1.45f;
        int corner = isCapsulePill ? 999 : Math.min(config.cornerRadiusDp, 28);
        boolean activeBright = v.isActivated() || v.isSelected() || isBrightSolidBackground(v.getBackground(), v) || hasBrightCircleChild(v);
        int stateKey = config.configSignature() ^ (activeBright ? 0x2201 : 0x2200) ^ corner;
        Object prev = v.getTag(TAG_CC_STATE_VER);
        if (v.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable
            && prev instanceof Integer && ((Integer) prev) == stateKey) {
            return;
        }
        v.setTag(TAG_CC_STATE_VER, stateKey);
        if (config.ccLensBevel) {
            stripBrightCircleLayers(v, v.getWidth(), v.getHeight());
            GlassAttachmentHelper.attachControlCenterGlass(v, config, corner, activeBright);
        } else {
            GlassAttachmentHelper.attachCrystalGlass(v, config, corner, false);
        }
        applyControlCenterIconColor(v, config, activeBright);
        if (config.iconAnimations) {
            IconAnimator.attachSpringTouch(v, config.iconAnimStyle);
        }
    }

    private static void stripBrightCircleLayers(View root, int parentW, int parentH) {
        if (root == null) return;
        try {
            if (isBrightSolidBackground(root.getBackground(), root)) {
                root.setBackgroundTintList(null);
            }
            if (root instanceof ImageView) {
                Drawable d = ((ImageView) root).getDrawable();
                if (d instanceof LayerDrawable) {
                    LayerDrawable ld = (LayerDrawable) d;
                    if (ld.getNumberOfLayers() >= 2 && isBrightSolidBackground(ld.getDrawable(0), null)) {
                        ld.getDrawable(0).setAlpha(0);
                    }
                }
            }
            if (root instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) root;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    View c = vg.getChildAt(i);
                    if (c == null || c instanceof TextView) continue;
                    boolean sameSizeAsCircle = parentW > 0 && parentH > 0
                        && c.getWidth() >= parentW * 0.72f && c.getHeight() >= parentH * 0.72f;
                    if (sameSizeAsCircle) {
                        if (isBrightSolidBackground(c.getBackground(), c)) {
                            c.setBackground(null);
                            c.setBackgroundTintList(null);
                        }
                        if (c instanceof ImageView) {
                            Drawable cd = ((ImageView) c).getDrawable();
                            if (cd instanceof ColorDrawable || (cd instanceof GradientDrawable && isBrightSolidBackground(cd, null))) {
                                ((ImageView) c).setImageDrawable(null);
                            } else if (cd instanceof LayerDrawable) {
                                LayerDrawable ld = (LayerDrawable) cd;
                                if (ld.getNumberOfLayers() >= 2 && isBrightSolidBackground(ld.getDrawable(0), null)) {
                                    ld.getDrawable(0).setAlpha(0);
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static boolean hasBrightCircleChild(View root) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup vg = (ViewGroup) root;
        int pw = root.getWidth();
        int ph = root.getHeight();
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c == null || c instanceof TextView) continue;
            boolean sameSize = pw <= 0 || (c.getWidth() >= pw * 0.70f && c.getHeight() >= ph * 0.70f);
            if (sameSize && isBrightSolidBackground(c.getBackground(), c)) {
                return true;
            }
            if (c instanceof ImageView) {
                Drawable cd = ((ImageView) c).getDrawable();
                if (cd instanceof LayerDrawable) {
                    LayerDrawable ld = (LayerDrawable) cd;
                    if (ld.getNumberOfLayers() >= 2 && isBrightSolidBackground(ld.getDrawable(0), null)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void applyControlCenterIconColor(View root, LiquidGlassConfig config, boolean activeBright) {
        if (root == null || config == null) return;
        String mode = config.ccIconColor != null ? config.ccIconColor : "original";
        if ("original".equals(mode)) {
            clearModuleIconTint(root);
            if (activeBright && config.ccLensBevel) {
                liftDarkIconContrast(root);
            }
            return;
        }

        int targetRgb = resolveCcIconColorRgb(mode, config);
        int finalColor = activeBright
            ? targetRgb
            : Color.argb(220, mixRgb(255, Color.red(targetRgb), 0.72f), mixRgb(255, Color.green(targetRgb), 0.72f), mixRgb(255, Color.blue(targetRgb), 0.72f));
        tintIconViewsRecursive(root, finalColor);
    }

    private static int resolveCcIconColorRgb(String mode, LiquidGlassConfig config) {
        if ("adaptive".equals(mode)) {
            return config.adaptiveColorRgb != 0 ? config.adaptiveColorRgb : Color.parseColor("#38BDF8");
        }
        if ("custom_rgb".equals(mode)) {
            return config.customColorRgb;
        }
        if ("rgb_prism".equals(mode)) {
            return RGB_ICON_CYCLE[(rgbCycleCounter++) % RGB_ICON_CYCLE.length];
        }
        switch (mode) {
            case "white":
                return Color.parseColor("#F8FAFC");
            case "crimson":
                return Color.parseColor("#F43F5E");
            case "coral":
                return Color.parseColor("#FB7185");
            case "cyan":
                return Color.parseColor("#00E5FF");
            case "cobalt":
                return Color.parseColor("#3B82F6");
            case "indigo":
                return Color.parseColor("#818CF8");
            case "azure":
                return Color.parseColor("#38BDF8");
            case "rose":
                return Color.parseColor("#F472B6");
            case "emerald":
                return Color.parseColor("#34D399");
            case "mint":
                return Color.parseColor("#2DD4BF");
            case "amber":
                return Color.parseColor("#FBBF24");
            case "amethyst":
                return Color.parseColor("#C084FC");
            default:
                return Color.parseColor("#F8FAFC");
        }
    }

    private static int mixRgb(int a, int b, float t) {
        return Math.max(0, Math.min(255, Math.round(a * (1f - t) + b * t)));
    }

    private static void tintIconViewsRecursive(View root, int color) {
        if (root == null) return;
        String cls = root.getClass().getSimpleName().toLowerCase();
        String res = getResEntryNameSafe(root);
        if (cls.contains("album") || res.contains("album") || res.contains("artwork") || res.contains("cover")) {
            return;
        }
        if (root instanceof ImageView) {
            ImageView iv = (ImageView) root;
            float density = iv.getResources().getDisplayMetrics().density;
            float wDp = iv.getWidth() / Math.max(1f, density);
            float hDp = iv.getHeight() / Math.max(1f, density);
            // Skip large album-art / background ImageViews
            if (wDp > 46f || hDp > 46f) return;
            try {
                iv.setColorFilter(color, PorterDuff.Mode.SRC_IN);
                iv.setTag(TAG_CC_ICON_TINTED, Boolean.TRUE);
            } catch (Throwable ignored) {}
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                tintIconViewsRecursive(vg.getChildAt(i), color);
            }
        }
    }

    private static void clearModuleIconTint(View root) {
        if (root == null) return;
        if (root instanceof ImageView) {
            ImageView iv = (ImageView) root;
            if (Boolean.TRUE.equals(iv.getTag(TAG_CC_ICON_TINTED))) {
                try {
                    iv.clearColorFilter();
                    iv.setTag(TAG_CC_ICON_TINTED, Boolean.FALSE);
                } catch (Throwable ignored) {}
            }
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                clearModuleIconTint(vg.getChildAt(i));
            }
        }
    }

    private static void liftDarkIconContrast(View root) {
        if (root == null) return;
        if (root instanceof ImageView) {
            ImageView iv = (ImageView) root;
            float density = iv.getResources().getDisplayMetrics().density;
            float wDp = iv.getWidth() / Math.max(1f, density);
            float hDp = iv.getHeight() / Math.max(1f, density);
            if (wDp <= 46f && hDp <= 46f) {
                try {
                    ColorStateList tintList = iv.getImageTintList();
                    if (tintList != null) {
                        int c = tintList.getDefaultColor();
                        double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
                        if (lum < 0.40) {
                            iv.setColorFilter(Color.parseColor("#F8FAFC"), PorterDuff.Mode.SRC_IN);
                            iv.setTag(TAG_CC_ICON_TINTED, Boolean.TRUE);
                        }
                    }
                } catch (Throwable ignored) {}
            }
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                liftDarkIconContrast(vg.getChildAt(i));
            }
        }
    }

    private static boolean isBrightSolidBackground(Drawable d, View view) {
        if (view != null) {
            ColorStateList tintList = view.getBackgroundTintList();
            if (tintList != null) {
                int c = tintList.getDefaultColor();
                if (Color.alpha(c) > 120) {
                    double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
                    if (lum > 0.55) return true;
                }
            }
        }
        if (d == null || d instanceof com.liquidglass.xposed.render.LiquidGlassDrawable
            || d instanceof android.graphics.drawable.VectorDrawable) {
            return false;
        }
        if (d instanceof ColorDrawable) {
            int c = ((ColorDrawable) d).getColor();
            if (Color.alpha(c) > 120) {
                double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
                return lum > 0.55;
            }
        } else if (d instanceof GradientDrawable) {
            GradientDrawable gd = (GradientDrawable) d;
            ColorStateList colors = gd.getColor();
            if (colors != null) {
                int c = colors.getDefaultColor();
                if (Color.alpha(c) > 120) {
                    double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
                    return lum > 0.55;
                }
            }
            int[] arr = gd.getColors();
            if (arr != null && arr.length > 0) {
                int c = arr[0];
                if (Color.alpha(c) > 120) {
                    double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
                    if (lum > 0.55) return true;
                }
            }
        } else if (d instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) d;
            if (ld.getNumberOfLayers() > 0) {
                return isBrightSolidBackground(ld.getDrawable(0), null);
            }
        } else if (d instanceof InsetDrawable) {
            return isBrightSolidBackground(((InsetDrawable) d).getDrawable(), null);
        } else if (d instanceof RippleDrawable) {
            RippleDrawable rd = (RippleDrawable) d;
            for (int i = 0; i < rd.getNumberOfLayers(); i++) {
                if (isBrightSolidBackground(rd.getDrawable(i), null)) return true;
            }
        } else if (d instanceof DrawableContainer) {
            return isBrightSolidBackground(d.getCurrent(), null);
        } else if (d instanceof ShapeDrawable || d instanceof StateListDrawable) {
            return isBrightSolidBackground(d.getCurrent(), null);
        }
        return false;
    }

    private static String getResEntryNameSafe(View v) {
        if (v == null || v.getId() == View.NO_ID) return "";
        Object cached = v.getTag(TAG_RES_NAME_CACHE);
        if (cached instanceof String) return (String) cached;
        String resolved = "";
        try {
            resolved = v.getResources().getResourceEntryName(v.getId()).toLowerCase();
        } catch (Throwable ignored) {}
        v.setTag(TAG_RES_NAME_CACHE, resolved);
        return resolved;
    }

    private static void handleTouchMotion(View v, MotionEvent ev, String animStyle) {
        if (v == null || ev == null) return;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                IconAnimator.animatePressDown(v, animStyle);
                break;
            case MotionEvent.ACTION_UP:
                IconAnimator.animateSpringRelease(v, animStyle);
                break;
            case MotionEvent.ACTION_CANCEL:
                IconAnimator.animateSettle(v);
                break;
        }
    }

    private static void hookVolumeDialog(ClassLoader cl, LiquidGlassConfig config) {
        String[] volumeClasses = {
            "com.android.systemui.volume.VolumeDialogImpl",
            "com.android.systemui.volume.MiuiVolumeDialogImpl",
            "com.transsion.systemui.volume.TranVolumeDialogImpl",
            "com.transsion.systemui.volume.VolumeDialogImpl",
            "com.transsion.systemui.volume.VolumeDialog"
        };
        for (String clsName : volumeClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            String[] methods = {"initDialog", "showH", "show", "updateRowsH"};
            for (String mName : methods) {
                try {
                    XposedBridge.hookAllMethods(cls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (SafetyWatchdog.isSafeModeTripped()) return;
                            try {
                                config.reloadIfNeeded(false);
                                if (!config.hookVolumePanel) return;
                                Object dialogObj = XposedHelpers.getObjectField(param.thisObject, "mDialog");
                                if (dialogObj instanceof Dialog) {
                                    Window w = ((Dialog) dialogObj).getWindow();
                                    applyWindowBlur(w, config);
                                }
                                Object dialogViewObj = XposedHelpers.getObjectField(param.thisObject, "mDialogView");
                                if (dialogViewObj instanceof View) {
                                    View dv = (View) dialogViewObj;
                                    attachOverlayWatcher(dv, config, true);
                                    dv.post(() -> triggerOverlayScan(dv, config, true, true));
                                }
                            } catch (Throwable t) {
                                SafetyWatchdog.reportHookError(TAG, t);
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void attachOverlayWatcher(View root, LiquidGlassConfig config, boolean isVolume) {
        if (root == null || Boolean.TRUE.equals(root.getTag(TAG_OVERLAY_WATCHER))) return;
        root.setTag(TAG_OVERLAY_WATCHER, Boolean.TRUE);

        final boolean[] wasShown = new boolean[]{
            root.isShown() && root.getWidth() > 0 && root.getHeight() > 0
        };
        if (wasShown[0]) {
            root.postDelayed(() -> triggerOverlayScan(root, config, isVolume, true), 120L);
        }

        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (v.isShown() && (r - l) > 0 && (b - t) > 0
                && ((r - l) != (or - ol) || (b - t) != (ob - ot))) {
                triggerOverlayScan(v, config, isVolume, false);
            }
        });

        try {
            ViewTreeObserver vto = root.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.addOnPreDrawListener(() -> {
                    boolean nowShown = root.isShown() && root.getWidth() > 0 && root.getHeight() > 0;
                    if (nowShown && !wasShown[0]) {
                        wasShown[0] = true;
                        triggerOverlayScan(root, config, isVolume, true);
                        root.postDelayed(() -> triggerOverlayScan(root, config, isVolume, false), 220L);
                    } else if (!nowShown && wasShown[0]) {
                        wasShown[0] = false;
                    }
                    return true;
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void triggerOverlayScan(View root, LiquidGlassConfig config, boolean isVolume, boolean force) {
        if (root == null || SafetyWatchdog.isSafeModeTripped()) return;
        if (isVolume && !config.hookVolumePanel) return;
        if (!isVolume && !config.hookQuickSettings && !config.glassIcons) return;

        long now = SystemClock.uptimeMillis();
        Object prev = root.getTag(TAG_OVERLAY_LAST_SCAN);
        if (!force && prev instanceof Long && (now - (Long) prev) < 350L) {
            return;
        }
        root.setTag(TAG_OVERLAY_LAST_SCAN, now);
        config.reloadIfNeeded(false);

        int screenW = root.getResources().getDisplayMetrics().widthPixels;
        int screenH = root.getResources().getDisplayMetrics().heightPixels;
        float density = root.getResources().getDisplayMetrics().density;

        if (isVolume) {
            styleVolumeDialogTree(root, config, false, 0, screenW, screenH, density);
        } else {
            styleSidebarTree(root, config, false, 0, screenW, screenH, density);
        }
    }

    private static void styleVolumeDialogTree(
        View view,
        LiquidGlassConfig config,
        boolean cardStyled,
        int depth,
        int screenW,
        int screenH,
        float density
    ) {
        if (view == null || depth > 14 || SafetyWatchdog.isSafeModeTripped()) return;
        if (view.getVisibility() != View.VISIBLE) return;

        int w = view.getWidth();
        int h = view.getHeight();
        float wDp = w / Math.max(1f, density);
        float hDp = h / Math.max(1f, density);
        if (wDp < 24f || hDp < 24f) return;

        String clsName = view.getClass().getSimpleName().toLowerCase();
        String resName = getResEntryNameSafe(view);
        boolean isFullscreen = (w >= screenW * 0.88f && h >= screenH * 0.45f);

        // 1. Vertical Volume Sliders (both compact single bar & 4 expanded sliders)
        boolean looksLikeVerticalSlider =
            wDp >= 32f && wDp <= 104f && hDp >= 95f && hDp > wDp * 1.32f
            && !isMultiSliderContainer(view, density)
            && !containsVerticalSliderChild(view, density)
            && !resName.contains("caption") && !resName.contains("odi");

        if (looksLikeVerticalSlider) {
            int sig = config.configSignature();
            Object prevVer = view.getTag(TAG_VOL_STATE_VER);
            if (!(view.getForeground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable)
                || !(prevVer instanceof Integer) || ((Integer) prevVer) != sig) {
                view.setTag(TAG_VOL_STYLED, Boolean.TRUE);
                view.setTag(TAG_VOL_STATE_VER, sig);
                GlassAttachmentHelper.attachCrystalGlassForeground(view, config, 999, config.ccLensBevel);
                if (config.iconAnimations) {
                    IconAnimator.attachSpringTouch(view, config.iconAnimStyle);
                }
            }
            return;
        }

        // 2. Expanded "Média" outer card container (wraps the 4 vertical sliders)
        boolean nextCardStyled = cardStyled;
        if (!cardStyled && !isFullscreen && wDp >= 135f && hDp >= 135f) {
            boolean hasVisibleBg = hasNonTransparentBackground(view);
            boolean looksLikeExpandedCard = hasVisibleBg
                || clsName.contains("card") || clsName.contains("panel") || clsName.contains("dialog")
                || resName.contains("dialog_view") || resName.contains("volume_dialog")
                || resName.contains("expand") || resName.contains("card");
            if (looksLikeExpandedCard && countVerticalSliders(view, density) >= 2) {
                int cardCorner = Math.min(Math.max(config.cornerRadiusDp, 24), 28);
                int sig = config.configSignature() ^ 0x5601;
                Object prevVer = view.getTag(TAG_VOL_STATE_VER);
                if (!(view.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable)
                    || !(prevVer instanceof Integer) || ((Integer) prevVer) != sig) {
                    view.setTag(TAG_VOL_STYLED, Boolean.TRUE);
                    view.setTag(TAG_VOL_STATE_VER, sig);
                    GlassAttachmentHelper.attachControlCenterGlass(view, config, cardCorner, false);
                }
                nextCardStyled = true;
            }
        }

        // 3. Compact floating pill below slider (live captions / expand button)
        boolean looksLikeFloatingPill = !isFullscreen
            && wDp >= 34f && wDp <= 104f && hDp >= 26f && hDp <= 72f
            && (view.isClickable() || clsName.contains("button") || resName.contains("odi")
                || resName.contains("caption") || resName.contains("settings") || resName.contains("ringer"))
            && !(view.getParent() instanceof View && isVerticalSliderCandidate((View) view.getParent(), density));

        if (looksLikeFloatingPill && !nextCardStyled) {
            int sig = config.configSignature() ^ 0x5602;
            Object prevVer = view.getTag(TAG_VOL_STATE_VER);
            if (!(view.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable)
                || !(prevVer instanceof Integer) || ((Integer) prevVer) != sig) {
                view.setTag(TAG_VOL_STYLED, Boolean.TRUE);
                view.setTag(TAG_VOL_STATE_VER, sig);
                GlassAttachmentHelper.attachControlCenterGlass(view, config, 999, false);
                if (config.iconAnimations) {
                    IconAnimator.attachSpringTouch(view, config.iconAnimStyle);
                }
            }
            return;
        }

        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                styleVolumeDialogTree(vg.getChildAt(i), config, nextCardStyled, depth + 1, screenW, screenH, density);
            }
        }
    }

    private static boolean isVerticalSliderCandidate(View v, float density) {
        if (v == null) return false;
        float wDp = v.getWidth() / Math.max(1f, density);
        float hDp = v.getHeight() / Math.max(1f, density);
        return wDp >= 32f && wDp <= 104f && hDp >= 95f && hDp > wDp * 1.32f;
    }

    private static int countVerticalSliders(View root, float density) {
        if (!(root instanceof ViewGroup)) return 0;
        int count = 0;
        ViewGroup vg = (ViewGroup) root;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            if (isVerticalSliderCandidate(c, density) && !isMultiSliderContainer(c, density)) {
                count++;
            } else if (c instanceof ViewGroup) {
                count += countVerticalSliders(c, density);
            }
            if (count >= 2) return count;
        }
        return count;
    }

    private static boolean isMultiSliderContainer(View root, float density) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup vg = (ViewGroup) root;
        int sliderChildren = 0;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c != null && c.getVisibility() == View.VISIBLE && isVerticalSliderCandidate(c, density)) {
                sliderChildren++;
                if (sliderChildren >= 2) return true;
            }
        }
        return false;
    }

    private static boolean containsVerticalSliderChild(View root, float density) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup vg = (ViewGroup) root;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            if (isVerticalSliderCandidate(c, density) || containsVerticalSliderChild(c, density)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNonTransparentBackground(View view) {
        if (view == null) return false;
        Drawable bg = view.getBackground();
        if (bg == null || bg instanceof com.liquidglass.xposed.render.LiquidGlassDrawable) {
            return false;
        }
        if (bg instanceof ColorDrawable) {
            return Color.alpha(((ColorDrawable) bg).getColor()) > 0;
        }
        return true;
    }

    private static void styleSidebarTree(
        View view,
        LiquidGlassConfig config,
        boolean panelStyled,
        int depth,
        int screenW,
        int screenH,
        float density
    ) {
        if (view == null || depth > 14 || SafetyWatchdog.isSafeModeTripped()) return;
        if (view.getVisibility() != View.VISIBLE) return;

        int w = view.getWidth();
        int h = view.getHeight();
        float wDp = w / Math.max(1f, density);
        float hDp = h / Math.max(1f, density);
        if (wDp < 18f || hDp < 18f) return;

        String clsName = view.getClass().getSimpleName().toLowerCase();
        String resName = getResEntryNameSafe(view);
        boolean isFullscreen = (w >= screenW * 0.88f && h >= screenH * 0.45f);

        // 1. Tall floating Smart Panel capsule (right-edge dock capsule)
        boolean nextPanelStyled = panelStyled;
        if (!panelStyled && !isFullscreen && wDp >= 48f && wDp <= 165f && hDp >= 200f && hDp > wDp * 1.9f) {
            boolean hasVisibleBg = hasNonTransparentBackground(view)
                || (!clsName.contains("decor") && (clsName.contains("panel") || clsName.contains("sidebar")
                    || clsName.contains("card") || clsName.contains("container")
                    || resName.contains("panel") || resName.contains("sidebar") || resName.contains("root")));
            if (hasVisibleBg) {
                int capsuleCorner = Math.max(28, config.cornerRadiusDp);
                int sig = config.configSignature() ^ 0x5B01;
                Object prevVer = view.getTag(TAG_SIDEBAR_STATE_VER);
                if (!(view.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable)
                    || !(prevVer instanceof Integer) || ((Integer) prevVer) != sig) {
                    view.setTag(TAG_SIDEBAR_STYLED, Boolean.TRUE);
                    view.setTag(TAG_SIDEBAR_STATE_VER, sig);
                    GlassAttachmentHelper.attachControlCenterGlass(view, config, capsuleCorner, false);
                }
                nextPanelStyled = true;
            }
        }

        // 2. Bottom 4-square "All Apps" pill button inside sidebar
        boolean looksLikeBottomGridButton =
            wDp >= 36f && wDp <= 115f && hDp >= 26f && hDp <= 70f
            && (view.isClickable() || hasClickableChild(view) || resName.contains("all") || resName.contains("more") || resName.contains("edit"))
            && !hasTextLabelChild(view);

        if (looksLikeBottomGridButton && nextPanelStyled) {
            int sig = config.configSignature() ^ 0x5B02;
            Object prevVer = view.getTag(TAG_SIDEBAR_STATE_VER);
            if (!(view.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable)
                || !(prevVer instanceof Integer) || ((Integer) prevVer) != sig) {
                view.setTag(TAG_SIDEBAR_STYLED, Boolean.TRUE);
                view.setTag(TAG_SIDEBAR_STATE_VER, sig);
                GlassAttachmentHelper.attachControlCenterGlass(view, config, 999, false);
                if (config.iconAnimations) {
                    IconAnimator.attachSpringTouch(view, config.iconAnimStyle);
                }
            }
            return;
        }

        // 3. Sidebar App & Tool Icons -> wrap in LiquidGlassIconDrawable (matching homescreen icons)
        if (view instanceof ImageView) {
            if (wDp >= 32f && wDp <= 78f && hDp >= 32f && hDp <= 78f && Math.abs(wDp - hDp) <= 14f) {
                GlassAttachmentHelper.wrapImageViewIcon((ImageView) view, config);
                if (config.iconAnimations) {
                    View touchTarget = findClickableParent(view);
                    IconAnimator.attachSpringTouch(touchTarget != null ? touchTarget : view, config.iconAnimStyle);
                }
            }
            return;
        }

        if (view instanceof TextView) {
            GlassAttachmentHelper.wrapTextViewTopIcon((TextView) view, config);
            if (config.iconAnimations && view.isClickable()) {
                IconAnimator.attachSpringTouch(view, config.iconAnimStyle);
            }
            return;
        }

        // Watch dynamic RecyclerView / ScrollView additions when user scrolls the sidebar
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            if ((clsName.contains("recycler") || clsName.contains("listview") || clsName.contains("scroll"))
                && !Boolean.TRUE.equals(vg.getTag(TAG_HIERARCHY_HOOKED))) {
                vg.setTag(TAG_HIERARCHY_HOOKED, Boolean.TRUE);
                vg.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(View parent, View child) {
                        if (child != null && !SafetyWatchdog.isSafeModeTripped()) {
                            child.post(() -> {
                                int sw = child.getResources().getDisplayMetrics().widthPixels;
                                int sh = child.getResources().getDisplayMetrics().heightPixels;
                                float d = child.getResources().getDisplayMetrics().density;
                                styleSidebarTree(child, config, true, depth + 1, sw, sh, d);
                            });
                        }
                    }

                    @Override
                    public void onChildViewRemoved(View parent, View child) {}
                });
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                styleSidebarTree(vg.getChildAt(i), config, nextPanelStyled, depth + 1, screenW, screenH, density);
            }
        }
    }

    private static boolean hasTextLabelChild(View v) {
        if (v instanceof TextView) return true;
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup vg = (ViewGroup) v;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c instanceof TextView && c.getVisibility() == View.VISIBLE) {
                return true;
            }
        }
        return false;
    }

    private static View findClickableParent(View v) {
        ViewParent p = v.getParent();
        for (int i = 0; i < 3 && p instanceof View; i++) {
            View pv = (View) p;
            if (pv.isClickable()) return pv;
            p = pv.getParent();
        }
        return null;
    }

    private static void hookLockscreenShortcuts(ClassLoader cl, LiquidGlassConfig config) {
        String[] lockClasses = {
            "com.android.systemui.statusbar.KeyguardAffordanceView",
            "com.android.systemui.animation.view.LaunchableImageView",
            "com.android.systemui.statusbar.phone.KeyguardBottomAreaView",
            "com.transsion.systemui.keyguard.TranKeyguardBottomAreaView",
            "com.android.systemui.keyguard.ui.view.KeyguardRootView",
            "com.android.keyguard.KeyguardClockSwitch",
            "com.android.keyguard.KeyguardSliceView",
            "com.transsion.systemui.keyguard.TranKeyguardClockView",
            "com.android.systemui.keyguard.ui.binder.KeyguardBottomAreaViewBinder"
        };
        for (String clsName : lockClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            String[] hookMethods = {"onFinishInflate", "onAttachedToWindow"};
            for (String mName : hookMethods) {
                try {
                    XposedBridge.hookAllMethods(cls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (SafetyWatchdog.isSafeModeTripped()) return;
                            try {
                                config.reloadIfNeeded(false);
                                if (!config.hookLockscreen) return;
                                if (param.thisObject instanceof View) {
                                    View v = (View) param.thisObject;
                                    v.post(() -> styleLockscreenSingleHookedView(v, config));
                                }
                            } catch (Throwable t) {
                                SafetyWatchdog.reportHookError(TAG, t);
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void styleLockscreenSingleHookedView(View v, LiquidGlassConfig config) {
        if (v == null || !config.hookLockscreen || v.getVisibility() != View.VISIBLE) return;
        String cls = v.getClass().getSimpleName().toLowerCase();
        String res = getResEntryNameSafe(v);
        // Never touch QS/Control Center LaunchableImageView outside keyguard
        if (cls.contains("launchable") && !isInsideKeyguardHierarchy(v)) {
            return;
        }
        int sw = v.getResources().getDisplayMetrics().widthPixels;
        int sh = v.getResources().getDisplayMetrics().heightPixels;
        float d = v.getResources().getDisplayMetrics().density;
        boolean startsInsideKg = cls.contains("keyguard") || cls.contains("affordance")
            || res.contains("keyguard") || res.contains("start_button")
            || res.contains("end_button") || res.contains("clock");
        styleLockscreenTree(v, config, startsInsideKg, 0, sw, sh, d);
    }

    private static boolean isInsideKeyguardHierarchy(View v) {
        View cur = v;
        for (int i = 0; i < 8 && cur != null; i++) {
            String c = cur.getClass().getSimpleName().toLowerCase();
            String r = getResEntryNameSafe(cur);
            if (c.contains("keyguard") || c.contains("lockscreen")
                || r.contains("keyguard") || r.contains("lock_screen")
                || r.contains("start_button") || r.contains("end_button")) {
                return true;
            }
            if (c.contains("control") || c.contains("qspanel") || r.contains("qs_panel")) {
                return false;
            }
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        return false;
    }

    private static void styleLockscreenTree(
        View view,
        LiquidGlassConfig config,
        boolean insideKeyguard,
        int depth,
        int screenW,
        int screenH,
        float density
    ) {
        if (view == null || depth > 14 || SafetyWatchdog.isSafeModeTripped()) return;
        if (view.getVisibility() != View.VISIBLE) return;

        String clsName = view.getClass().getSimpleName().toLowerCase();
        String resName = getResEntryNameSafe(view);

        // Skip non-lockscreen heavy trees cleanly (QS, Control Center, status bar, full notification stack)
        if (clsName.contains("controlcenter") || clsName.contains("qspanel") || clsName.contains("qscontainer")
            || clsName.contains("statusbar") || clsName.contains("notificationstack")
            || resName.contains("control_center") || resName.contains("qs_panel")
            || resName.contains("status_bar") || resName.contains("notification_stack")) {
            return;
        }

        boolean inKg = insideKeyguard
            || clsName.contains("keyguard") || clsName.contains("lockscreen")
            || clsName.contains("affordance")
            || resName.contains("keyguard") || resName.contains("lock_screen")
            || resName.contains("lockscreen") || resName.contains("clock_switch");

        int w = view.getWidth();
        int h = view.getHeight();
        float wDp = w / Math.max(1f, density);
        float hDp = h / Math.max(1f, density);

        if (inKg && w > 0 && h > 0) {
            boolean isShortcutCircle =
                (clsName.contains("affordance") || resName.contains("start_button")
                    || resName.contains("end_button") || resName.contains("left_button")
                    || resName.contains("right_button") || resName.contains("camera")
                    || resName.contains("flashlight") || resName.contains("torch")
                    || ((view.isClickable() || clsName.contains("launchable")) && wDp >= 38f && wDp <= 78f && Math.abs(wDp - hDp) <= 12f
                        && view.getTop() > screenH * 0.65f));

            if (isShortcutCircle && wDp >= 36f && wDp <= 84f) {
                boolean activeBright = view.isActivated() || view.isSelected() || isBrightSolidBackground(view.getBackground(), view);
                int sig = config.configSignature() ^ (activeBright ? 0x6A01 : 0x6A00);
                Object prev = view.getTag(TAG_LS_STATE_VER);
                if (!(view.getBackground() instanceof com.liquidglass.xposed.render.LiquidGlassDrawable)
                    || !(prev instanceof Integer) || ((Integer) prev) != sig) {
                    view.setTag(TAG_LS_STATE_VER, sig);
                    stripBrightCircleLayers(view, w, h);
                    GlassAttachmentHelper.attachControlCenterGlass(view, config, 999, activeBright);
                    applyControlCenterIconColor(view, config, activeBright);
                    if (config.iconAnimations) {
                        IconAnimator.attachSpringTouch(view, config.iconAnimStyle);
                    }
                }
                return;
            }

            // Lockscreen compact notification icon container / shelf (e.g. centered YouTube icon pill)
            boolean isNotifBadgeContainer =
                (clsName.contains("notificationicon") || resName.contains("notification_icon")
                    || resName.contains("aod_icons") || resName.contains("keyguard_notif")
                    || resName.contains("shelf_icons"))
                && wDp >= 34f && hDp >= 26f && hDp <= 72f;

            if (isNotifBadgeContainer) {
                if (view instanceof ViewGroup) {
                    ViewGroup nvg = (ViewGroup) view;
                    int visIcons = 0;
                    for (int i = 0; i < nvg.getChildCount(); i++) {
                        View c = nvg.getChildAt(i);
                        if (c instanceof ImageView && c.getVisibility() == View.VISIBLE) {
                            float cw = c.getWidth() / Math.max(1f, density);
                            float ch = c.getHeight() / Math.max(1f, density);
                            if (cw >= 18f && cw <= 56f && Math.abs(cw - ch) <= 10f) {
                                GlassAttachmentHelper.wrapImageViewIcon((ImageView) c, config);
                                visIcons++;
                            }
                        }
                    }
                    if (visIcons >= 2) {
                        GlassAttachmentHelper.attachControlCenterGlass(nvg, config, 999, false);
                    }
                }
                return;
            }

            // Standalone compact lockscreen notification ImageView icon (26..52dp in center lockscreen)
            if (view instanceof ImageView
                && wDp >= 26f && wDp <= 52f && Math.abs(wDp - hDp) <= 10f
                && !resName.contains("udfps") && !resName.contains("fingerprint")
                && !resName.contains("lock_icon") && !clsName.contains("lockicon")
                && (resName.contains("notif") || resName.contains("icon") || (view.getTop() > screenH * 0.28f && view.getBottom() < screenH * 0.72f))) {
                GlassAttachmentHelper.wrapImageViewIcon((ImageView) view, config);
                return;
            }

            // Lockscreen Clock & Date typography specular crystal depth / RGB sheen
            if (view instanceof TextView) {
                boolean isClockText = clsName.contains("clock") || resName.contains("clock")
                    || resName.contains("date") || hDp >= 42f;
                if (isClockText) {
                    styleLockscreenClockText((TextView) view, config, density);
                }
                return;
            }
        }

        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                styleLockscreenTree(vg.getChildAt(i), config, inKg, depth + 1, screenW, screenH, density);
            }
        }
    }

    private static void styleLockscreenClockText(TextView tv, LiquidGlassConfig config, float density) {
        if (tv == null || config == null) return;
        int sig = config.configSignature() ^ 0x7C00;
        Object prev = tv.getTag(TAG_LS_STATE_VER);
        if (prev instanceof Integer && ((Integer) prev) == sig) return;

        try {
            int shadowCol = Color.argb(115, 0, 0, 0);
            String tint = config.glassTint != null ? config.glassTint : "crystal";
            String icMode = config.ccIconColor != null ? config.ccIconColor : "original";
            boolean useRgbPrism = (!config.adaptiveTint && "rgb_prism".equals(tint)) || "rgb_prism".equals(icMode);
            boolean useCustomColor = !"original".equals(icMode) || (!config.adaptiveTint && !"crystal".equals(tint) && !"obsidian".equals(tint)) || (config.adaptiveTint && config.adaptiveColorRgb != 0);

            int w = tv.getWidth();
            int h = tv.getHeight();
            if ((useRgbPrism || useCustomColor) && (h <= 0 || w <= 0)) {
                return;
            }
            tv.setTag(TAG_LS_STATE_VER, sig);

            if (useRgbPrism) {
                android.graphics.Shader prism = new android.graphics.LinearGradient(
                    0f, 0f, Math.max(1f, w), h,
                    new int[]{
                        Color.parseColor("#FF6B8B"),
                        Color.parseColor("#FFE066"),
                        Color.parseColor("#5CE6A0"),
                        Color.parseColor("#47EAFF"),
                        Color.parseColor("#D87BFF")
                    },
                    new float[]{0f, 0.25f, 0.50f, 0.75f, 1f},
                    android.graphics.Shader.TileMode.CLAMP
                );
                tv.getPaint().setShader(prism);
                tv.setTag(TAG_LS_OWN_SHADER, Boolean.TRUE);
                shadowCol = Color.argb(110, 0, 229, 255);
            } else if (useCustomColor) {
                int cRgb;
                if (!"original".equals(icMode)) {
                    cRgb = resolveCcIconColorRgb(icMode, config);
                } else if (config.adaptiveTint && config.adaptiveColorRgb != 0) {
                    cRgb = config.adaptiveColorRgb;
                } else if ("custom_rgb".equals(tint)) {
                    cRgb = config.customColorRgb;
                } else {
                    cRgb = resolveCcIconColorRgb(tint, config);
                }
                int lightTop = Color.argb(245, mixRgb(255, Color.red(cRgb), 0.35f), mixRgb(255, Color.green(cRgb), 0.35f), mixRgb(255, Color.blue(cRgb), 0.35f));
                int richBot = Color.argb(225, mixRgb(255, Color.red(cRgb), 0.75f), mixRgb(255, Color.green(cRgb), 0.75f), mixRgb(255, Color.blue(cRgb), 0.75f));
                tv.getPaint().setShader(new android.graphics.LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{lightTop, richBot},
                    null,
                    android.graphics.Shader.TileMode.CLAMP
                ));
                tv.setTag(TAG_LS_OWN_SHADER, Boolean.TRUE);
                shadowCol = Color.argb(95, Color.red(cRgb), Color.green(cRgb), Color.blue(cRgb));
            } else if (Boolean.TRUE.equals(tv.getTag(TAG_LS_OWN_SHADER))) {
                tv.getPaint().setShader(null);
                tv.setTag(TAG_LS_OWN_SHADER, Boolean.FALSE);
            }
            tv.setShadowLayer(Math.max(4f, 3.2f * density), 0f, 1.5f * density, shadowCol);
            tv.invalidate();
        } catch (Throwable ignored) {}
    }

    private static void hookNotificationShadeTransparency(ClassLoader cl, LiquidGlassConfig config) {
        String[] shadeClasses = {
            "com.android.systemui.shade.NotificationShadeWindowControllerImpl",
            "com.android.systemui.statusbar.phone.NotificationShadeWindowControllerImpl"
        };
        for (String clsName : shadeClasses) {
            Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
            if (cls == null) continue;
            try {
                XposedBridge.hookAllMethods(cls, "apply", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (SafetyWatchdog.isSafeModeTripped()) return;
                        try {
                            config.reloadIfNeeded(false);
                            if (!config.hookNotifications && !config.hookQuickSettings) return;
                            Object viewObj = XposedHelpers.getObjectField(param.thisObject, "mNotificationShadeView");
                            if (viewObj instanceof View) {
                                GlassAttachmentHelper.registerConfigReceiverOnce(((View) viewObj).getContext(), config);
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    public static void applyLiquidGlassToView(View v, LiquidGlassConfig config, int cornerDp) {
        if (v == null || config == null) return;
        GlassAttachmentHelper.attachCrystalGlass(v, config, cornerDp, true);
    }

    public static void applyWindowBlur(Window window, LiquidGlassConfig config) {
        if (window == null || config == null) return;
        try {
            AdaptivePerformanceEngine.init(window.getContext());
            AdaptivePerformanceEngine.applyWindowRefreshRate(window, config);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (AdaptivePerformanceEngine.isHardwareBlurAllowed(config, true)) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    WindowManager.LayoutParams lp = window.getAttributes();
                    lp.setBlurBehindRadius(Math.max(10, AdaptivePerformanceEngine.getEffectiveBlurRadius(config)));
                    window.setAttributes(lp);
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
