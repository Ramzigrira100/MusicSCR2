package com.liquidglass.xposed.render;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.liquidglass.xposed.LiquidGlassConfig;
import com.liquidglass.xposed.anim.IconAnimator;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class GlassAttachmentHelper {

    private static final int TAG_APPLIED_KEY = 0x7F110042;
    private static final int TAG_CORNER_KEY = 0x7F110043;
    private static final int TAG_OUTLINE_PROVIDER_KEY = 0x7F110044;
    private static final int TAG_FIXED_CIRCLE_KEY = 0x7F110045;
    private static final int TAG_LENS_BEVEL_KEY = 0x7F110046;
    private static final int TAG_ACTIVE_GLOW_KEY = 0x7F110047;
    private static final Map<Class<?>, Method> ACTUAL_HEIGHT_METHOD_CACHE = new WeakHashMap<>();
    private static final Map<View, Boolean> TRACKED_VIEWS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<LiquidGlassIconDrawable, View> TRACKED_ICONS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final List<View> SCRATCH_VIEWS = new ArrayList<>();
    private static final List<LiquidGlassIconDrawable> SCRATCH_ICONS = new ArrayList<>();
    private static final List<View> SCRATCH_ICON_HOSTS = new ArrayList<>();
    private static final AtomicBoolean RECEIVER_REGISTERED = new AtomicBoolean(false);
    private static final Method NO_METHOD_MARKER;
    private static Method mGetViewRootImpl;
    private static volatile Method mCreateBlur;
    private static volatile Method mSetBlurRadius;
    private static volatile Method mSetCornerRadius;
    private static volatile Method mSetBlurColor;
    private static volatile boolean blurMethodsInitFailed = false;

    static {
        Method m = null;
        try {
            m = Object.class.getMethod("toString");
        } catch (Throwable ignored) {}
        NO_METHOD_MARKER = m;
        try {
            mGetViewRootImpl = View.class.getMethod("getViewRootImpl");
        } catch (Throwable ignored) {}
    }

    private GlassAttachmentHelper() {}

    public static void registerConfigReceiverOnce(Context context, LiquidGlassConfig config) {
        if (context == null || config == null) return;
        AdaptivePerformanceEngine.init(context);
        IconAnimator.syncFromConfig(config);
        AdaptiveTintManager.initForContext(context, config);
        TiltShimmerSensor.ensureStarted(context, config);
        if (!RECEIVER_REGISTERED.compareAndSet(false, true)) return;
        try {
            Context appCtx = context.getApplicationContext();
            if (appCtx == null) appCtx = context;
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    if (intent == null || !LiquidGlassConfig.ACTION_CONFIG_CHANGED.equals(intent.getAction())) return;
                    config.readFromIntent(intent);
                    AdaptiveTintManager.syncToConfigAndRefresh(config);
                    TiltShimmerSensor.syncEnabledState(config);
                    refreshAllAttached(config);
                }
            };
            IntentFilter filter = new IntentFilter(LiquidGlassConfig.ACTION_CONFIG_CHANGED);
            ContextCompat.registerReceiver(appCtx, receiver, filter, ContextCompat.RECEIVER_EXPORTED);
        } catch (Throwable ignored) {
        }
    }

    public static void updateTiltAngle(float angleDeg) {
        synchronized (SCRATCH_VIEWS) {
            synchronized (TRACKED_VIEWS) {
                if (!TRACKED_VIEWS.isEmpty()) {
                    SCRATCH_VIEWS.addAll(TRACKED_VIEWS.keySet());
                }
            }
            for (int i = 0; i < SCRATCH_VIEWS.size(); i++) {
                View v = SCRATCH_VIEWS.get(i);
                if (v == null || !v.isAttachedToWindow() || v.getWindowVisibility() != View.VISIBLE || !v.isShown()) {
                    continue;
                }
                updateTiltOnDrawable(v.getBackground(), angleDeg);
                updateTiltOnDrawable(v.getForeground(), angleDeg);
            }
            SCRATCH_VIEWS.clear();
        }

        synchronized (SCRATCH_ICONS) {
            synchronized (TRACKED_ICONS) {
                if (!TRACKED_ICONS.isEmpty()) {
                    for (Map.Entry<LiquidGlassIconDrawable, View> e : TRACKED_ICONS.entrySet()) {
                        SCRATCH_ICONS.add(e.getKey());
                        SCRATCH_ICON_HOSTS.add(e.getValue());
                    }
                }
            }
            for (int i = 0; i < SCRATCH_ICONS.size(); i++) {
                LiquidGlassIconDrawable iconD = SCRATCH_ICONS.get(i);
                View host = SCRATCH_ICON_HOSTS.get(i);
                if (iconD != null && host != null && host.isAttachedToWindow() && host.getWindowVisibility() == View.VISIBLE) {
                    iconD.setTiltAngleOffset(angleDeg);
                }
            }
            SCRATCH_ICONS.clear();
            SCRATCH_ICON_HOSTS.clear();
        }
    }

    private static void updateTiltOnDrawable(Drawable d, float angleDeg) {
        if (d instanceof LiquidGlassDrawable) {
            ((LiquidGlassDrawable) d).setTiltAngleOffset(angleDeg);
        } else if (d instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) d;
            if (ld.getNumberOfLayers() >= 2 && ld.getDrawable(1) instanceof LiquidGlassDrawable) {
                ((LiquidGlassDrawable) ld.getDrawable(1)).setTiltAngleOffset(angleDeg);
            }
        }
    }

    public static void refreshAllAttached(LiquidGlassConfig config) {
        if (config == null) return;
        AdaptivePerformanceEngine.sampleIfNeeded(false);
        IconAnimator.syncFromConfig(config);
        TiltShimmerSensor.syncEnabledState(config);
        List<View> snapshot;
        synchronized (TRACKED_VIEWS) {
            snapshot = new ArrayList<>(TRACKED_VIEWS.keySet());
        }
        for (View v : snapshot) {
            if (v == null || v.getContext() == null) continue;
            v.post(() -> {
                try {
                    float density = v.getContext().getResources().getDisplayMetrics().density;
                    boolean fixedCircle = Boolean.TRUE.equals(v.getTag(TAG_FIXED_CIRCLE_KEY));
                    int targetCornerDp = fixedCircle ? 999 : config.cornerRadiusDp;
                    updateDrawableInPlace(v.getBackground(), config, density, targetCornerDp, v);
                    updateDrawableInPlace(v.getForeground(), config, density, targetCornerDp, v);
                    v.invalidate();
                } catch (Throwable ignored) {}
            });
        }

        List<Map.Entry<LiquidGlassIconDrawable, View>> iconEntries;
        synchronized (TRACKED_ICONS) {
            iconEntries = new ArrayList<>(TRACKED_ICONS.entrySet());
        }
        for (Map.Entry<LiquidGlassIconDrawable, View> entry : iconEntries) {
            LiquidGlassIconDrawable iconD = entry.getKey();
            View host = entry.getValue();
            if (iconD == null || host == null || host.getContext() == null) continue;
            host.post(() -> {
                try {
                    float density = host.getContext().getResources().getDisplayMetrics().density;
                    iconD.updateFromConfig(config, density);
                    host.invalidate();
                } catch (Throwable ignored) {}
            });
        }
    }

    public static void wrapTextViewTopIcon(TextView tv, LiquidGlassConfig config) {
        if (tv == null || config == null || tv.getContext() == null) return;
        registerConfigReceiverOnce(tv.getContext(), config);
        try {
            float density = tv.getContext().getResources().getDisplayMetrics().density;
            Drawable[] rel = tv.getCompoundDrawablesRelative();
            if (rel != null && rel.length >= 4 && rel[1] != null) {
                if (rel[1] instanceof LiquidGlassIconDrawable) {
                    ((LiquidGlassIconDrawable) rel[1]).updateFromConfig(config, density);
                    TRACKED_ICONS.put((LiquidGlassIconDrawable) rel[1], tv);
                    return;
                }
                if (!config.glassIcons) return;
                Rect bounds = rel[1].copyBounds();
                LiquidGlassIconDrawable wrapped = new LiquidGlassIconDrawable(rel[1], config, density);
                if (!bounds.isEmpty()) wrapped.setBounds(bounds);
                TRACKED_ICONS.put(wrapped, tv);
                tv.setCompoundDrawablesRelative(rel[0], wrapped, rel[2], rel[3]);
                return;
            }

            Drawable[] abs = tv.getCompoundDrawables();
            if (abs != null && abs.length >= 4 && abs[1] != null) {
                if (abs[1] instanceof LiquidGlassIconDrawable) {
                    ((LiquidGlassIconDrawable) abs[1]).updateFromConfig(config, density);
                    TRACKED_ICONS.put((LiquidGlassIconDrawable) abs[1], tv);
                    return;
                }
                if (!config.glassIcons) return;
                Rect bounds = abs[1].copyBounds();
                LiquidGlassIconDrawable wrapped = new LiquidGlassIconDrawable(abs[1], config, density);
                if (!bounds.isEmpty()) wrapped.setBounds(bounds);
                TRACKED_ICONS.put(wrapped, tv);
                tv.setCompoundDrawables(abs[0], wrapped, abs[2], abs[3]);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void wrapImageViewIcon(ImageView iv, LiquidGlassConfig config) {
        if (iv == null || config == null || iv.getContext() == null) return;
        registerConfigReceiverOnce(iv.getContext(), config);
        try {
            Drawable d = iv.getDrawable();
            if (d == null) return;
            float density = iv.getContext().getResources().getDisplayMetrics().density;
            if (d instanceof LiquidGlassIconDrawable) {
                ((LiquidGlassIconDrawable) d).updateFromConfig(config, density);
                TRACKED_ICONS.put((LiquidGlassIconDrawable) d, iv);
                return;
            }
            if (!config.glassIcons) return;
            Rect bounds = d.copyBounds();
            LiquidGlassIconDrawable wrapped = new LiquidGlassIconDrawable(d, config, density);
            if (!bounds.isEmpty()) wrapped.setBounds(bounds);
            TRACKED_ICONS.put(wrapped, iv);
            iv.setImageDrawable(wrapped);
        } catch (Throwable ignored) {
        }
    }

    private static boolean updateDrawableInPlace(
        Drawable d,
        LiquidGlassConfig config,
        float density,
        int cornerDp,
        View v
    ) {
        if (d instanceof LiquidGlassDrawable) {
            LiquidGlassDrawable lg = (LiquidGlassDrawable) d;
            lg.setAllowLensBevel3D(Boolean.TRUE.equals(v.getTag(TAG_LENS_BEVEL_KEY)));
            lg.setActiveGlowMode(Boolean.TRUE.equals(v.getTag(TAG_ACTIVE_GLOW_KEY)));
            lg.updateFromConfig(config, density);
            lg.setCornerRadiusPx(cornerDp * density);
            int actualH = tryGetActualHeight(v);
            if (actualH > 0) lg.setOverrideHeightPx(actualH);
            applyMatchedRoundOutline(v, cornerDp * density);
            return true;
        } else if (d instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) d;
            if (ld.getNumberOfLayers() >= 2 && ld.getDrawable(1) instanceof LiquidGlassDrawable) {
                LiquidGlassDrawable lg = (LiquidGlassDrawable) ld.getDrawable(1);
                lg.setAllowLensBevel3D(Boolean.TRUE.equals(v.getTag(TAG_LENS_BEVEL_KEY)));
                lg.setActiveGlowMode(Boolean.TRUE.equals(v.getTag(TAG_ACTIVE_GLOW_KEY)));
                lg.updateFromConfig(config, density);
                lg.setCornerRadiusPx(cornerDp * density);
                int actualH = tryGetActualHeight(v);
                if (actualH > 0) lg.setOverrideHeightPx(actualH);
                applyMatchedRoundOutline(v, cornerDp * density);
                return true;
            }
        }
        return false;
    }

    public static void attachCrystalGlass(View view, LiquidGlassConfig config, int cornerDp) {
        attachCrystalGlass(view, config, cornerDp, true);
    }

    public static void attachControlCenterGlass(
        View view,
        LiquidGlassConfig config,
        int cornerDp,
        boolean activeGlow
    ) {
        if (view == null || view.getContext() == null) return;
        boolean bevelOn = AdaptivePerformanceEngine.isLensBevelAllowed(config, config != null && config.ccLensBevel);
        view.setTag(TAG_LENS_BEVEL_KEY, bevelOn ? Boolean.TRUE : Boolean.FALSE);
        view.setTag(TAG_ACTIVE_GLOW_KEY, activeGlow ? Boolean.TRUE : Boolean.FALSE);
        try {
            view.setBackgroundTintList(null);
            if (view.getForeground() instanceof LiquidGlassDrawable) {
                view.setForeground(null);
            }
        } catch (Throwable ignored) {}
        attachCrystalGlass(view, config, cornerDp, false);
    }

    public static void attachCrystalGlass(
        View view,
        LiquidGlassConfig config,
        int cornerDp,
        boolean allowHardwareBlur
    ) {
        if (view == null || view.getContext() == null) return;
        registerConfigReceiverOnce(view.getContext(), config);
        view.setTag(TAG_FIXED_CIRCLE_KEY, cornerDp >= 900 ? Boolean.TRUE : Boolean.FALSE);
        TRACKED_VIEWS.put(view, Boolean.TRUE);

        // Fast-path resource optimization: if already styled with the exact same corner & config, update in-place
        float density = view.getContext().getResources().getDisplayMetrics().density;
        if (updateDrawableInPlace(view.getBackground(), config, density, cornerDp, view)) {
            return;
        }

        if (view.isAttachedToWindow()) {
            applyNow(view, config, cornerDp, allowHardwareBlur);
        } else if (view.getTag(TAG_APPLIED_KEY) == null) {
            view.setTag(TAG_APPLIED_KEY, Boolean.TRUE);
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    applyNow(v, config, cornerDp, allowHardwareBlur);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {}
            });
        }
    }

    /**
     * Attaches Liquid Glass as a foreground optical rim + bevel overlay so interactive controls
     * like XOS 16 brightness/volume sliders preserve their level fill & icons.
     */
    public static void attachCrystalGlassForeground(
        View view,
        LiquidGlassConfig config,
        int cornerDp
    ) {
        attachCrystalGlassForeground(view, config, cornerDp, false);
    }

    public static void attachCrystalGlassForeground(
        View view,
        LiquidGlassConfig config,
        int cornerDp,
        boolean lensBevel3D
    ) {
        if (view == null || view.getContext() == null) return;
        registerConfigReceiverOnce(view.getContext(), config);
        view.setTag(TAG_FIXED_CIRCLE_KEY, cornerDp >= 900 ? Boolean.TRUE : Boolean.FALSE);
        view.setTag(TAG_LENS_BEVEL_KEY, lensBevel3D ? Boolean.TRUE : Boolean.FALSE);
        TRACKED_VIEWS.put(view, Boolean.TRUE);
        try {
            float density = view.getContext().getResources().getDisplayMetrics().density;
            float cornerPx = cornerDp * density;
            Drawable fg = view.getForeground();
            if (fg instanceof LiquidGlassDrawable) {
                LiquidGlassDrawable lg = (LiquidGlassDrawable) fg;
                lg.setRimOnlyMode(true);
                lg.setAllowLensBevel3D(lensBevel3D);
                lg.updateFromConfig(config, density);
                lg.setCornerRadiusPx(cornerPx);
            } else {
                LiquidGlassDrawable lg = new LiquidGlassDrawable(config, density, isDarkMode(view.getContext()));
                lg.setRimOnlyMode(true);
                lg.setAllowLensBevel3D(lensBevel3D);
                lg.setCornerRadiusPx(cornerPx);
                view.setForeground(lg);
            }
            applyMatchedRoundOutline(view, cornerPx);
        } catch (Throwable ignored) {
        }
    }

    public static void updateNotificationHeight(View view, int actualHeightPx) {
        if (view == null || actualHeightPx <= 0) return;
        try {
            Drawable bg = view.getBackground();
            LiquidGlassDrawable lg = null;
            if (bg instanceof LiquidGlassDrawable) {
                lg = (LiquidGlassDrawable) bg;
            } else if (bg instanceof LayerDrawable) {
                LayerDrawable ld = (LayerDrawable) bg;
                if (ld.getNumberOfLayers() >= 2 && ld.getDrawable(1) instanceof LiquidGlassDrawable) {
                    lg = (LiquidGlassDrawable) ld.getDrawable(1);
                }
            }
            if (lg != null) {
                lg.setOverrideHeightPx(actualHeightPx);
            }
            Object cornerObj = view.getTag(TAG_CORNER_KEY);
            if (cornerObj instanceof Float) {
                applyMatchedRoundOutline(view, (Float) cornerObj);
                view.invalidateOutline();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void applyNow(
        View view,
        LiquidGlassConfig config,
        int cornerDp,
        boolean allowHardwareBlur
    ) {
        try {
            Context ctx = view.getContext();
            float density = ctx.getResources().getDisplayMetrics().density;
            float cornerPx = cornerDp * density;
            boolean dark = isDarkMode(ctx);

            int pl = view.getPaddingLeft();
            int pt = view.getPaddingTop();
            int pr = view.getPaddingRight();
            int pb = view.getPaddingBottom();

            LiquidGlassDrawable glassOverlay = new LiquidGlassDrawable(config, density, dark);
            glassOverlay.setAllowLensBevel3D(Boolean.TRUE.equals(view.getTag(TAG_LENS_BEVEL_KEY)));
            glassOverlay.setActiveGlowMode(Boolean.TRUE.equals(view.getTag(TAG_ACTIVE_GLOW_KEY)));
            glassOverlay.setCornerRadiusPx(cornerPx);
            int actualH = tryGetActualHeight(view);
            if (actualH > 0) {
                glassOverlay.setOverrideHeightPx(actualH);
            }

            Drawable bgBlur = allowHardwareBlur
                ? tryCreatePureTransparentBlur(view, config, cornerPx)
                : null;

            if (bgBlur != null) {
                LayerDrawable layer = new LayerDrawable(new Drawable[]{bgBlur, glassOverlay});
                view.setBackground(layer);
            } else {
                view.setBackground(glassOverlay);
            }

            view.setPadding(pl, pt, pr, pb);
            applyMatchedRoundOutline(view, cornerPx);
        } catch (Throwable ignored) {
        }
    }

    private static Drawable tryCreatePureTransparentBlur(
        View view,
        LiquidGlassConfig config,
        float cornerPx
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || mGetViewRootImpl == null || blurMethodsInitFailed) {
            return null;
        }
        if (!AdaptivePerformanceEngine.isHardwareBlurAllowed(config, true)) {
            return null;
        }
        try {
            Object viewRoot = mGetViewRootImpl.invoke(view);
            if (viewRoot == null) return null;

            if (mCreateBlur == null) {
                mCreateBlur = viewRoot.getClass().getMethod("createBackgroundBlurDrawable");
            }
            Object blurObj = mCreateBlur.invoke(viewRoot);
            if (!(blurObj instanceof Drawable)) return null;

            if (mSetBlurRadius == null) {
                Class<?> blurCls = blurObj.getClass();
                try { mSetBlurRadius = blurCls.getMethod("setBlurRadius", int.class); } catch (Throwable ignored) {}
                try { mSetCornerRadius = blurCls.getMethod("setCornerRadius", float.class); } catch (Throwable ignored) {}
                try { mSetBlurColor = blurCls.getMethod("setColor", int.class); } catch (Throwable ignored) {}
            }

            int blurRadiusPx = Math.max(12, Math.round(AdaptivePerformanceEngine.getEffectiveBlurRadius(config) * 1.25f));
            if (mSetBlurRadius != null) mSetBlurRadius.invoke(blurObj, blurRadiusPx);
            if (mSetCornerRadius != null) mSetCornerRadius.invoke(blurObj, cornerPx);
            if (mSetBlurColor != null) mSetBlurColor.invoke(blurObj, Color.TRANSPARENT);

            return (Drawable) blurObj;
        } catch (NoSuchMethodException e) {
            blurMethodsInitFailed = true;
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Exact RoundRect Outline matching LiquidGlassDrawable.drawRoundRect, clamped to ExpandableNotificationRow actualHeight when present.
     */
    public static void applyMatchedRoundOutline(View view, float cornerPx) {
        try {
            Object prevCorner = view.getTag(TAG_CORNER_KEY);
            Object ourProvider = view.getTag(TAG_OUTLINE_PROVIDER_KEY);
            if (prevCorner instanceof Float
                && Math.abs((Float) prevCorner - cornerPx) < 0.5f
                && ourProvider != null
                && view.getOutlineProvider() == ourProvider
                && view.getClipToOutline()) {
                return;
            }
            ViewOutlineProvider provider = new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline outline) {
                    int w = v.getWidth();
                    int h = v.getHeight();
                    int actualH = tryGetActualHeight(v);
                    if (actualH > 0 && actualH < h) {
                        h = actualH;
                    }
                    if (w <= 0 || h <= 0) return;
                    float maxR = Math.min(w, h) * 0.5f;
                    float r = Math.min(cornerPx, maxR);
                    outline.setRoundRect(0, 0, w, h, r);
                }
            };
            view.setTag(TAG_CORNER_KEY, cornerPx);
            view.setTag(TAG_OUTLINE_PROVIDER_KEY, provider);
            view.setOutlineProvider(provider);
            view.setClipToOutline(true);
        } catch (Throwable ignored) {
        }
    }

    private static int tryGetActualHeight(View v) {
        if (v == null) return -1;
        Class<?> cls = v.getClass();
        Method cached;
        synchronized (ACTUAL_HEIGHT_METHOD_CACHE) {
            cached = ACTUAL_HEIGHT_METHOD_CACHE.get(cls);
            if (cached == null) {
                try {
                    cached = cls.getMethod("getActualHeight");
                } catch (Throwable ignored) {
                    cached = NO_METHOD_MARKER;
                }
                ACTUAL_HEIGHT_METHOD_CACHE.put(cls, cached);
            }
        }
        if (cached == null || cached == NO_METHOD_MARKER) return -1;
        try {
            Object res = cached.invoke(v);
            if (res instanceof Integer) return (Integer) res;
        } catch (Throwable ignored) {}
        return -1;
    }

    public static boolean isDarkMode(Context ctx) {
        int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }
}
