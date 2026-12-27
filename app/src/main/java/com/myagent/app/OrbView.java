package com.myagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** The animated core: colour and speed show what the assistant is doing. */
class OrbView extends View {
    static final int IDLE = 0, LISTENING = 1, THINKING = 2, SPEAKING = 3;
    private static final int[] COLORS = {0xFF2F7BFF, 0xFF22E6A8, 0xFFB56CFF, 0xFF22D3EE};

    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private int state = IDLE;
    /** Idle colour for each character. */
    private static final int[] THEMES = {0xFF2F7BFF, 0xFFFFB020, 0xFFFF4FA3, 0xFF9BFF4F};
    private int theme;

    void setTheme(int character) {
        theme = Math.max(0, Math.min(THEMES.length - 1, character));
        invalidate();
    }

    OrbView(Context c) {
        super(c);
        ring.setStyle(Paint.Style.STROKE);
    }

    void setState(int s) { state = s; invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) * 0.8f;
        double t = SystemClock.uptimeMillis() / 1000.0;
        double speed = state == IDLE ? 1.5 : state == THINKING ? 4 : 7;
        float pulse = (float) (1 + (state == IDLE ? 0.03 : 0.08) * Math.sin(t * speed));
        int color = state == IDLE ? THEMES[theme] : COLORS[state];

        glow.setShader(new RadialGradient(cx, cy, r * pulse,
                new int[]{0xFFFFFFFF, color, color & 0x00FFFFFF}, new float[]{0f, 0.35f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r * pulse, glow);

        ring.setColor(color);
        for (int i = 0; i < 3; i++) {
            float rr = r * (0.62f + i * 0.16f);
            box.set(cx - rr, cy - rr, cx + rr, cy + rr);
            ring.setStrokeWidth(r * 0.02f);
            float start = (float) ((t * speed * 20 * (i % 2 == 0 ? 1 : -1) + i * 70) % 360);
            canvas.drawArc(box, start, 100, false, ring);
            canvas.drawArc(box, start + 180, 60, false, ring);
        }
        // Small particles orbiting the core.
        glow.setShader(null);
        glow.setColor(color);
        for (int i = 0; i < 28; i++) {
            double angle = i * 2.399 + t * (0.2 + (i % 5) * 0.08) * (state == IDLE ? 1 : 3);
            float orbit = r * (0.7f + (i % 7) * 0.075f) * pulse;
            glow.setAlpha(80 + (i % 4) * 45);
            canvas.drawCircle(cx + (float) Math.cos(angle) * orbit, cy + (float) Math.sin(angle) * orbit,
                    r * (0.008f + (i % 3) * 0.005f), glow);
        }
        glow.setAlpha(255);
        postInvalidateDelayed(32);
    }
}
