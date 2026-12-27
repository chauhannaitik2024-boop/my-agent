package com.myagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** A row of little bars that dance with the voice. */
class WaveView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float level, shown;
    private boolean active;

    WaveView(Context c) {
        super(c);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void set(int color, boolean on) { paint.setColor(color); active = on; invalidate(); }

    void setLevel(float rms) { level = Math.max(0, Math.min(1, rms / 10f)); }

    @Override protected void onDraw(Canvas canvas) {
        float t = (SystemClock.uptimeMillis() % 100000) / 1000f;
        shown += (level - shown) * 0.3f;
        int bars = 32;
        float gap = getWidth() / (float) bars, mid = getHeight() / 2f;
        paint.setStrokeWidth(gap * 0.4f);
        for (int i = 0; i < bars; i++) {
            float shape = (float) Math.sin(Math.PI * (i + 0.5f) / bars);
            float wave = active ? Math.abs((float) Math.sin(t * 8 + i * 0.6f)) * (0.35f + shown) : 0.05f;
            float half = Math.max(1, mid * 0.9f * shape * Math.min(1, wave));
            canvas.drawLine(gap * (i + 0.5f), mid - half, gap * (i + 0.5f), mid + half, paint);
        }
        postInvalidateDelayed(40);
    }
}
