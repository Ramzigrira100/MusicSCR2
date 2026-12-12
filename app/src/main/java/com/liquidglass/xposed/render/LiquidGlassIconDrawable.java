package com.liquidglass.xposed.render;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liquidglass.xposed.LiquidGlassConfig;

/**
 * Wraps an app icon Drawable in an iOS 17/26 Watery Liquid Glass squircle:
 * - Translucent frosted crystal container with optional adaptive/manual tint
 * - Original icon cleanly suspended inside with crisp contrast
 * - Convex water-droplet top meniscus gloss + subtle rainbow edge refraction
 * - Conic diamond specular rim synchronized with TiltShimmerSensor
 */
public class LiquidGlassIconDrawable extends Drawable {

    private final Drawable baseIcon;
    private final Paint bgFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint domeGlossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rainbowRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specularRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerHairlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF boundsF = new RectF();
    private final RectF rimRect = new RectF();
    private final RectF rainbowRect = new RectF();
    private final Rect childBounds = new Rect();
    private final Path clipPath = new Path();

    private SweepGradient rimSweep;
    private final Matrix rimMatrix = new Matrix();
    private float tiltAngleOffset = 0f;
    private float density = 2.75f;
    private boolean glassEnabled = true;

    private int lastConfigSig = -1;
    private int lastW = -1;
    private int lastH = -1;
    private float specularStrength = 0.94f;
    private float glassOpacity = 0.08f;
    private int tintR = 235;
    private int tintG = 246;
    private int tintB = 255;
    private boolean tinted = false;
    private boolean rgbPrism = false;

    public LiquidGlassIconDrawable(@NonNull Drawable baseIcon, LiquidGlassConfig config, float density) {
        this.baseIcon = baseIcon;
        this.density = Math.max(1f, density);
        updateFromConfig(config, this.density);
    }

    public Drawable getBaseIcon() {
        return baseIcon;
    }

    public void setTiltAngleOffset(float offsetDeg) {
        if (Math.abs(this.tiltAngleOffset - offsetDeg) < 1.2f) return;
        this.tiltAngleOffset = offsetDeg;
        if (rimSweep != null && lastW > 0 && lastH > 0) {
            rimMatrix.setRotate(-20f + tiltAngleOffset, lastW * 0.5f, lastH * 0.5f);
            rimSweep.setLocalMatrix(rimMatrix);
            invalidateSelf();
        }
    }

    public void updateFromConfig(LiquidGlassConfig config, float density) {
        if (config == null) return;
        this.density = Math.max(1f, density);
        this.glassEnabled = config.glassIcons;
        int sig = config.configSignature() ^ (glassEnabled ? 0x1357 : 0);
        if (sig == lastConfigSig) return;
        lastConfigSig = sig;

        this.specularStrength = Math.max(0.20f, Math.min(1.0f, config.specularIntensity / 100f));
        this.glassOpacity = Math.max(0.06f, Math.min(0.45f, config.glassOpacity / 100f));

        boolean useAdaptive = config.adaptiveTint && config.adaptiveColorRgb != 0
            && !"obsidian".equals(config.presetStyle) && !"obsidian".equals(config.glassTint);
        rgbPrism = !useAdaptive && "rgb_prism".equals(config.glassTint);
        if (useAdaptive) {
            tintR = Color.red(config.adaptiveColorRgb);
            tintG = Color.green(config.adaptiveColorRgb);
            tintB = Color.blue(config.adaptiveColorRgb);
            tinted = true;
        } else if (rgbPrism) {
            tintR = 0;
            tintG = 229;
            tintB = 255;
            tinted = true;
        } else if ("custom_rgb".equals(config.glassTint)) {
            tintR = Color.red(config.customColorRgb);
            tintG = Color.green(config.customColorRgb);
            tintB = Color.blue(config.customColorRgb);
            tinted = true;
        } else if (!"crystal".equals(config.glassTint)) {
            int[] rgb = resolveTint(config.glassTint);
            tintR = rgb[0];
            tintG = rgb[1];
            tintB = rgb[2];
            tinted = true;
        } else {
            tintR = 236;
            tintG = 247;
            tintB = 255;
            tinted = false;
        }

        rebuildShaders(lastW, lastH);
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) return;
        boundsF.set(bounds);
        int pad = Math.max(1, Math.round(Math.min(w, h) * 0.08f));
        childBounds.set(bounds.left + pad, bounds.top + pad, bounds.right - pad, bounds.bottom - pad);
        baseIcon.setBounds(childBounds);

        if (w != lastW || h != lastH) {
            lastW = w;
            lastH = h;
            rebuildShaders(w, h);
        }
    }

    private void rebuildShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float corner = Math.min(w, h) * 0.255f;
        clipPath.reset();
        clipPath.addRoundRect(boundsF, corner, corner, Path.Direction.CW);

        float stroke = Math.max(1.5f, 1.0f * density);
        rimRect.set(boundsF);
        rimRect.inset(stroke * 0.5f, stroke * 0.5f);

        rainbowRect.set(boundsF);
        rainbowRect.inset(stroke * 1.35f, stroke * 1.35f);

        int bgAlphaTop = (int) ((tinted ? Math.min(0.42f, glassOpacity + 0.22f) : Math.min(0.32f, glassOpacity + 0.16f)) * 255);
        int bgAlphaMid = (int) ((tinted ? Math.min(0.24f, glassOpacity + 0.08f) : Math.min(0.16f, glassOpacity + 0.04f)) * 255);
        bgFillPaint.setShader(new LinearGradient(
            boundsF.left, boundsF.top, boundsF.right, boundsF.bottom,
            new int[]{
                Color.argb(bgAlphaTop, 255, 255, 255),
                Color.argb(bgAlphaMid, tintR, tintG, tintB),
                Color.argb(Math.min(255, bgAlphaTop + 18), tintR, tintG, tintB)
            },
            new float[]{0f, 0.52f, 1f},
            Shader.TileMode.CLAMP
        ));

        // Convex water-droplet top meniscus gloss
        int glossAlpha = (int) (specularStrength * 112);
        domeGlossPaint.setShader(new LinearGradient(
            boundsF.left, boundsF.top, boundsF.left, boundsF.top + h * 0.44f,
            new int[]{
                Color.argb(glossAlpha, 255, 255, 255),
                Color.argb((int) (glossAlpha * 0.32f), 235, 248, 255),
                Color.TRANSPARENT
            },
            new float[]{0f, 0.42f, 1f},
            Shader.TileMode.CLAMP
        ));

        // Subtle rainbow prismatic caustic inner edge (iOS 26/17 watery droplet feel)
        rainbowRimPaint.setStyle(Paint.Style.STROKE);
        rainbowRimPaint.setStrokeWidth(Math.max(1.2f, (rgbPrism ? 1.25f : 0.85f) * density));
        int caAlpha = rgbPrism ? 168 : 72;
        rainbowRimPaint.setShader(new LinearGradient(
            boundsF.left, boundsF.bottom, boundsF.right, boundsF.top,
            new int[]{
                Color.argb(caAlpha, 255, 59, 92),
                Color.argb(caAlpha, 34, 229, 138),
                Color.argb(caAlpha, 0, 229, 255),
                Color.argb(rgbPrism ? caAlpha : 26, 224, 64, 251)
            },
            new float[]{0f, 0.34f, 0.68f, 1f},
            Shader.TileMode.CLAMP
        ));

        // Diamond conic crystal rim (or full RGB spectrum when rgbPrism active)
        specularRimPaint.setStyle(Paint.Style.STROKE);
        specularRimPaint.setStrokeWidth(stroke);
        if (rgbPrism) {
            int specA = (int) (specularStrength * 255);
            rimSweep = new SweepGradient(
                boundsF.centerX(),
                boundsF.centerY(),
                new int[]{
                    Color.argb(specA, 255, 59, 92),
                    Color.argb(specA, 255, 212, 59),
                    Color.argb(specA, 34, 229, 138),
                    Color.argb(specA, 0, 229, 255),
                    Color.argb(specA, 224, 64, 251),
                    Color.argb(specA, 255, 59, 92)
                },
                new float[]{0f, 0.20f, 0.40f, 0.62f, 0.82f, 1.0f}
            );
        } else {
            int peak = Color.argb((int) (specularStrength * 245), 255, 255, 255);
            int icy = Color.argb((int) (specularStrength * 198), tintR, tintG, tintB);
            int quiet = Color.argb((int) (specularStrength * 52), tintR, tintG, tintB);
            rimSweep = new SweepGradient(
                boundsF.centerX(),
                boundsF.centerY(),
                new int[]{quiet, icy, quiet, icy, peak, quiet},
                new float[]{0.0f, 0.14f, 0.36f, 0.56f, 0.68f, 1.0f}
            );
        }
        rimMatrix.setRotate(-20f + tiltAngleOffset, boundsF.centerX(), boundsF.centerY());
        rimSweep.setLocalMatrix(rimMatrix);
        specularRimPaint.setShader(rimSweep);

        outerHairlinePaint.setStyle(Paint.Style.STROKE);
        outerHairlinePaint.setStrokeWidth(Math.max(0.8f, 0.45f * density));
        outerHairlinePaint.setColor(Color.argb(38, 0, 0, 0));
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (!glassEnabled) {
            baseIcon.setBounds(getBounds());
            baseIcon.draw(canvas);
            return;
        }
        Rect b = getBounds();
        if (b.isEmpty()) return;
        float w = b.width();
        float h = b.height();
        float r = Math.min(w, h) * 0.255f;

        // Ensure child bounds stay inset when toggled back on
        if (!childBounds.isEmpty()) {
            baseIcon.setBounds(childBounds);
        }

        int save = canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRoundRect(boundsF, r, r, bgFillPaint);
        baseIcon.draw(canvas);
        canvas.drawRoundRect(boundsF, r, r, domeGlossPaint);
        float innerR = Math.max(0f, r - rainbowRimPaint.getStrokeWidth());
        canvas.drawRoundRect(rainbowRect, innerR, innerR, rainbowRimPaint);
        canvas.restoreToCount(save);

        float rimR = Math.max(0f, r - specularRimPaint.getStrokeWidth() * 0.5f);
        canvas.drawRoundRect(rimRect, rimR, rimR, specularRimPaint);
        canvas.drawRoundRect(boundsF, r, r, outerHairlinePaint);
    }

    @Override
    public int getIntrinsicWidth() {
        return baseIcon.getIntrinsicWidth();
    }

    @Override
    public int getIntrinsicHeight() {
        return baseIcon.getIntrinsicHeight();
    }

    @Override
    public void setAlpha(int alpha) {
        baseIcon.setAlpha(alpha);
        bgFillPaint.setAlpha(alpha);
        domeGlossPaint.setAlpha(alpha);
        specularRimPaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        baseIcon.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static int[] resolveTint(String tint) {
        switch (tint) {
            case "azure": return new int[]{56, 189, 255};
            case "cyan": return new int[]{0, 229, 255};
            case "cobalt": return new int[]{59, 130, 246};
            case "indigo": return new int[]{110, 118, 255};
            case "amethyst": return new int[]{178, 102, 255};
            case "crimson": return new int[]{244, 63, 94};
            case "coral": return new int[]{255, 114, 94};
            case "emerald": return new int[]{36, 224, 168};
            case "mint": return new int[]{45, 212, 191};
            case "rose": return new int[]{255, 102, 168};
            case "amber": return new int[]{255, 196, 64};
            case "obsidian": return new int[]{28, 38, 56};
            default: return new int[]{236, 247, 255};
        }
    }
}
