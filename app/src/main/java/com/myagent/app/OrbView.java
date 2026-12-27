package com.myagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.view.View;

/** The holographic core: colour, speed and wave height show what the assistant is doing. */
class OrbView extends View {
    static final int IDLE = 0, LISTENING = 1, THINKING = 2, SPEAKING = 3;
    private static final int[] COLORS = {0xFF2F7BFF, 0xFF22E6A8, 0xFFB56CFF, 0xFF22D3EE};
    /** Idle colour for each character. */
    private static final int[] THEMES = {0xFF22C8FF, 0xFFFFB020, 0xFFFF4FA3, 0xFF9BFF4F};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path path = new Path();
    private int state = IDLE, theme;
    private float level, shown;

    OrbView(Context c) {
        super(c);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    void setState(int s) { state = s; level = 0; invalidate(); }

    void setTheme(int character) {
        theme = Math.max(0, Math.min(THEMES.length - 1, character));
        invalidate();
    }

    /** Microphone loudness from the speech recogniser, roughly -2 to 10. */
    void setLevel(float rms) { level = Math.max(0, Math.min(1, rms / 10f)); }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) * 0.94f;
        float t = (SystemClock.uptimeMillis() % 1000000) / 1000f;
        float speed = state == IDLE ? 1f : state == THINKING ? 3.5f : 2.2f;
        shown += (level - shown) * 0.35f;
        float energy = state == LISTENING ? 0.15f + shown : state == SPEAKING ? 0.6f
                : state == THINKING ? 0.35f : 0.08f;
        int color = state == IDLE ? THEMES[theme] : COLORS[state];
        int clear = color & 0x00FFFFFF;

        // Soft halo.
        fill.setShader(new RadialGradient(cx, cy, r, new int[]{clear | 0x66000000, clear | 0x22000000, clear},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, fill);

        // Dial ticks.
        stroke.setColor(color);
        stroke.setStrokeWidth(r * 0.008f);
        for (int i = 0; i < 90; i++) {
            double a = Math.toRadians(i * 4 + t * 4 * speed);
            float inner = r * (i % 5 == 0 ? 0.9f : 0.94f);
            stroke.setAlpha(i % 5 == 0 ? 220 : 90);
            canvas.drawLine(cx + (float) Math.cos(a) * inner, cy + (float) Math.sin(a) * inner,
                    cx + (float) Math.cos(a) * r * 0.97f, cy + (float) Math.sin(a) * r * 0.97f, stroke);
        }

        // Radar sweep.
        canvas.save();
        canvas.rotate((t * 70 * speed) % 360, cx, cy);
        fill.setShader(new SweepGradient(cx, cy, new int[]{clear, clear | 0x55000000}, new float[]{0.7f, 1f}));
        canvas.drawCircle(cx, cy, r * 0.86f, fill);
        canvas.restore();

        // Broken rings turning against each other.
        stroke.setAlpha(255);
        for (int i = 0; i < 4; i++) {
            float rr = r * (0.84f - i * 0.1f);
            box.set(cx - rr, cy - rr, cx + rr, cy + rr);
            stroke.setStrokeWidth(r * (i % 2 == 0 ? 0.022f : 0.008f));
            float start = (t * speed * (25 + i * 12) * (i % 2 == 0 ? 1 : -1) + i * 70) % 360;
            canvas.drawArc(box, start, 80, false, stroke);
            canvas.drawArc(box, start + 130, 35, false, stroke);
            canvas.drawArc(box, start + 210, 100, false, stroke);
        }

        // Voice wave around the core.
        stroke.setStrokeWidth(r * 0.014f);
        for (int i = 0; i < 64; i++) {
            double a = Math.PI * 2 * i / 64;
            float wave = (float) Math.abs(Math.sin(i * 0.7 + t * 9) * Math.sin(i * 0.23 - t * 5));
            float from = r * 0.36f, to = from + r * 0.2f * energy * (0.25f + wave);
            canvas.drawLine(cx + (float) Math.cos(a) * from, cy + (float) Math.sin(a) * from,
                    cx + (float) Math.cos(a) * to, cy + (float) Math.sin(a) * to, stroke);
        }

        // Glowing core with two hexagons.
        float core = r * 0.3f * (1 + 0.05f * (float) Math.sin(t * 2 * speed) + 0.1f * shown);
        fill.setShader(new RadialGradient(cx, cy, core, new int[]{0xFFFFFFFF, color, clear},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, core, fill);
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeWidth(r * 0.006f);
        stroke.setAlpha(150);
        for (int k = 0; k < 2; k++) {
            path.reset();
            float spin = t * speed * (k == 0 ? 0.5f : -0.8f);
            float hr = r * (0.2f - k * 0.07f);
            for (int i = 0; i <= 6; i++) {
                double a = spin + Math.PI / 3 * i;
                float x = cx + (float) Math.cos(a) * hr, y = cy + (float) Math.sin(a) * hr;
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            canvas.drawPath(path, stroke);
        }
        postInvalidateDelayed(32);
    }
}
