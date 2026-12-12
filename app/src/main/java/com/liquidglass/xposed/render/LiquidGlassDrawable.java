package com.liquidglass.xposed.render;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liquidglass.xposed.LiquidGlassConfig;

/**
 * Resource-optimized iOS Liquid Glass Drawable:
 *  - Exact geometric RoundRect matching ViewOutlineProvider (eliminates corner distortion/pinching)
 *  - Cached Shaders & Paints (rebuilt only when dimensions or config signature change)
 *  - Supports colored optical glass tints (Crystal, Azure, Amethyst, Emerald, Rose, Amber, Obsidian)
 */
public class LiquidGlassDrawable extends Drawable {

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topGlossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint darkGroovePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerHairlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF boundsF = new RectF();
    private final RectF effectiveBounds = new RectF();
    private final RectF rimRect = new RectF();
    private final RectF grooveRect = new RectF();
    private final RectF bevelRect = new RectF();
    private final RectF outerRect = new RectF();

    private float cornerRadiusPx;
    private float overrideHeightPx = -1f;
    private boolean rimOnlyMode = false;
    private float density = 2.75f;
    private float glassOpacity;
    private float specularStrength;
    private boolean refractionEnabled;
    private boolean darkMode;
    private String presetStyle = "ios_clear";
    private String glassTint = "crystal";
    private boolean adaptiveTint = true;
    private int adaptiveColorRgb = 0;
    private int customColorRgb = Color.rgb(56, 189, 255);
    private boolean ccLensBevelConfig = true;
    private boolean allowLensBevel3D = false;
    private boolean activeGlowMode = false;

    private SweepGradient rimSweep;
    private SweepGradient grooveSweep;
    private RuntimeShader cachedAgslShader;
    private final Matrix rimMatrix = new Matrix();
    private float tiltAngleOffset = 0f;

    private boolean drawBody = true;
    private boolean drawTopGloss = true;

    private int lastConfigSig = -1;
    private float lastW = -1f;
    private float lastH = -1f;
    private float lastCorner = -1f;
    private boolean lastRimOnly = false;
    private boolean lastEffectiveLens3D = false;
    private boolean lastActiveGlow = false;

    public LiquidGlassDrawable(LiquidGlassConfig config, float density, boolean darkMode) {
        this.darkMode = darkMode;
        this.density = Math.max(1f, density);
        updateFromConfig(config, density);
    }

    public void setRimOnlyMode(boolean rimOnly) {
        if (this.rimOnlyMode == rimOnly) return;
        this.rimOnlyMode = rimOnly;
        rebuildShadersIfDirty(true);
        invalidateSelf();
    }

    public void setAllowLensBevel3D(boolean allow) {
        if (this.allowLensBevel3D == allow) return;
        this.allowLensBevel3D = allow;
        rebuildShadersIfDirty(true);
        invalidateSelf();
    }

    public void setActiveGlowMode(boolean activeGlow) {
        if (this.activeGlowMode == activeGlow) return;
        this.activeGlowMode = activeGlow;
        rebuildShadersIfDirty(true);
        invalidateSelf();
    }

    public void setOverrideHeightPx(float heightPx) {
        if (Math.abs(this.overrideHeightPx - heightPx) < 1.0f) return;
        this.overrideHeightPx = heightPx;
        updateEffectiveBounds();
        float h = effectiveBounds.height();
        float w = effectiveBounds.width();
        if (w <= 0f || h <= 0f) return;
        if (rimSweep == null || lastH <= 0f || Math.abs(h - lastH) >= 28f) {
            rebuildShadersIfDirty(true);
        } else {
            updateInsetsOnly();
            rimMatrix.setRotate(-15f + tiltAngleOffset, w * 0.5f, h * 0.5f);
            rimSweep.setLocalMatrix(rimMatrix);
            if (grooveSweep != null) {
                grooveSweep.setLocalMatrix(rimMatrix);
            }
        }
        invalidateSelf();
    }

    public void setTiltAngleOffset(float offsetDeg) {
        if (Math.abs(this.tiltAngleOffset - offsetDeg) < 2.0f) return;
        this.tiltAngleOffset = offsetDeg;
        if (rimSweep != null && lastW > 0f && lastH > 0f) {
            rimMatrix.setRotate(-15f + tiltAngleOffset, lastW * 0.5f, lastH * 0.5f);
            rimSweep.setLocalMatrix(rimMatrix);
            if (grooveSweep != null) {
                grooveSweep.setLocalMatrix(rimMatrix);
            }
            invalidateSelf();
        }
    }

    public void updateFromConfig(LiquidGlassConfig config, float density) {
        boolean aiAgsl = AdaptivePerformanceEngine.isAgslAllowed(config);
        boolean aiBevel = AdaptivePerformanceEngine.isLensBevelAllowed(config, config.ccLensBevel);
        int effBlur = AdaptivePerformanceEngine.getEffectiveBlurRadius(config);
        int sig = config.configSignature();
        sig = 31 * sig + (aiAgsl ? 1 : 0);
        sig = 31 * sig + (aiBevel ? 1 : 0);
        sig = 31 * sig + effBlur;

        this.density = Math.max(1f, density);
        float targetCorner = config.cornerRadiusDp * this.density;
        if (sig == lastConfigSig && Math.abs(targetCorner - cornerRadiusPx) < 0.5f) {
            return;
        }
        lastConfigSig = sig;
        this.cornerRadiusPx = targetCorner;
        this.glassOpacity = Math.max(0.02f, Math.min(0.48f, config.glassOpacity / 100f));
        this.specularStrength = Math.max(0.15f, Math.min(1.0f, config.specularIntensity / 100f));
        this.refractionEnabled = aiAgsl;
        this.presetStyle = config.presetStyle != null ? config.presetStyle : "ios_clear";
        this.glassTint = config.glassTint != null ? config.glassTint : "crystal";
        this.adaptiveTint = config.adaptiveTint;
        this.adaptiveColorRgb = config.adaptiveColorRgb;
        this.customColorRgb = config.customColorRgb;
        this.ccLensBevelConfig = aiBevel;
        rebuildShadersIfDirty(true);
        invalidateSelf();
    }

    public void setCornerRadiusPx(float cornerRadiusPx) {
        if (Math.abs(this.cornerRadiusPx - cornerRadiusPx) < 0.5f) return;
        this.cornerRadiusPx = cornerRadiusPx;
        rebuildShadersIfDirty(true);
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        boundsF.set(bounds);
        updateEffectiveBounds();
        rebuildShadersIfDirty(false);
    }

    private void updateEffectiveBounds() {
        effectiveBounds.set(boundsF);
        if (overrideHeightPx > 1f && overrideHeightPx < effectiveBounds.height()) {
            effectiveBounds.bottom = effectiveBounds.top + overrideHeightPx;
        }
    }

    private void updateInsetsOnly() {
        boolean effectiveLens3D = allowLensBevel3D && ccLensBevelConfig;
        float rimStroke = effectiveLens3D
            ? Math.max(3.6f, 2.05f * density)
            : Math.max(2.0f, 1.15f * density);
        float grooveStroke = effectiveLens3D
            ? Math.max(2.1f, 1.25f * density)
            : 0f;

        rimRect.set(effectiveBounds);
        rimRect.inset(rimStroke * 0.5f, rimStroke * 0.5f);

        grooveRect.set(effectiveBounds);
        grooveRect.inset(rimStroke + grooveStroke * 0.45f, rimStroke + grooveStroke * 0.45f);

        float bevelInset = rimStroke + grooveStroke + 0.75f * density;
        bevelRect.set(effectiveBounds);
        bevelRect.inset(bevelInset, bevelInset);

        outerRect.set(effectiveBounds);
        outerRect.inset(0.4f, 0.4f);
    }

    private void rebuildShadersIfDirty(boolean force) {
        updateEffectiveBounds();
        float w = effectiveBounds.width();
        float h = effectiveBounds.height();
        if (w <= 0 || h <= 0) return;
        boolean effectiveLens3D = allowLensBevel3D && ccLensBevelConfig;
        if (!force && w == lastW && h == lastH && cornerRadiusPx == lastCorner
                && rimOnlyMode == lastRimOnly && effectiveLens3D == lastEffectiveLens3D
                && activeGlowMode == lastActiveGlow) {
            return;
        }

        lastW = w;
        lastH = h;
        lastCorner = cornerRadiusPx;
        lastRimOnly = rimOnlyMode;
        lastEffectiveLens3D = effectiveLens3D;
        lastActiveGlow = activeGlowMode;

        float r = Math.min(cornerRadiusPx, Math.min(w, h) * 0.5f);
        float rimStroke = effectiveLens3D
            ? Math.max(3.6f, 2.05f * density)
            : Math.max(2.0f, 1.15f * density);
        float grooveStroke = effectiveLens3D
            ? Math.max(2.1f, 1.25f * density)
            : 0f;

        updateInsetsOnly();

        boolean useAdaptiveRgb = adaptiveTint && adaptiveColorRgb != 0 && !"obsidian".equals(presetStyle) && !"obsidian".equals(glassTint);
        boolean isRgbPrism = !useAdaptiveRgb && "rgb_prism".equals(glassTint);
        boolean isCustomRgb = !useAdaptiveRgb && "custom_rgb".equals(glassTint);
        int[] tintRgb;
        if (useAdaptiveRgb) {
            tintRgb = new int[]{Color.red(adaptiveColorRgb), Color.green(adaptiveColorRgb), Color.blue(adaptiveColorRgb)};
        } else if (isCustomRgb) {
            tintRgb = new int[]{Color.red(customColorRgb), Color.green(customColorRgb), Color.blue(customColorRgb)};
        } else {
            tintRgb = resolveGlassTintRgb(glassTint, presetStyle);
        }
        int rC = tintRgb[0];
        int gC = tintRgb[1];
        int bC = tintRgb[2];

        // 1. Optical Crystal Body Fill
        boolean tinted = useAdaptiveRgb || isCustomRgb || isRgbPrism || !"crystal".equals(glassTint);
        drawBody = true;
        if (rimOnlyMode) {
            if (!tinted) {
                drawBody = false;
                bodyPaint.setShader(null);
            } else if (isRgbPrism) {
                int aRimRgb = (int) (Math.min(0.24f, Math.max(0.10f, glassOpacity * 1.4f)) * 255);
                bodyPaint.setShader(new LinearGradient(
                    0f, 0f, w, h,
                    new int[]{
                        Color.argb(aRimRgb, 255, 59, 92),
                        Color.argb((int) (aRimRgb * 0.45f), 0, 229, 255),
                        Color.argb(aRimRgb, 192, 64, 251)
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP
                ));
            } else {
                int aTintEdge = (int) (Math.min(0.32f, Math.max(0.16f, glassOpacity * 1.8f)) * 255);
                int aTintCore = (int) (Math.min(0.15f, Math.max(0.06f, glassOpacity * 0.65f)) * 255);
                bodyPaint.setShader(new LinearGradient(
                    0f, 0f, w, h,
                    new int[]{
                        Color.argb(aTintEdge, rC, gC, bC),
                        Color.argb(aTintCore, rC, gC, bC),
                        Color.argb((int) (aTintEdge * 0.75f), rC, gC, bC)
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP
                ));
            }
        } else if (activeGlowMode) {
            int aTop = (int) (Math.min(0.32f, glassOpacity + 0.16f) * 255);
            int aMid = (int) (Math.min(0.18f, glassOpacity + 0.06f) * 255);
            bodyPaint.setShader(new LinearGradient(
                0f, 0f, w, h,
                new int[]{
                    Color.argb(aTop, mixRgb(255, rC, 0.45f), mixRgb(255, gC, 0.45f), mixRgb(255, bC, 0.45f)),
                    Color.argb(aMid, rC, gC, bC),
                    Color.argb((int) (aTop * 0.85f), mixRgb(255, rC, 0.35f), mixRgb(255, gC, 0.35f), mixRgb(255, bC, 0.35f))
                },
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP
            ));
        } else if ("obsidian".equals(presetStyle) || (!useAdaptiveRgb && "obsidian".equals(glassTint))) {
            int aTop = (int) (Math.min(0.46f, glassOpacity + 0.22f) * 255);
            int aMid = (int) (Math.min(0.30f, glassOpacity + 0.12f) * 255);
            bodyPaint.setShader(new LinearGradient(
                0f, 0f, w, h,
                new int[]{
                    Color.argb(aTop, 28, 38, 58),
                    Color.argb(aMid, 10, 14, 24),
                    Color.argb(aTop, 20, 28, 46)
                },
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP
            ));
        } else if (refractionEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !tinted && "ios_clear".equals(presetStyle)) {
            if (cachedAgslShader == null) {
                cachedAgslShader = LiquidGlassShaders.createSurfaceShader(
                    w, h, r, glassOpacity, specularStrength, darkMode
                );
            } else {
                LiquidGlassShaders.updateSurfaceShader(
                    cachedAgslShader, w, h, r, glassOpacity, specularStrength, darkMode
                );
            }
            if (cachedAgslShader != null) {
                bodyPaint.setShader(cachedAgslShader);
            } else {
                setTintedCrystalFill(w, h, rC, gC, bC, tinted);
            }
        } else if (isRgbPrism) {
            int aRgbEdge = (int) (Math.min(0.36f, Math.max(0.16f, glassOpacity * 2.0f + 0.08f)) * 255);
            int aRgbMid = (int) (Math.min(0.20f, Math.max(0.06f, glassOpacity * 0.9f + 0.03f)) * 255);
            bodyPaint.setShader(new LinearGradient(
                0f, 0f, w, h,
                new int[]{
                    Color.argb(aRgbEdge, 255, 59, 92),
                    Color.argb(aRgbMid, 34, 229, 138),
                    Color.argb(aRgbMid, 0, 229, 255),
                    Color.argb(aRgbEdge, 192, 64, 251)
                },
                new float[]{0f, 0.34f, 0.68f, 1f},
                Shader.TileMode.CLAMP
            ));
        } else {
            setTintedCrystalFill(w, h, rC, gC, bC, tinted);
        }

        // 2. Subtle Top Crystal Gloss (skip in rimOnlyMode when un-tinted to preserve slider fill crispness)
        int glossAlpha = (int) (specularStrength * (rimOnlyMode ? 14 : (tinted ? 44 : (effectiveLens3D ? 38 : 28))));
        drawTopGloss = glossAlpha > 2 && !(rimOnlyMode && !tinted);
        if (drawTopGloss) {
            int gR = tinted ? Math.min(255, (255 + rC) / 2) : 255;
            int gG = tinted ? Math.min(255, (255 + gC) / 2) : 255;
            int gB = tinted ? Math.min(255, (255 + bC) / 2) : 255;
            topGlossPaint.setShader(new LinearGradient(
                0f, 0f, 0f, Math.min(h * 0.24f, 32f * density),
                Color.argb(glossAlpha, gR, gG, gB),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            ));
        } else {
            topGlossPaint.setShader(null);
        }

        // 3. Conic Opposing Diamond Specular Rim (sculpted 3D lens edge when effectiveLens3D is active)
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(rimStroke);
        if (isRgbPrism) {
            int aSpec = (int) (specularStrength * 255);
            rimSweep = new SweepGradient(
                w * 0.5f,
                h * 0.5f,
                new int[]{
                    Color.argb(aSpec, 255, 59, 92),
                    Color.argb(aSpec, 255, 212, 59),
                    Color.argb(aSpec, 34, 229, 138),
                    Color.argb(aSpec, 0, 229, 255),
                    Color.argb(aSpec, 79, 124, 255),
                    Color.argb(aSpec, 224, 64, 251),
                    Color.argb(aSpec, 255, 59, 92)
                },
                new float[]{0f, 0.16f, 0.33f, 0.50f, 0.67f, 0.84f, 1.0f}
            );
        } else {
            int peakR = tinted ? mixRgb(255, rC, 0.35f) : 255;
            int peakG = tinted ? mixRgb(255, gC, 0.35f) : 255;
            int peakB = tinted ? mixRgb(255, bC, 0.35f) : 255;
            int cPeak = Color.argb((int) (specularStrength * (effectiveLens3D ? 255 : 250)), peakR, peakG, peakB);
            int cIcy = Color.argb((int) (specularStrength * (effectiveLens3D ? 226 : (tinted ? 232 : 175))), Math.min(255, rC + 25), Math.min(255, gC + 25), Math.min(255, bC + 25));
            int cQuiet = Color.argb((int) (specularStrength * (effectiveLens3D ? 64 : (tinted ? 96 : 34))), rC, gC, bC);
            int cBounce = Color.argb((int) (specularStrength * (effectiveLens3D ? 245 : 224)), peakR, peakG, peakB);
            int cWarm = effectiveLens3D
                ? Color.argb((int) (specularStrength * 165), 255, 212, 204)
                : cQuiet;

            rimSweep = new SweepGradient(
                w * 0.5f,
                h * 0.5f,
                new int[]{cQuiet, cBounce, cWarm, cIcy, cPeak, cQuiet},
                new float[]{0.0f, 0.14f, 0.34f, 0.54f, 0.66f, 1.0f}
            );
        }
        rimMatrix.setRotate(-15f + tiltAngleOffset, w * 0.5f, h * 0.5f);
        rimSweep.setLocalMatrix(rimMatrix);
        rimPaint.setShader(rimSweep);

        // 3b. Dark Refractive Inner Meniscus Groove (sculpts 3D rounded water-lens depth)
        if (effectiveLens3D) {
            darkGroovePaint.setStyle(Paint.Style.STROKE);
            darkGroovePaint.setStrokeWidth(grooveStroke);
            grooveSweep = new SweepGradient(
                w * 0.5f,
                h * 0.5f,
                new int[]{
                    Color.argb(122, 6, 8, 14),
                    Color.argb(58, 10, 14, 22),
                    Color.argb(136, 5, 7, 12),
                    Color.argb(66, 12, 16, 26),
                    Color.argb(122, 6, 8, 14)
                },
                new float[]{0f, 0.25f, 0.5f, 0.78f, 1f}
            );
            grooveSweep.setLocalMatrix(rimMatrix);
            darkGroovePaint.setShader(grooveSweep);
        } else {
            grooveSweep = null;
            darkGroovePaint.setShader(null);
            darkGroovePaint.setColor(Color.TRANSPARENT);
        }

        // 4. Inner Optical Prismatic Bevel
        innerBevelPaint.setStyle(Paint.Style.STROKE);
        innerBevelPaint.setStrokeWidth(Math.max(1.2f, (effectiveLens3D ? 1.05f : (tinted ? 1.0f : 0.65f)) * density));
        if (isRgbPrism) {
            int aBevel = (int) (specularStrength * 185);
            innerBevelPaint.setShader(new LinearGradient(
                0f, 0f, w, h,
                new int[]{
                    Color.argb(aBevel, 255, 59, 92),
                    Color.argb(aBevel, 34, 229, 138),
                    Color.argb(aBevel, 0, 229, 255),
                    Color.argb(aBevel, 224, 64, 251)
                },
                new float[]{0f, 0.34f, 0.68f, 1f},
                Shader.TileMode.CLAMP
            ));
        } else {
            innerBevelPaint.setShader(new LinearGradient(
                0f, 0f, w, h,
                new int[]{
                    Color.argb((int) (specularStrength * (effectiveLens3D ? 172 : (tinted ? 168 : 96))), rC, gC, bC),
                    Color.argb(tinted ? 28 : 0, rC, gC, bC),
                    Color.argb((int) (specularStrength * (effectiveLens3D ? 142 : (tinted ? 120 : 58))), rC, gC, bC)
                },
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP
            ));
        }

        // 5. Outer dark contrast hairline
        outerHairlinePaint.setStyle(Paint.Style.STROKE);
        outerHairlinePaint.setStrokeWidth(Math.max(1.0f, 0.55f * density));
        outerHairlinePaint.setColor(Color.argb(effectiveLens3D ? 82 : 42, 0, 0, 0));
    }

    private void setTintedCrystalFill(float w, float h, int rC, int gC, int bC, boolean tinted) {
        float baseOp = tinted ? Math.max(0.14f, glassOpacity) : glassOpacity;
        int aEdge = (int) ((tinted ? Math.min(0.46f, baseOp * 2.2f + 0.10f) : Math.min(0.24f, baseOp * 1.4f)) * 255);
        int aCore = (int) ((tinted ? Math.min(0.28f, baseOp * 1.15f + 0.05f) : Math.max(0.025f, baseOp * 0.32f)) * 255);
        bodyPaint.setShader(new LinearGradient(
            0f, 0f, w, h,
            new int[]{
                Color.argb(aEdge, rC, gC, bC),
                Color.argb(aCore, rC, gC, bC),
                Color.argb((int) (aEdge * 0.85f), rC, gC, bC)
            },
            new float[]{0f, 0.5f, 1f},
            Shader.TileMode.CLAMP
        ));
    }

    private static int mixRgb(int a, int b, float t) {
        return Math.max(0, Math.min(255, Math.round(a * (1f - t) + b * t)));
    }

    private static int[] resolveGlassTintRgb(String tint, String preset) {
        if ("frosted_milk".equals(preset) && "crystal".equals(tint)) {
            return new int[]{244, 248, 255};
        }
        switch (tint) {
            case "azure":
                return new int[]{56, 189, 255};
            case "cyan":
                return new int[]{0, 229, 255};
            case "cobalt":
                return new int[]{59, 130, 246};
            case "indigo":
                return new int[]{110, 118, 255};
            case "amethyst":
                return new int[]{178, 102, 255};
            case "crimson":
                return new int[]{244, 63, 94};
            case "coral":
                return new int[]{255, 114, 94};
            case "emerald":
                return new int[]{36, 224, 168};
            case "mint":
                return new int[]{45, 212, 191};
            case "rose":
                return new int[]{255, 102, 168};
            case "amber":
                return new int[]{255, 196, 64};
            case "obsidian":
                return new int[]{22, 30, 46};
            default:
                return new int[]{245, 250, 255};
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        updateEffectiveBounds();
        if (effectiveBounds.isEmpty()) return;
        float w = effectiveBounds.width();
        float h = effectiveBounds.height();
        if (w <= 1f || h <= 1f) return;
        if (w != lastW || h != lastH) {
            rebuildShadersIfDirty(false);
        }
        float r = Math.min(cornerRadiusPx, Math.min(w, h) * 0.5f);
        float rimStroke = rimPaint.getStrokeWidth();
        float grooveStroke = darkGroovePaint.getStrokeWidth();
        float bevelInset = rimStroke + grooveStroke + 0.75f * density;

        if (drawBody) {
            canvas.drawRoundRect(effectiveBounds, r, r, bodyPaint);
        }
        if (drawTopGloss) {
            canvas.drawRoundRect(effectiveBounds, r, r, topGlossPaint);
        }
        canvas.drawRoundRect(bevelRect, Math.max(0f, r - bevelInset), Math.max(0f, r - bevelInset), innerBevelPaint);
        if (lastEffectiveLens3D && grooveStroke > 0f) {
            float grooveInset = rimStroke + grooveStroke * 0.45f;
            canvas.drawRoundRect(grooveRect, Math.max(0f, r - grooveInset), Math.max(0f, r - grooveInset), darkGroovePaint);
        }
        canvas.drawRoundRect(rimRect, Math.max(0f, r - rimStroke * 0.5f), Math.max(0f, r - rimStroke * 0.5f), rimPaint);
        canvas.drawRoundRect(outerRect, Math.max(0f, r - 0.4f), Math.max(0f, r - 0.4f), outerHairlinePaint);
    }

    @Override
    public void setAlpha(int alpha) {
        bodyPaint.setAlpha(alpha);
        topGlossPaint.setAlpha(alpha);
        rimPaint.setAlpha(alpha);
        darkGroovePaint.setAlpha(alpha);
        innerBevelPaint.setAlpha(alpha);
        outerHairlinePaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        bodyPaint.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
