package com.myagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/** Drifting stars over a moving perspective grid. */
class BackgroundView extends View {
    private final Paint sky = new Paint();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[][] stars = new float[90][3];

    BackgroundView(Context c) {
        super(c);
        Random r = new Random(7);
        for (float[] s : stars) {
            s[0] = r.nextFloat();
            s[1] = r.nextFloat();
            s[2] = 0.3f + r.nextFloat();
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        sky.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF120A2E, 0xFF050A1C, 0xFF02040A}, null, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        float t = (SystemClock.uptimeMillis() % 1000000) / 1000f;
        float unit = getResources().getDisplayMetrics().density;
        canvas.drawRect(0, 0, w, h, sky);

        line.setColor(0xFFBFE9FF);
        for (float[] s : stars) {
            float y = (s[1] + t * 0.008f * s[2]) % 1f;
            line.setAlpha((int) (60 + 100 * Math.abs(Math.sin(t * s[2] + s[0] * 9))));
            canvas.drawCircle(s[0] * w, y * h, s[2] * unit, line);
        }

        float horizon = h * 0.62f;
        line.setColor(0xFF3B6CFF);
        line.setStrokeWidth(unit);
        for (int i = -10; i <= 10; i++) {
            line.setAlpha(36);
            canvas.drawLine(w / 2f + i * w * 0.02f, horizon, w / 2f + i * w * 0.22f, h, line);
        }
        for (int i = 0; i < 12; i++) {
            float p = (i + (t * 0.6f) % 1f) / 12f;
            line.setAlpha((int) (70 * p));
            float y = horizon + (h - horizon) * p * p;
            canvas.drawLine(0, y, w, y, line);
        }
        postInvalidateDelayed(50);
    }
}
