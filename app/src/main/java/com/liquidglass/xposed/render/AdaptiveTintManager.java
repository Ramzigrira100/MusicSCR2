package com.liquidglass.xposed.render;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.liquidglass.xposed.LiquidGlassConfig;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Extracts vibrant, luminous optical glass tint colors from the active Wallpaper
 * (via WallpaperColors API without storage permission) or currently playing Media Cover Art.
 */
public final class AdaptiveTintManager {

    private static final AtomicBoolean WALLPAPER_LISTENER_ATTACHED = new AtomicBoolean(false);
    private static volatile int wallpaperColor = 0;
    private static volatile int mediaColor = 0;
    private static volatile int lastMediaDrawableHash = 0;

    private AdaptiveTintManager() {}

    public static void initForContext(Context context, LiquidGlassConfig config) {
        if (context == null || config == null) return;
        refreshFromWallpaper(context, config);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
                && WALLPAPER_LISTENER_ATTACHED.compareAndSet(false, true)) {
            try {
                Context appCtx = context.getApplicationContext();
                if (appCtx == null) appCtx = context;
                WallpaperManager wm = WallpaperManager.getInstance(appCtx);
                if (wm != null) {
                    wm.addOnColorsChangedListener((colors, which) -> {
                        if ((which & WallpaperManager.FLAG_SYSTEM) != 0 && colors != null) {
                            int extracted = extractFromWallpaperColors(colors);
                            if (extracted != 0) {
                                wallpaperColor = extracted;
                                syncToConfigAndRefresh(config);
                            }
                        }
                    }, new Handler(Looper.getMainLooper()));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static void refreshFromWallpaper(Context context, LiquidGlassConfig config) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context.getApplicationContext());
            if (wm == null) return;
            WallpaperColors colors = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (colors != null) {
                int extracted = extractFromWallpaperColors(colors);
                if (extracted != 0) {
                    wallpaperColor = extracted;
                    syncToConfigAndRefresh(config);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void updateFromMediaDrawable(Drawable drawable, LiquidGlassConfig config) {
        if (drawable == null || config == null || !config.adaptiveTint) return;
        int dHash = System.identityHashCode(drawable);
        if (dHash == lastMediaDrawableHash && mediaColor != 0) return;
        lastMediaDrawableHash = dHash;
        try {
            Bitmap bmp = drawableToTinyBitmap(drawable);
            if (bmp == null) return;
            int dominant = extractVibrantColorFromBitmap(bmp);
            if (!bmp.isRecycled()) {
                bmp.recycle();
            }
            if (dominant != 0 && dominant != mediaColor) {
                mediaColor = dominant;
                syncToConfigAndRefresh(config);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void clearMediaTint(LiquidGlassConfig config) {
        lastMediaDrawableHash = 0;
        if (mediaColor != 0) {
            mediaColor = 0;
            syncToConfigAndRefresh(config);
        }
    }

    public static void syncToConfigAndRefresh(LiquidGlassConfig config) {
        if (config == null) return;
        int effective = config.adaptiveTint ? (mediaColor != 0 ? mediaColor : wallpaperColor) : 0;
        if (config.adaptiveColorRgb != effective) {
            config.adaptiveColorRgb = effective;
            GlassAttachmentHelper.refreshAllAttached(config);
        }
    }

    private static int extractFromWallpaperColors(WallpaperColors colors) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1 || colors == null) return 0;
        Color[] candidates = new Color[]{
            colors.getSecondaryColor(),
            colors.getPrimaryColor(),
            colors.getTertiaryColor()
        };
        int bestColor = 0;
        float bestScore = -1f;
        float[] hsv = new float[3];

        for (Color c : candidates) {
            if (c == null) continue;
            int argb = c.toArgb();
            Color.colorToHSV(argb, hsv);
            float sat = hsv[1];
            float val = hsv[2];
            // Prefer chromatic, luminous accents over near-black or pure white
            float score = sat * 2.2f + (val > 0.25f ? 0.5f : 0f) - (sat < 0.14f ? 0.8f : 0f);
            if (score > bestScore) {
                bestScore = score;
                bestColor = normalizeCrystalTint(argb);
            }
        }
        return bestColor;
    }

    private static Bitmap drawableToTinyBitmap(Drawable d) {
        if (d instanceof BitmapDrawable) {
            Bitmap src = ((BitmapDrawable) d).getBitmap();
            if (src != null && !src.isRecycled()) {
                return Bitmap.createScaledBitmap(src, 10, 10, true);
            }
        }
        int w = Math.max(1, Math.min(48, d.getIntrinsicWidth()));
        int h = Math.max(1, Math.min(48, d.getIntrinsicHeight()));
        Bitmap out = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        d.setBounds(0, 0, c.getWidth(), c.getHeight());
        d.draw(c);
        return out;
    }

    private static int extractVibrantColorFromBitmap(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        float[] hsv = new float[3];
        int bestColor = 0;
        float bestScore = -1f;

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int px = bmp.getPixel(x, y);
                if (Color.alpha(px) < 180) continue;
                Color.colorToHSV(px, hsv);
                float score = hsv[1] * 2.4f + (hsv[2] > 0.2f && hsv[2] < 0.95f ? 0.6f : 0f);
                if (score > bestScore) {
                    bestScore = score;
                    bestColor = px;
                }
            }
        }
        return bestColor != 0 ? normalizeCrystalTint(bestColor) : 0;
    }

    private static int normalizeCrystalTint(int argb) {
        float[] hsv = new float[3];
        Color.colorToHSV(argb, hsv);
        if (hsv[1] < 0.14f) {
            // Neutral wallpaper: cool icy sapphire tint
            return Color.rgb(172, 212, 255);
        }
        hsv[1] = Math.max(0.55f, Math.min(0.88f, hsv[1] * 1.15f));
        hsv[2] = Math.max(0.85f, Math.min(1.0f, hsv[2] * 1.25f));
        return Color.HSVToColor(255, hsv);
    }
}
