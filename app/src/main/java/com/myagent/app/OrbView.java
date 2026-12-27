package com.myagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** A living flame of light inside a ticked dial. It flares with the voice. */
class OrbView extends View {
    static final int IDLE = 0, LISTENING = 1, THINKING = 2, SPEAKING = 3;
    /** Main colour for each character. */
    static final int[] THEMES = {0xFF22C8FF, 0xFFFFB020, 0xFFFF4FA3, 0xFF9BFF4F};

    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wisp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int state = IDLE, theme;
    private float level, shown, phase;
    private long last;

    OrbView(Context c) {
        super(c);
        wisp.setStyle(Paint.Style.STROKE);
        wisp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        tick.setStrokeCap(Paint.Cap.ROUND);
    }

    void setState(int s) { state = s; level = 0; invalidate(); }

    void setTheme(int character) {
        theme = Math.max(0, Math.min(THEMES.length - 1, character));
        invalidate();
    }

    /** Microphone loudness from the speech recogniser, roughly -2 to 10. */
    void setLevel(float rms) { level = Math.max(0, Math.min(1, rms / 10f)); }

    @Override protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        phase += dt * (state == IDLE ? 1f : state == THINKING ? 3f : 2f);
        shown += (level - shown) * 0.3f;
        float energy = state == LISTENING ? 0.25f + shown
                : state == SPEAKING ? 0.65f + 0.35f * (float) Math.sin(phase * 6)
                : state == THINKING ? 0.45f : 0.15f;

        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) * 0.96f;
        int color = THEMES[theme];
        int rgb = color & 0x00FFFFFF;

        glow.setShader(new RadialGradient(cx, cy, r,
                new int[]{rgb | 0x88000000, rgb | 0x33000000, rgb}, new float[]{0f, 0.65f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, glow);

        // Dial: fine ticks and a thin ring.
        tick.setColor(color);
        tick.setStyle(Paint.Style.STROKE);
        tick.setStrokeWidth(r * 0.004f);
        tick.setAlpha(110);
        canvas.drawCircle(cx, cy, r * 0.84f, tick);
        for (int i = 0; i < 60; i++) {
            double a = Math.PI * 2 * i / 60 + phase * 0.08;
            boolean major = i % 5 == 0;
            float from = r * 0.89f, to = r * (major ? 0.97f : 0.93f);
            tick.setStrokeWidth(r * (major ? 0.012f : 0.006f));
            tick.setAlpha(major ? 230 : 110);
            canvas.drawLine(cx + (float) Math.cos(a) * from, cy + (float) Math.sin(a) * from,
                    cx + (float) Math.cos(a) * to, cy + (float) Math.sin(a) * to, tick);
        }

        // Flame: layered wavy strands rising from the core.
        for (int s = 0; s < 14; s++) {
            float side = (s - 6.5f) / 6.5f;
            path.reset();
            for (int i = 0; i <= 28; i++) {
                float u = i / 28f;
                float width = (float) Math.sin(Math.PI * Math.min(1, u * 0.9f + 0.05f)) * r * 0.46f * (1 - u * 0.45f);
                float sway = (float) Math.sin(u * 5.5 - phase * 2.2 + s * 0.55) * r * (0.04f + 0.09f * energy) * u;
                float x = cx + side * width + sway + u * u * r * 0.16f;
                float y = cy + r * 0.52f - u * r * (1.02f + 0.1f * energy * (float) Math.sin(phase * 3 + s));
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            float bright = 1 - Math.abs(side);
            wisp.setColor(color);
            wisp.setAlpha((int) (28 + 45 * bright));
            wisp.setStrokeWidth(r * (0.05f + 0.04f * bright));
            canvas.drawPath(path, wisp);
            wisp.setColor(0xFFE8FDFF);
            wisp.setAlpha((int) (25 + 70 * bright));
            wisp.setStrokeWidth(r * 0.008f);
            canvas.drawPath(path, wisp);
        }

        float core = r * (0.2f + 0.06f * energy);
        float coreY = cy + r * 0.2f;
        glow.setShader(new RadialGradient(cx, coreY, core, new int[]{0xEEFFFFFF, rgb | 0xAA000000, rgb},
                new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, coreY, core, glow);
        postInvalidateDelayed(32);
    }
}
