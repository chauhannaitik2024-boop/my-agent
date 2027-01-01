package com.myagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

/** A holographic girl inside a ticked dial. */
class OrbView extends View {
    static final int IDLE = 0, LISTENING = 1, THINKING = 2, SPEAKING = 3;
    /** Main colour for each character. */
    static final int[] THEMES = {0xFF22C8FF, 0xFFFFB020, 0xFFFF4FA3, 0xFF9BFF4F};

    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path circle = new Path();
    private final Path eye = new Path();
    private final Drawable hairBack, body, face, hairFront;
    private int state = IDLE, theme;
    static final int NEUTRAL = 0, HAPPY = 1, SAD = 2, EXCITED = 3, CARING = 4, SURPRISED = 5, SHY = 6;
    private static final String[] MOODS = {"neutral", "happy", "sad", "excited", "caring", "surprised", "shy"};
    // Per mood: inner brow lift, outer brow lift, mouth corner lift, eye openness, blush.
    private static final float[][] FACES = {
            {0, 0, 1, 1f, 0}, {2, 3, 7, 0.75f, 0.3f}, {8, -3, -6, 0.7f, 0}, {5, 7, 9, 1.15f, 0.5f},
            {5, 1, 4, 0.85f, 0.4f}, {10, 10, 0, 1.3f, 0.1f}, {3, 1, 3, 0.6f, 1f}};
    private final float[] look = {0, 0, 1, 1, 0};
    private int mood;

    static int moodOf(String name) {
        for (int i = 0; i < MOODS.length; i++) if (MOODS[i].equals(name)) return i;
        return NEUTRAL;
    }

    void setMood(int value) { mood = value; invalidate(); }
    private float level, shown, phase;
    private long last;

    OrbView(Context c) {
        super(c);
        tick.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeCap(Paint.Cap.ROUND);
        hairBack = layer(c, R.drawable.girl_hair_back);
        body = layer(c, R.drawable.girl_body);
        face = layer(c, R.drawable.girl_face);
        hairFront = layer(c, R.drawable.girl_hair_front);
    }

    private static Drawable layer(Context c, int id) {
        Drawable d = c.getDrawable(id);
        d.setBounds(0, 0, 400, 400);
        return d;
    }

    void setState(int s) { state = s; level = 0; invalidate(); }

    void setTheme(int character) {
        theme = Math.max(0, Math.min(THEMES.length - 1, character));
        invalidate();
    }

    /** Microphone loudness from the speech recogniser, roughly -2 to 10. */
    void setLevel(float rms) { level = Math.max(0, Math.min(1, rms / 10f)); }

    /** The character, drawn in a 400 x 400 space: she sways, blinks and talks. */
    private void drawGirl(Canvas canvas, float cx, float cy, float r, float energy) {
        float time = (SystemClock.uptimeMillis() % 600000) / 1000f;
        canvas.save();
        circle.reset();
        circle.addCircle(cx, cy, r * 0.84f, Path.Direction.CW);
        canvas.clipPath(circle);
        float scale = r * 1.8f / 400f;
        canvas.translate(cx - 200 * scale, cy - 218 * scale + (float) Math.sin(time * 1.6f) * r * 0.012f);
        canvas.scale(scale, scale);

        canvas.save();
        canvas.rotate((float) Math.sin(time * 1.1f) * (1.2f + 1.8f * energy), 200, 110);
        hairBack.draw(canvas);
        canvas.restore();
        body.draw(canvas);
        face.draw(canvas);
        // Ease towards the new expression instead of jumping.
        for (int i = 0; i < look.length; i++) look[i] += (FACES[mood][i] - look[i]) * 0.15f;
        drawBrowsAndBlush(canvas);

        // Eyes close for a moment every few seconds; they look up while she thinks.
        float cycle = time % 4.2f;
        float open = cycle < 0.16f ? Math.abs(cycle - 0.08f) / 0.08f : 1f;
        float lookUp = state == THINKING ? -3f : 0f;
        for (int x = 169; x <= 231; x += 62) drawEye(canvas, x, 180, Math.max(0.08f, open * look[3]), lookUp + (mood == SHY ? 2.5f : 0f));
        drawMouth(canvas, state == SPEAKING
                ? Math.abs((float) Math.sin(time * 11) * (float) Math.sin(time * 4.3f)) : 0f);

        canvas.save();
        canvas.rotate((float) Math.sin(time * 1.1f + 0.8f) * 0.6f, 200, 80);
        hairFront.draw(canvas);
        canvas.restore();
        canvas.restore();
    }

    private void drawBrowsAndBlush(Canvas canvas) {
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(0xFFFF6FC8);
        ink.setAlpha((int) (90 * look[4]));
        canvas.drawOval(146, 203, 179, 221, ink);
        canvas.drawOval(221, 203, 254, 221, ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(3);
        ink.setColor(0xFF1B5C96);
        float inner = look[0], outer = look[1];
        eye.reset();
        eye.moveTo(150, 160 - outer);
        eye.quadTo(168, 150 - (inner + outer) / 2, 187, 156 - inner);
        canvas.drawPath(eye, ink);
        eye.reset();
        eye.moveTo(213, 156 - inner);
        eye.quadTo(232, 150 - (inner + outer) / 2, 250, 160 - outer);
        canvas.drawPath(eye, ink);
    }

    private void drawEye(Canvas canvas, float x, float y, float open, float lookUp) {
        eye.reset();
        eye.moveTo(x - 19, y);
        eye.cubicTo(x - 8, y - 13 * open, x + 8, y - 13 * open, x + 19, y);
        eye.cubicTo(x + 8, y + 10 * open, x - 8, y + 10 * open, x - 19, y);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(0xFFFFFFFF);
        canvas.drawPath(eye, ink);
        canvas.save();
        canvas.clipPath(eye);
        ink.setColor(THEMES[0] == THEMES[theme] ? 0xFF1478D4 : THEMES[theme]);
        canvas.drawCircle(x, y - 1.5f + lookUp, 9, ink);
        ink.setColor(0xFF04233F);
        canvas.drawCircle(x, y - 1.5f + lookUp, 4.2f, ink);
        ink.setColor(0xFFFFFFFF);
        canvas.drawCircle(x + 3, y - 5 + lookUp, 2.6f, ink);
        canvas.restore();
        // Upper lid with lashes.
        eye.reset();
        eye.moveTo(x - 20, y);
        eye.cubicTo(x - 9, y - 15 * open, x + 9, y - 15 * open, x + 20, y - 1);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(3.6f);
        ink.setColor(0xFF0E3A66);
        canvas.drawPath(eye, ink);
    }

    private void drawMouth(Canvas canvas, float open) {
        float drop = open * 11 + (mood == SURPRISED ? 7 : mood == EXCITED ? 3 : 0);
        float corner = 240 - look[2];
        ink.setStyle(Paint.Style.FILL);
        if (drop > 0.5f) {
            eye.reset();
            eye.moveTo(184, corner);
            eye.quadTo(200, 236, 216, corner);
            eye.quadTo(200, 240 + drop * 1.6f, 184, corner);
            ink.setColor(0xFF5A1240);
            canvas.drawPath(eye, ink);
        }
        ink.setColor(0xFFE0559F);
        eye.reset();
        eye.moveTo(181, corner);
        eye.cubicTo(190, 233, 196, 233, 200, 237);
        eye.cubicTo(204, 233, 210, 233, 219, corner);
        eye.quadTo(200, 237 + drop * 0.2f, 181, corner);
        canvas.drawPath(eye, ink);
        eye.reset();
        eye.moveTo(182, corner);
        eye.quadTo(200, 241 + drop * 1.5f, 218, corner);
        eye.quadTo(200, 256 + drop * 1.2f, 182, corner);
        canvas.drawPath(eye, ink);
    }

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

        drawGirl(canvas, cx, cy, r, energy);
        postInvalidateDelayed(32);
    }
}
