package com.liquidglass.xposed.ui;

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.View;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.liquidglass.xposed.LiquidGlassConfig;
import com.liquidglass.xposed.R;
import com.liquidglass.xposed.anim.IconAnimator;
import com.liquidglass.xposed.render.AdaptivePerformanceEngine;
import com.liquidglass.xposed.render.AdaptiveTintManager;
import com.liquidglass.xposed.render.GlassAttachmentHelper;
import com.liquidglass.xposed.render.LiquidGlassDrawable;
import com.liquidglass.xposed.root.RootHelper;

import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private LiquidGlassConfig config;
    private SharedPreferences prefs;
    private LiquidGlassDrawable previewDrawable;

    private TextView tvLsposedStatus;
    private TextView tvRootStatus;
    private TextView tvBlurStatus;
    private TextView tvBlurVal;
    private TextView tvOpacityVal;
    private TextView tvSpecularVal;
    private TextView tvCornerVal;

    private SeekBar seekBlur;
    private SeekBar seekOpacity;
    private SeekBar seekSpecular;
    private SeekBar seekCorner;

    private MaterialSwitch swRefraction;
    private MaterialSwitch swCcLensBevel;
    private MaterialSwitch swGlassIcons;
    private MaterialSwitch swAdaptiveTint;
    private MaterialSwitch swGyroShimmer;
    private MaterialSwitch swSafetyWatchdog;
    private MaterialSwitch swIconAnimations;
    private MaterialSwitch swNotifications;
    private MaterialSwitch swQs;
    private MaterialSwitch swLockscreen;
    private MaterialSwitch swVolume;
    private MaterialSwitch swDock;
    private MaterialSwitch swDialogs;
    private MaterialSwitch swAiAdaptive;

    private TextView tvAiTierStatus;
    private TextView tvAiHwMetrics;
    private TextView tvFpsLabel;

    private View viewRgbSwatch;
    private TextView tvRgbHex;
    private SeekBar seekRgbR;
    private SeekBar seekRgbG;
    private SeekBar seekRgbB;
    private final GradientDrawable rgbSwatchDrawable = new GradientDrawable();

    private View previewIcon;
    private boolean syncingUi = false;

    private final Handler telemetryHandler = new Handler(Looper.getMainLooper());
    private boolean telemetryActive = false;
    private int measuredFps = 60;
    private int frameCounter = 0;
    private long fpsWindowStartNs = 0L;

    private final Choreographer.FrameCallback fpsFrameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!telemetryActive) return;
            if (fpsWindowStartNs == 0L) {
                fpsWindowStartNs = frameTimeNanos;
            }
            frameCounter++;
            long elapsedNs = frameTimeNanos - fpsWindowStartNs;
            if (elapsedNs >= 1_000_000_000L) {
                measuredFps = Math.max(1, Math.round((frameCounter * 1_000_000_000f) / elapsedNs));
                frameCounter = 0;
                fpsWindowStartNs = frameTimeNanos;
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private final Runnable telemetryTick = new Runnable() {
        @Override
        public void run() {
            if (!telemetryActive) return;
            refreshAiTelemetry();
            telemetryHandler.postDelayed(this, 1800L);
        }
    };

    public static boolean isModuleActive() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = LiquidGlassConfig.openReadablePrefs(this);
        config = LiquidGlassConfig.fromContext(this);
        AdaptivePerformanceEngine.init(this);
        AdaptivePerformanceEngine.applyWindowRefreshRate(getWindow(), config);

        bindViews();
        syncUiFromConfig();
        refreshSystemStatus();
        refreshAiTelemetry();
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        telemetryActive = true;
        frameCounter = 0;
        fpsWindowStartNs = 0L;
        AdaptivePerformanceEngine.applyWindowRefreshRate(getWindow(), config);
        Choreographer.getInstance().postFrameCallback(fpsFrameCallback);
        telemetryHandler.removeCallbacks(telemetryTick);
        telemetryHandler.postDelayed(telemetryTick, 600L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        telemetryActive = false;
        Choreographer.getInstance().removeFrameCallback(fpsFrameCallback);
        telemetryHandler.removeCallbacks(telemetryTick);
    }

    private void bindViews() {
        tvLsposedStatus = findViewById(R.id.tv_lsposed_status);
        tvRootStatus = findViewById(R.id.tv_root_status);
        tvBlurStatus = findViewById(R.id.tv_blur_status);

        tvBlurVal = findViewById(R.id.tv_blur_val);
        tvOpacityVal = findViewById(R.id.tv_opacity_val);
        tvSpecularVal = findViewById(R.id.tv_specular_val);
        tvCornerVal = findViewById(R.id.tv_corner_val);

        seekBlur = findViewById(R.id.seek_blur);
        seekOpacity = findViewById(R.id.seek_opacity);
        seekSpecular = findViewById(R.id.seek_specular);
        seekCorner = findViewById(R.id.seek_corner);

        swRefraction = findViewById(R.id.sw_refraction);
        swCcLensBevel = findViewById(R.id.sw_cc_lens_bevel);
        swGlassIcons = findViewById(R.id.sw_glass_icons);
        swAdaptiveTint = findViewById(R.id.sw_adaptive_tint);
        swGyroShimmer = findViewById(R.id.sw_gyro_shimmer);
        swSafetyWatchdog = findViewById(R.id.sw_safety_watchdog);
        swIconAnimations = findViewById(R.id.sw_icon_animations);
        swNotifications = findViewById(R.id.sw_notifications);
        swQs = findViewById(R.id.sw_qs);
        swLockscreen = findViewById(R.id.sw_lockscreen);
        swVolume = findViewById(R.id.sw_volume);
        swDock = findViewById(R.id.sw_dock);
        swDialogs = findViewById(R.id.sw_dialogs);
        swAiAdaptive = findViewById(R.id.sw_ai_adaptive);

        tvAiTierStatus = findViewById(R.id.tv_ai_tier_status);
        tvAiHwMetrics = findViewById(R.id.tv_ai_hw_metrics);
        tvFpsLabel = findViewById(R.id.tv_fps_label);

        viewRgbSwatch = findViewById(R.id.view_rgb_swatch);
        tvRgbHex = findViewById(R.id.tv_rgb_hex);
        seekRgbR = findViewById(R.id.seek_rgb_r);
        seekRgbG = findViewById(R.id.seek_rgb_g);
        seekRgbB = findViewById(R.id.seek_rgb_b);
        if (viewRgbSwatch != null) {
            rgbSwatchDrawable.setCornerRadius(14f * getResources().getDisplayMetrics().density);
            rgbSwatchDrawable.setStroke((int) (1.2f * getResources().getDisplayMetrics().density), Color.parseColor("#66FFFFFF"));
            viewRgbSwatch.setBackground(rgbSwatchDrawable);
        }

        View backdrop = findViewById(R.id.preview_backdrop);
        GradientDrawable grad = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{Color.parseColor("#1D4ED8"), Color.parseColor("#7C3AED"), Color.parseColor("#DB2777"), Color.parseColor("#EA580C")}
        );
        grad.setCornerRadius(24f * getResources().getDisplayMetrics().density);
        backdrop.setBackground(grad);

        View previewCard = findViewById(R.id.preview_glass_card);
        previewIcon = findViewById(R.id.preview_icon);
        float density = getResources().getDisplayMetrics().density;
        previewDrawable = new LiquidGlassDrawable(config, density, true);
        previewDrawable.setAllowLensBevel3D(true);
        previewCard.setBackground(previewDrawable);
        GlassAttachmentHelper.attachControlCenterGlass(previewCard, config, config.cornerRadiusDp, false);
        if (previewIcon instanceof ImageView) {
            GlassAttachmentHelper.wrapImageViewIcon((ImageView) previewIcon, config);
        }
        AdaptiveTintManager.initForContext(this, config);
        previewCard.setOnClickListener(v -> {
            if (config.iconAnimations) {
                IconAnimator.animateSpringRelease(previewIcon, config.iconAnimStyle);
            }
        });
    }

    private void syncUiFromConfig() {
        syncingUi = true;
        try {
            seekBlur.setProgress(config.blurRadius);
            seekOpacity.setProgress(config.glassOpacity);
            seekSpecular.setProgress(config.specularIntensity);
            seekCorner.setProgress(config.cornerRadiusDp);

            swRefraction.setChecked(config.refractionEnabled);
            swCcLensBevel.setChecked(config.ccLensBevel);
            swGlassIcons.setChecked(config.glassIcons);
            swAdaptiveTint.setChecked(config.adaptiveTint);
            swGyroShimmer.setChecked(config.gyroShimmer);
            swSafetyWatchdog.setChecked(config.safetyWatchdog);
            swIconAnimations.setChecked(config.iconAnimations);
            swNotifications.setChecked(config.hookNotifications);
            swQs.setChecked(config.hookQuickSettings);
            swLockscreen.setChecked(config.hookLockscreen);
            swVolume.setChecked(config.hookVolumePanel);
            swDock.setChecked(config.hookLauncherDock);
            swDialogs.setChecked(config.hookDialogs);
            if (swAiAdaptive != null) swAiAdaptive.setChecked(config.aiAdaptiveMode);

            if (seekRgbR != null) seekRgbR.setProgress(Color.red(config.customColorRgb));
            if (seekRgbG != null) seekRgbG.setProgress(Color.green(config.customColorRgb));
            if (seekRgbB != null) seekRgbB.setProgress(Color.blue(config.customColorRgb));
        } finally {
            syncingUi = false;
        }

        updateLabelsAndPreview();
        refreshAiTelemetry();
        GlassAttachmentHelper.refreshAllAttached(config);
    }

    private void updateLabelsAndPreview() {
        tvBlurVal.setText("قوة الضبابية (Blur): " + config.blurRadius);
        tvOpacityVal.setText("تعتيم الزجاج (أقل = بلور ساطع أنقى): " + config.glassOpacity + "%");
        tvSpecularVal.setText("بريق الحواف الكريستالية: " + config.specularIntensity + "%");
        tvCornerVal.setText("استدارة الحواف: " + config.cornerRadiusDp + "dp");

        int rgb = config.customColorRgb;
        int rr = Color.red(rgb);
        int gg = Color.green(rgb);
        int bb = Color.blue(rgb);
        if (tvRgbHex != null) {
            tvRgbHex.setText(String.format("لون RGB مخصص: #%02X%02X%02X (%d, %d, %d)", rr, gg, bb, rr, gg, bb));
        }
        rgbSwatchDrawable.setColor(rgb);

        if (previewDrawable != null) {
            float density = getResources().getDisplayMetrics().density;
            previewDrawable.updateFromConfig(config, density);
        }
        if (previewIcon instanceof ImageView) {
            GlassAttachmentHelper.wrapImageViewIcon((ImageView) previewIcon, config);
            previewIcon.invalidate();
        }
        updateButtonSelections();
    }

    private void updateButtonSelections() {
        highlightButton(R.id.btn_quick_cc_lens, config.ccLensBevel, "#FB7185");
        highlightButton(R.id.btn_quick_glass_icons, config.glassIcons, "#38BDF8");
        highlightButton(R.id.btn_quick_adaptive_tint, config.adaptiveTint, "#24E0A8");
        highlightButton(R.id.btn_quick_gyro_shimmer, config.gyroShimmer, "#B266FF");

        String customHex = String.format("#%06X", 0xFFFFFF & config.customColorRgb);
        String icMode = config.ccIconColor != null ? config.ccIconColor : "original";
        highlightButton(R.id.btn_cc_icon_original, "original".equals(icMode), "#CBD5E1");
        highlightButton(R.id.btn_cc_icon_adaptive, "adaptive".equals(icMode), "#24E0A8");
        highlightButton(R.id.btn_cc_icon_rgb_prism, "rgb_prism".equals(icMode), "#00E5FF");
        highlightButton(R.id.btn_cc_icon_custom_rgb, "custom_rgb".equals(icMode), customHex);
        highlightButton(R.id.btn_cc_icon_white, "white".equals(icMode), "#FFFFFF");
        highlightButton(R.id.btn_cc_icon_crimson, "crimson".equals(icMode), "#F43F5E");
        highlightButton(R.id.btn_cc_icon_coral, "coral".equals(icMode), "#FB7185");
        highlightButton(R.id.btn_cc_icon_rose, "rose".equals(icMode), "#F472B6");
        highlightButton(R.id.btn_cc_icon_amber, "amber".equals(icMode), "#FBBF24");
        highlightButton(R.id.btn_cc_icon_emerald, "emerald".equals(icMode), "#34D399");
        highlightButton(R.id.btn_cc_icon_mint, "mint".equals(icMode), "#2DD4BF");
        highlightButton(R.id.btn_cc_icon_cyan, "cyan".equals(icMode), "#00E5FF");
        highlightButton(R.id.btn_cc_icon_azure, "azure".equals(icMode), "#38BDF8");
        highlightButton(R.id.btn_cc_icon_cobalt, "cobalt".equals(icMode), "#3B82F6");
        highlightButton(R.id.btn_cc_icon_indigo, "indigo".equals(icMode), "#818CF8");
        highlightButton(R.id.btn_cc_icon_amethyst, "amethyst".equals(icMode), "#C084FC");

        highlightButton(R.id.btn_preset_clear, "ios_clear".equals(config.presetStyle), "#38BDF8");
        highlightButton(R.id.btn_preset_milk, "frosted_milk".equals(config.presetStyle), "#E2E8F0");
        highlightButton(R.id.btn_preset_obsidian, "obsidian".equals(config.presetStyle), "#64748B");

        boolean manualTintActive = !config.adaptiveTint;
        highlightButton(R.id.btn_tint_crystal, manualTintActive && "crystal".equals(config.glassTint), "#FFFFFF");
        highlightButton(R.id.btn_tint_rgb_prism, manualTintActive && "rgb_prism".equals(config.glassTint), "#00E5FF");
        highlightButton(R.id.btn_tint_custom_rgb, manualTintActive && "custom_rgb".equals(config.glassTint), customHex);
        highlightButton(R.id.btn_tint_crimson, manualTintActive && "crimson".equals(config.glassTint), "#F43F5E");
        highlightButton(R.id.btn_tint_coral, manualTintActive && "coral".equals(config.glassTint), "#FF725E");
        highlightButton(R.id.btn_tint_rose, manualTintActive && "rose".equals(config.glassTint), "#FF66A8");
        highlightButton(R.id.btn_tint_amber, manualTintActive && "amber".equals(config.glassTint), "#FFC440");
        highlightButton(R.id.btn_tint_emerald, manualTintActive && "emerald".equals(config.glassTint), "#24E0A8");
        highlightButton(R.id.btn_tint_mint, manualTintActive && "mint".equals(config.glassTint), "#2DD4BF");
        highlightButton(R.id.btn_tint_cyan, manualTintActive && "cyan".equals(config.glassTint), "#00E5FF");
        highlightButton(R.id.btn_tint_azure, manualTintActive && "azure".equals(config.glassTint), "#38BDFF");
        highlightButton(R.id.btn_tint_cobalt, manualTintActive && "cobalt".equals(config.glassTint), "#3B82F6");
        highlightButton(R.id.btn_tint_indigo, manualTintActive && "indigo".equals(config.glassTint), "#6E76FF");
        highlightButton(R.id.btn_tint_amethyst, manualTintActive && "amethyst".equals(config.glassTint), "#B266FF");
        highlightButton(R.id.btn_tint_obsidian, manualTintActive && "obsidian".equals(config.glassTint), "#64748B");

        highlightButton(R.id.btn_apply_rgb_glass, manualTintActive && "custom_rgb".equals(config.glassTint), customHex);
        highlightButton(R.id.btn_apply_rgb_icons, "custom_rgb".equals(icMode), customHex);

        highlightButton(R.id.btn_anim_spring, "spring_bounce".equals(config.iconAnimStyle), "#38BDF8");
        highlightButton(R.id.btn_anim_elastic, "elastic_pop".equals(config.iconAnimStyle), "#38BDF8");
        highlightButton(R.id.btn_anim_pulse, "fluid_pulse".equals(config.iconAnimStyle), "#38BDF8");

        highlightButton(R.id.btn_fps_auto, config.targetFps == 0, "#34D399");
        highlightButton(R.id.btn_fps_60, config.targetFps == 60, "#38BDF8");
        highlightButton(R.id.btn_fps_90, config.targetFps == 90, "#38BDF8");
        highlightButton(R.id.btn_fps_120, config.targetFps == 120, "#A78BFA");
        highlightButton(R.id.btn_fps_144, config.targetFps == 144, "#F472B6");
    }

    private void highlightButton(int viewId, boolean active, String hexColor) {
        View v = findViewById(viewId);
        if (!(v instanceof MaterialButton)) return;
        MaterialButton btn = (MaterialButton) v;
        if (active) {
            int c = Color.parseColor(hexColor);
            int bg = Color.argb(46, Color.red(c), Color.green(c), Color.blue(c));
            btn.setBackgroundTintList(ColorStateList.valueOf(bg));
            btn.setStrokeColor(ColorStateList.valueOf(c));
            btn.setTextColor(c);
        } else {
            btn.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            btn.setStrokeColor(ColorStateList.valueOf(Color.parseColor("#334155")));
            btn.setTextColor(Color.parseColor("#CBD5E1"));
        }
    }

    private void refreshSystemStatus() {
        boolean active = isModuleActive();
        tvLsposedStatus.setText(active
            ? "LSPosed: مفعل ويعمل بنجاح (حد الأمان نشط)"
            : "LSPosed: غير مفعل (قم بتفعيله من تطبيق LSPosed)");
        tvLsposedStatus.setTextColor(getColor(active ? R.color.accent_emerald : R.color.accent_amber));

        boolean blurOn = RootHelper.isWindowBlurEnabled(this);
        tvBlurStatus.setText(blurOn
            ? "System Blur: مدعوم ومفعل"
            : "System Blur: معطل (اضغط زر التفعيل عبر Root)");

        RootHelper.checkRootAsync((hasRoot, msg) -> runOnUiThread(() -> {
            tvRootStatus.setText(hasRoot
                ? "Root (su): متاح ومصرح له"
                : "Root (su): غير متاح أو لم يتم منحه");
            tvRootStatus.setTextColor(getColor(hasRoot ? R.color.accent_emerald : R.color.accent_red));
        }));
    }

    private void setupListeners() {
        SeekBar.OnSeekBarChangeListener seekListener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (seekBar == seekBlur) config.blurRadius = Math.max(4, progress);
                else if (seekBar == seekOpacity) config.glassOpacity = Math.max(2, progress);
                else if (seekBar == seekSpecular) config.specularIntensity = progress;
                else if (seekBar == seekCorner) config.cornerRadiusDp = Math.max(8, progress);
                updateLabelsAndPreview();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                GlassAttachmentHelper.refreshAllAttached(config);
                saveConfig();
            }
        };

        seekBlur.setOnSeekBarChangeListener(seekListener);
        seekOpacity.setOnSeekBarChangeListener(seekListener);
        seekSpecular.setOnSeekBarChangeListener(seekListener);
        seekCorner.setOnSeekBarChangeListener(seekListener);

        SeekBar.OnSeekBarChangeListener rgbListener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int r = seekRgbR != null ? seekRgbR.getProgress() : 56;
                int g = seekRgbG != null ? seekRgbG.getProgress() : 189;
                int b = seekRgbB != null ? seekRgbB.getProgress() : 255;
                config.customColorRgb = Color.rgb(r, g, b);
                config.glassTint = "custom_rgb";
                config.adaptiveTint = false;
                if (swAdaptiveTint != null && swAdaptiveTint.isChecked()) {
                    syncingUi = true;
                    swAdaptiveTint.setChecked(false);
                    syncingUi = false;
                }
                updateLabelsAndPreview();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                GlassAttachmentHelper.refreshAllAttached(config);
                saveConfig();
            }
        };
        if (seekRgbR != null) seekRgbR.setOnSeekBarChangeListener(rgbListener);
        if (seekRgbG != null) seekRgbG.setOnSeekBarChangeListener(rgbListener);
        if (seekRgbB != null) seekRgbB.setOnSeekBarChangeListener(rgbListener);

        swRefraction.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.refractionEnabled = c; saveConfig(); updateLabelsAndPreview(); });
        swCcLensBevel.setOnCheckedChangeListener((b, c) -> {
            if (syncingUi) return;
            config.ccLensBevel = c;
            updateLabelsAndPreview();
            saveConfig();
        });
        swGlassIcons.setOnCheckedChangeListener((b, c) -> {
            if (syncingUi) return;
            config.glassIcons = c;
            updateLabelsAndPreview();
            saveConfig();
        });
        swAdaptiveTint.setOnCheckedChangeListener((b, c) -> {
            if (syncingUi) return;
            config.adaptiveTint = c;
            AdaptiveTintManager.syncToConfigAndRefresh(config);
            updateLabelsAndPreview();
            saveConfig();
        });
        swGyroShimmer.setOnCheckedChangeListener((b, c) -> {
            if (syncingUi) return;
            config.gyroShimmer = c;
            updateLabelsAndPreview();
            saveConfig();
        });

        findViewById(R.id.btn_quick_cc_lens).setOnClickListener(v -> {
            config.ccLensBevel = !config.ccLensBevel;
            syncUiFromConfig();
            saveConfig();
        });
        findViewById(R.id.btn_quick_glass_icons).setOnClickListener(v -> {
            config.glassIcons = !config.glassIcons;
            syncUiFromConfig();
            saveConfig();
        });
        findViewById(R.id.btn_quick_adaptive_tint).setOnClickListener(v -> {
            config.adaptiveTint = !config.adaptiveTint;
            AdaptiveTintManager.syncToConfigAndRefresh(config);
            syncUiFromConfig();
            saveConfig();
        });
        findViewById(R.id.btn_quick_gyro_shimmer).setOnClickListener(v -> {
            config.gyroShimmer = !config.gyroShimmer;
            syncUiFromConfig();
            saveConfig();
        });
        swSafetyWatchdog.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.safetyWatchdog = c; saveConfig(); });
        swIconAnimations.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.iconAnimations = c; saveConfig(); });
        swNotifications.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.hookNotifications = c; saveConfig(); });
        swQs.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.hookQuickSettings = c; saveConfig(); });
        swLockscreen.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.hookLockscreen = c; saveConfig(); });
        swVolume.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.hookVolumePanel = c; saveConfig(); });
        swDock.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.hookLauncherDock = c; saveConfig(); });
        swDialogs.setOnCheckedChangeListener((b, c) -> { if (syncingUi) return; config.hookDialogs = c; saveConfig(); });
        if (swAiAdaptive != null) {
            swAiAdaptive.setOnCheckedChangeListener((b, c) -> {
                if (syncingUi) return;
                config.aiAdaptiveMode = c;
                AdaptivePerformanceEngine.applyWindowRefreshRate(getWindow(), config);
                syncUiFromConfig();
                saveConfig();
            });
        }

        findViewById(R.id.btn_fps_auto).setOnClickListener(v -> applyTargetFps(0));
        findViewById(R.id.btn_fps_60).setOnClickListener(v -> applyTargetFps(60));
        findViewById(R.id.btn_fps_90).setOnClickListener(v -> applyTargetFps(90));
        findViewById(R.id.btn_fps_120).setOnClickListener(v -> applyTargetFps(120));
        findViewById(R.id.btn_fps_144).setOnClickListener(v -> applyTargetFps(144));

        MaterialButton btnClear = findViewById(R.id.btn_preset_clear);
        MaterialButton btnMilk = findViewById(R.id.btn_preset_milk);
        MaterialButton btnObsidian = findViewById(R.id.btn_preset_obsidian);

        btnClear.setOnClickListener(v -> applyPreset("ios_clear", 44, 6, 94, 28, true));
        btnMilk.setOnClickListener(v -> applyPreset("frosted_milk", 52, 24, 78, 28, true));
        btnObsidian.setOnClickListener(v -> applyPreset("obsidian", 48, 22, 86, 28, true));

        findViewById(R.id.btn_tint_crystal).setOnClickListener(v -> applyGlassTint("crystal"));
        findViewById(R.id.btn_tint_rgb_prism).setOnClickListener(v -> applyGlassTint("rgb_prism"));
        findViewById(R.id.btn_tint_custom_rgb).setOnClickListener(v -> applyGlassTint("custom_rgb"));
        findViewById(R.id.btn_tint_crimson).setOnClickListener(v -> applyGlassTint("crimson"));
        findViewById(R.id.btn_tint_coral).setOnClickListener(v -> applyGlassTint("coral"));
        findViewById(R.id.btn_tint_rose).setOnClickListener(v -> applyGlassTint("rose"));
        findViewById(R.id.btn_tint_amber).setOnClickListener(v -> applyGlassTint("amber"));
        findViewById(R.id.btn_tint_emerald).setOnClickListener(v -> applyGlassTint("emerald"));
        findViewById(R.id.btn_tint_mint).setOnClickListener(v -> applyGlassTint("mint"));
        findViewById(R.id.btn_tint_cyan).setOnClickListener(v -> applyGlassTint("cyan"));
        findViewById(R.id.btn_tint_azure).setOnClickListener(v -> applyGlassTint("azure"));
        findViewById(R.id.btn_tint_cobalt).setOnClickListener(v -> applyGlassTint("cobalt"));
        findViewById(R.id.btn_tint_indigo).setOnClickListener(v -> applyGlassTint("indigo"));
        findViewById(R.id.btn_tint_amethyst).setOnClickListener(v -> applyGlassTint("amethyst"));
        findViewById(R.id.btn_tint_obsidian).setOnClickListener(v -> applyGlassTint("obsidian"));

        findViewById(R.id.btn_apply_rgb_glass).setOnClickListener(v -> applyGlassTint("custom_rgb"));
        findViewById(R.id.btn_apply_rgb_icons).setOnClickListener(v -> applyCcIconColor("custom_rgb"));

        findViewById(R.id.btn_cc_icon_original).setOnClickListener(v -> applyCcIconColor("original"));
        findViewById(R.id.btn_cc_icon_adaptive).setOnClickListener(v -> applyCcIconColor("adaptive"));
        findViewById(R.id.btn_cc_icon_rgb_prism).setOnClickListener(v -> applyCcIconColor("rgb_prism"));
        findViewById(R.id.btn_cc_icon_custom_rgb).setOnClickListener(v -> applyCcIconColor("custom_rgb"));
        findViewById(R.id.btn_cc_icon_white).setOnClickListener(v -> applyCcIconColor("white"));
        findViewById(R.id.btn_cc_icon_crimson).setOnClickListener(v -> applyCcIconColor("crimson"));
        findViewById(R.id.btn_cc_icon_coral).setOnClickListener(v -> applyCcIconColor("coral"));
        findViewById(R.id.btn_cc_icon_rose).setOnClickListener(v -> applyCcIconColor("rose"));
        findViewById(R.id.btn_cc_icon_amber).setOnClickListener(v -> applyCcIconColor("amber"));
        findViewById(R.id.btn_cc_icon_emerald).setOnClickListener(v -> applyCcIconColor("emerald"));
        findViewById(R.id.btn_cc_icon_mint).setOnClickListener(v -> applyCcIconColor("mint"));
        findViewById(R.id.btn_cc_icon_cyan).setOnClickListener(v -> applyCcIconColor("cyan"));
        findViewById(R.id.btn_cc_icon_azure).setOnClickListener(v -> applyCcIconColor("azure"));
        findViewById(R.id.btn_cc_icon_cobalt).setOnClickListener(v -> applyCcIconColor("cobalt"));
        findViewById(R.id.btn_cc_icon_indigo).setOnClickListener(v -> applyCcIconColor("indigo"));
        findViewById(R.id.btn_cc_icon_amethyst).setOnClickListener(v -> applyCcIconColor("amethyst"));

        findViewById(R.id.btn_anim_spring).setOnClickListener(v -> applyAnimStyle("spring_bounce"));
        findViewById(R.id.btn_anim_elastic).setOnClickListener(v -> applyAnimStyle("elastic_pop"));
        findViewById(R.id.btn_anim_pulse).setOnClickListener(v -> applyAnimStyle("fluid_pulse"));

        findViewById(R.id.btn_enable_blur).setOnClickListener(v ->
            RootHelper.enableWindowBlurAsync((ok, msg) -> runOnUiThread(() -> {
                Toast.makeText(this, ok ? "تم تفعيل ضبابية النظام" : "فشل: " + msg, Toast.LENGTH_SHORT).show();
                refreshSystemStatus();
            }))
        );

        findViewById(R.id.btn_restart_systemui).setOnClickListener(v ->
            RootHelper.restartSystemUIAsync((ok, msg) -> runOnUiThread(() ->
                Toast.makeText(this, ok ? "جاري إعادة تشغيل واجهة النظام..." : "فشل: " + msg, Toast.LENGTH_SHORT).show()
            ))
        );
    }

    private void applyTargetFps(int fps) {
        config.targetFps = fps;
        AdaptivePerformanceEngine.applyWindowRefreshRate(getWindow(), config);
        syncUiFromConfig();
        saveConfig();
        int maxHz = AdaptivePerformanceEngine.getMaxDisplayHz();
        if (fps > maxHz) {
            Toast.makeText(this, "الشاشة تدعم حتى " + maxHz + "Hz — سيتم استخدام أعلى معدل متاح", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshAiTelemetry() {
        if (tvAiTierStatus == null || tvAiHwMetrics == null || config == null) return;
        AdaptivePerformanceEngine.TelemetrySnapshot snap = AdaptivePerformanceEngine.getSnapshot(this, config);
        String tierName;
        int colorHex;
        if (!config.aiAdaptiveMode) {
            tierName = "يدوي ثابت";
            colorHex = Color.parseColor("#38BDF8");
        } else {
            switch (snap.tier) {
                case AdaptivePerformanceEngine.TIER_ULTRA:
                    tierName = "أداء فائق (Ultra)";
                    colorHex = Color.parseColor("#34D399");
                    break;
                case AdaptivePerformanceEngine.TIER_BALANCED:
                    tierName = "متوازن ذكي (Balanced)";
                    colorHex = Color.parseColor("#38BDF8");
                    break;
                case AdaptivePerformanceEngine.TIER_EFFICIENT:
                    tierName = "موفر موارد (Efficient)";
                    colorHex = Color.parseColor("#FBBF24");
                    break;
                default:
                    tierName = "حماية وتوفير أقصى (Eco)";
                    colorHex = Color.parseColor("#FB7185");
                    break;
            }
        }
        tvAiTierStatus.setText(String.format(
            Locale.US,
            "%s • الهدف الفعلي: %d FPS • جودة الضبابية: %d%% • نقاط الجهاز: %d%%",
            tierName,
            snap.effectiveFps,
            Math.round(snap.blurScale * 100f),
            snap.aiScore
        ));
        tvAiTierStatus.setTextColor(colorHex);

        String chargeTag = snap.isCharging ? "⚡شحن" : (snap.powerSaveMode ? "🔋توفير" : "🔋");
        tvAiHwMetrics.setText(String.format(
            Locale.US,
            "المعالج: %d أنوية (%d%%) • الرام: %d%% (%dMB متاح) • %s %d%% (%.1f°C) • الشاشة: %dHz (أقصى %dHz) • الفعلي: %d FPS",
            snap.cpuCores,
            snap.cpuLoadPct,
            snap.ramUsedPct,
            snap.availRamMb,
            chargeTag,
            snap.batteryPct,
            snap.batteryTempC,
            snap.currentDisplayHz,
            snap.maxDisplayHz,
            measuredFps
        ));
        if (tvFpsLabel != null) {
            tvFpsLabel.setText(String.format(
                Locale.US,
                "معدل الإطارات المستهدف (شاشة جهازك تدعم حتى %dHz):",
                snap.maxDisplayHz
            ));
        }
    }

    private void applyGlassTint(String tint) {
        config.glassTint = tint;
        config.adaptiveTint = false;
        syncUiFromConfig();
        saveConfig();
    }

    private void applyCcIconColor(String mode) {
        config.ccIconColor = mode;
        syncUiFromConfig();
        saveConfig();
    }

    private void applyAnimStyle(String style) {
        config.iconAnimStyle = style;
        config.iconAnimations = true;
        swIconAnimations.setChecked(true);
        updateButtonSelections();
        saveConfig();
        IconAnimator.animateSpringRelease(previewIcon, style);
    }

    private void applyPreset(String name, int blur, int opacity, int specular, int corner, boolean refraction) {
        config.presetStyle = name;
        config.blurRadius = blur;
        config.glassOpacity = opacity;
        config.specularIntensity = specular;
        config.cornerRadiusDp = corner;
        config.refractionEnabled = refraction;
        syncUiFromConfig();
        saveConfig();
    }

    private void saveConfig() {
        if (prefs != null) {
            config.saveTo(prefs);
        }
        try {
            sendBroadcast(config.toIntent());
        } catch (Throwable ignored) {}
    }
}
