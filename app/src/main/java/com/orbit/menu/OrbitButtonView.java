package com.orbit.menu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Original Orbit floating button: gradient disc, tilted orbit ring, core and moon. */
final class OrbitButtonView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private int accent = 0xFF00E5FF;
    private int accent2 = 0xFFFF00C8;
    private boolean open;

    OrbitButtonView(Context c) { super(c); }

    void setColors(int a, int b) { accent = a; accent2 = b; invalidate(); }
    void setOpen(boolean v) { open = v; invalidate(); }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f - 3f;

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f,
                new int[]{0xFF1B2A5E, 0xFF0A0E1E}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, paint);
        paint.setShader(null);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.09f);
        paint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                accent, accent2, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
        paint.setShader(null);

        if (open) {
            paint.setColor(0xFFFF5252);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(r * 0.14f);
            float d = r * 0.42f;
            canvas.drawLine(cx - d, cy - d, cx + d, cy + d, paint);
            canvas.drawLine(cx + d, cy - d, cx - d, cy + d, paint);
            return;
        }

        // Tilted orbit ring
        canvas.save();
        canvas.rotate(-18f, cx, cy);
        oval.set(cx - r * 0.92f, cy - r * 0.34f, cx + r * 0.92f, cy + r * 0.34f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.07f);
        paint.setColor(accent);
        canvas.drawOval(oval, paint);
        canvas.restore();

        // Core
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(cx, cy, r * 0.42f,
                new int[]{Color.WHITE, accent}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r * 0.34f, paint);
        paint.setShader(null);

        // Moon on the ring
        paint.setColor(accent2);
        canvas.drawCircle(cx + r * 0.78f, cy - r * 0.38f, r * 0.16f, paint);
        paint.setColor(0xCCFFFFFF);
        canvas.drawCircle(cx + r * 0.73f, cy - r * 0.43f, r * 0.05f, paint);
    }
}
