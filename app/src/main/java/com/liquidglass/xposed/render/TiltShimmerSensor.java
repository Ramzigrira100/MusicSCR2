package com.liquidglass.xposed.render;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import com.liquidglass.xposed.LiquidGlassConfig;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Low-power Gyroscope/Gravity Specular Shimmer controller.
 * Smoothly rotates the crystal SweepGradient rim highlight as the user tilts the phone,
 * automatically pausing when screen turns off or tilt change is below threshold.
 */
public final class TiltShimmerSensor implements SensorEventListener {

    private static final TiltShimmerSensor INSTANCE = new TiltShimmerSensor();
    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);

    private SensorManager sensorManager;
    private Sensor gravitySensor;
    private PowerManager powerManager;
    private LiquidGlassConfig config;
    private Handler mainHandler;

    private boolean registered = false;
    private int currentSensorDelay = SensorManager.SENSOR_DELAY_UI;
    private float smoothedAngle = 0f;
    private float lastDispatchedAngle = 0f;
    private long lastDispatchMs = 0L;

    private TiltShimmerSensor() {}

    public static void ensureStarted(Context context, LiquidGlassConfig cfg) {
        if (context == null || cfg == null) return;
        INSTANCE.config = cfg;
        AdaptivePerformanceEngine.init(context);
        if (INITIALIZED.compareAndSet(false, true)) {
            INSTANCE.setup(context.getApplicationContext() != null ? context.getApplicationContext() : context);
        }
        INSTANCE.syncSensorState();
    }

    public static void syncEnabledState(LiquidGlassConfig cfg) {
        INSTANCE.config = cfg;
        INSTANCE.syncSensorState();
    }

    private void setup(Context appCtx) {
        try {
            sensorManager = (SensorManager) appCtx.getSystemService(Context.SENSOR_SERVICE);
            powerManager = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            if (sensorManager != null) {
                gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if (gravitySensor == null) {
                    gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                }
            }

            IntentFilter screenFilter = new IntentFilter();
            screenFilter.addAction(Intent.ACTION_SCREEN_OFF);
            screenFilter.addAction(Intent.ACTION_SCREEN_ON);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        if (intent == null) return;
                        if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                            unregisterSensor();
                        } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                            syncSensorState();
                        }
                    }
                }, screenFilter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                appCtx.registerReceiver(new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        if (intent == null) return;
                        if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                            unregisterSensor();
                        } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                            syncSensorState();
                        }
                    }
                }, screenFilter);
            }
        } catch (Throwable ignored) {
        }
    }

    private synchronized void syncSensorState() {
        if (sensorManager == null || gravitySensor == null || config == null) return;
        boolean interactive = powerManager == null || powerManager.isInteractive();
        int desiredDelay = AdaptivePerformanceEngine.isHighRefreshPreferred(config)
            ? SensorManager.SENSOR_DELAY_GAME
            : SensorManager.SENSOR_DELAY_UI;

        if (config.gyroShimmer && interactive) {
            if (registered && desiredDelay != currentSensorDelay) {
                unregisterSensor();
            }
            if (!registered) {
                try {
                    if (mainHandler == null) {
                        mainHandler = new Handler(Looper.getMainLooper());
                    }
                    currentSensorDelay = desiredDelay;
                    sensorManager.registerListener(this, gravitySensor, desiredDelay, mainHandler);
                    registered = true;
                } catch (Throwable ignored) {}
            }
        } else {
            unregisterSensor();
            GlassAttachmentHelper.updateTiltAngle(0f);
        }
    }

    private synchronized void unregisterSensor() {
        if (registered && sensorManager != null) {
            try {
                sensorManager.unregisterListener(this);
            } catch (Throwable ignored) {}
            registered = false;
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (config == null || !config.gyroShimmer || event == null || event.values == null || event.values.length < 2) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        long minIntervalMs = AdaptivePerformanceEngine.getGyroIntervalMs(config);
        if (now - lastDispatchMs < minIntervalMs) return;

        // Map horizontal + vertical tilt cleanly to a [-48, +48] degree diamond rim shimmer offset
        float gx = event.values[0];
        float gy = event.values[1];
        float rawAngle = (gx * 5.2f) + ((gy - 6.0f) * 2.4f);
        if (rawAngle > 48f) rawAngle = 48f;
        if (rawAngle < -48f) rawAngle = -48f;

        smoothedAngle = smoothedAngle * 0.72f + rawAngle * 0.28f;
        float minDelta = AdaptivePerformanceEngine.getGyroMinAngleDelta(config);
        if (Math.abs(smoothedAngle - lastDispatchedAngle) < minDelta) {
            return;
        }
        lastDispatchedAngle = smoothedAngle;
        lastDispatchMs = now;
        GlassAttachmentHelper.updateTiltAngle(smoothedAngle);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
