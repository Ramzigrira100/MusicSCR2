package com.liquidglass.xposed.anim;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import com.liquidglass.xposed.LiquidGlassConfig;
import com.liquidglass.xposed.render.AdaptivePerformanceEngine;

public final class IconAnimator {

    private static final int TAG_ANIM_HOOKED = 0x7F110099;
    private static volatile float durationScale = 1.0f;

    private IconAnimator() {}

    public static void syncFromConfig(LiquidGlassConfig config) {
        durationScale = AdaptivePerformanceEngine.getAnimDurationScale(config);
    }

    private static long scaledDuration(long baseMs) {
        return Math.max(70L, Math.round(baseMs * durationScale));
    }

    public static void attachSpringTouch(View target, String animStyle) {
        if (target == null) return;
        if (Boolean.TRUE.equals(target.getTag(TAG_ANIM_HOOKED))) return;
        target.setTag(TAG_ANIM_HOOKED, Boolean.TRUE);

        // Animate smoothly on press & release without consuming touch events
        target.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    animatePressDown(v, animStyle);
                    break;
                case MotionEvent.ACTION_UP:
                    animateSpringRelease(v, animStyle);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    animateSettle(v);
                    break;
            }
            return false;
        });
    }

    public static void animatePressDown(View v, String animStyle) {
        if (v == null) return;
        v.animate().cancel();
        float targetScale = "elastic_pop".equals(animStyle) ? 0.84f : 0.90f;
        v.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .alpha(0.92f)
            .setDuration(scaledDuration(110))
            .setInterpolator(new DecelerateInterpolator(1.6f))
            .start();
    }

    public static void animateSpringRelease(View v, String animStyle) {
        if (v == null) return;
        v.animate().cancel();

        if ("elastic_pop".equals(animStyle)) {
            ObjectAnimator sx = ObjectAnimator.ofFloat(v, View.SCALE_X, v.getScaleX(), 1.12f, 0.97f, 1.0f);
            ObjectAnimator sy = ObjectAnimator.ofFloat(v, View.SCALE_Y, v.getScaleY(), 1.12f, 0.97f, 1.0f);
            ObjectAnimator rot = ObjectAnimator.ofFloat(v, View.ROTATION, 0f, -4.5f, 2.5f, 0f);
            ObjectAnimator al = ObjectAnimator.ofFloat(v, View.ALPHA, v.getAlpha(), 1.0f);

            AnimatorSet set = new AnimatorSet();
            set.playTogether(sx, sy, rot, al);
            set.setDuration(scaledDuration(380));
            set.setInterpolator(new OvershootInterpolator(1.8f));
            set.start();
        } else if ("fluid_pulse".equals(animStyle)) {
            ObjectAnimator sx = ObjectAnimator.ofFloat(v, View.SCALE_X, v.getScaleX(), 1.09f, 1.0f);
            ObjectAnimator sy = ObjectAnimator.ofFloat(v, View.SCALE_Y, v.getScaleY(), 1.09f, 1.0f);
            ObjectAnimator al = ObjectAnimator.ofFloat(v, View.ALPHA, 0.85f, 1.0f);

            AnimatorSet set = new AnimatorSet();
            set.playTogether(sx, sy, al);
            set.setDuration(scaledDuration(300));
            set.setInterpolator(new OvershootInterpolator(2.4f));
            set.start();
        } else {
            // Default iOS spring_bounce
            v.animate()
                .scaleX(1.0f)
                .scaleY(1.0f)
                .alpha(1.0f)
                .setDuration(scaledDuration(320))
                .setInterpolator(new OvershootInterpolator(2.6f))
                .start();
        }
    }

    public static void animateSettle(View v) {
        if (v == null) return;
        v.animate().cancel();
        v.animate()
            .scaleX(1.0f)
            .scaleY(1.0f)
            .rotation(0f)
            .alpha(1.0f)
            .setDuration(scaledDuration(220))
            .setInterpolator(new OvershootInterpolator(1.6f))
            .start();
    }

    public static void playEntranceSpring(View v, int index) {
        if (v == null) return;
        v.setScaleX(0.84f);
        v.setScaleY(0.84f);
        v.setAlpha(0f);
        v.animate()
            .scaleX(1.0f)
            .scaleY(1.0f)
            .alpha(1.0f)
            .setStartDelay(Math.min(index, 12) * 24L)
            .setDuration(scaledDuration(360))
            .setInterpolator(new OvershootInterpolator(1.9f))
            .start();
    }
}
