package git.artdeell.mojo.utils;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

public final class HybridUI {
    private HybridUI() {}

    /** Block-assembly intro + voice. */
    public static class Intro extends View {
        private static boolean shown;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float t; // 0..1
        private TextToSpeech tts;

        // 5x5 pixel letter H
        private static final String[] H = {"#...#", "#...#", "#####", "#...#", "#...#"};

        private Intro(Activity a) {
            super(a);
            setClickable(true);
        }

        public static void show(Activity a) {
            if (shown) return;
            shown = true;
            Intro v = new Intro(a);
            ((ViewGroup) a.getWindow().getDecorView()).addView(v, new ViewGroup.LayoutParams(-1, -1));
            v.speak(a);
            ValueAnimator an = ValueAnimator.ofFloat(0f, 1f);
            an.setDuration(3200);
            an.setInterpolator(new LinearInterpolator());
            an.addUpdateListener(x -> {
                v.t = (float) x.getAnimatedValue();
                v.setAlpha(v.t < .85f ? 1f : (1f - v.t) / .15f);
                v.invalidate();
                if (v.t >= 1f && v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
            });
            an.start();
        }

        private void speak(Activity a) {
            tts = new TextToSpeech(a.getApplicationContext(), status -> {
                if (status != TextToSpeech.SUCCESS) return;
                tts.setLanguage(Locale.US);
                tts.setSpeechRate(.92f);
                tts.speak("Welcome to Hybrid Launcher", TextToSpeech.QUEUE_FLUSH, new Bundle(), "welcome");
                new Handler(Looper.getMainLooper()).postDelayed(tts::shutdown, 6000);
            });
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            c.drawColor(0xFF120D0A);
            float cell = Math.min(w, h) / 14f;
            float left = w / 2f - cell * 2.5f, top = h / 2f - cell * 3.8f;
            int i = 0;
            for (int r = 0; r < 5; r++) {
                for (int col = 0; col < 5; col++) {
                    if (H[r].charAt(col) != '#') continue;
                    float k = Math.max(0f, Math.min(1f, (t - i++ * .025f) / .2f));
                    float e = 1f - (1f - k) * (1f - k) * (1f - k);
                    float x = left + col * cell, y = top + r * cell - (1f - e) * h * .6f;
                    p.setAlpha(255);
                    p.setColor(col < 2 ? 0xFFA77B59 : col > 2 ? 0xFFC58D62 : 0xFF805B43);
                    c.drawRect(x + 2, y + 2, x + cell - 2, y + cell - 2, p);
                    p.setColor(0x40F4E8D9);
                    c.drawRect(x + 2, y + 2, x + cell - 2, y + cell * .2f, p);
                }
            }
            float k = Math.max(0f, Math.min(1f, (t - .45f) / .25f));
            p.setColor(0xFFF4E8D9);
            p.setAlpha((int) (255 * k));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(cell * .9f);
            c.drawText("Welcome to Hybrid Launcher", w / 2f, top + cell * 7f + (1f - k) * cell, p);
        }
    }

    /** Draggable 3D Minecraft skin preview (classic arms). No extra libraries. */
    public static class SkinView3D extends View {
        private Bitmap skin;
        private float yaw = .5f, pitch = -.18f, lastX, lastY;
        private final Paint paint = new Paint();
        private final Matrix m = new Matrix();

        public SkinView3D(Context c) { super(c); }
        public SkinView3D(Context c, AttributeSet a) { super(c, a); }

        public void setSkin(Bitmap b) {
            skin = (b != null && b.getWidth() >= 64 && b.getHeight() >= 32) ? b : null;
            invalidate();
        }

        private static class Face {
            Rect src;
            float[] dst;
            float z;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                yaw += (e.getX() - lastX) * .012f;
                pitch = Math.max(-.7f, Math.min(.7f, pitch - (e.getY() - lastY) * .008f));
                invalidate();
            }
            lastX = e.getX();
            lastY = e.getY();
            return true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (skin == null) return;
            boolean modern = skin.getHeight() >= skin.getWidth();
            ArrayList<Face> f = new ArrayList<>();
            box(f, -4, -16, -4, 8, 8, 8, 0, 0, 0);
            box(f, -4, -8, -2, 8, 12, 4, 16, 16, 0);
            box(f, -8, -8, -2, 4, 12, 4, 40, 16, 0);
            box(f, -4, 4, -2, 4, 12, 4, 0, 16, 0);
            box(f, 4, -8, -2, 4, 12, 4, modern ? 32 : 40, modern ? 48 : 16, 0);
            box(f, 0, 4, -2, 4, 12, 4, modern ? 16 : 0, modern ? 48 : 16, 0);
            box(f, -4, -16, -4, 8, 8, 8, 32, 0, .5f);
            if (modern) {
                box(f, -4, -8, -2, 8, 12, 4, 16, 32, .25f);
                box(f, -8, -8, -2, 4, 12, 4, 40, 32, .25f);
                box(f, 4, -8, -2, 4, 12, 4, 48, 48, .25f);
                box(f, -4, 4, -2, 4, 12, 4, 0, 32, .25f);
                box(f, 0, 4, -2, 4, 12, 4, 0, 48, .25f);
            }
            Collections.sort(f, (a, b) -> Float.compare(a.z, b.z));
            for (Face q : f) {
                float sw = q.src.width(), sh = q.src.height();
                float[] from = {0, 0, sw, 0, 0, sh};
                m.setPolyToPoly(from, 0, q.dst, 0, 3);
                canvas.save();
                canvas.concat(m);
                canvas.drawBitmap(skin, q.src, new RectF(0, 0, sw, sh), paint);
                canvas.restore();
            }
        }

        private void box(ArrayList<Face> out, float x, float y, float z, int w, int h, int d, int u, int v, float g) {
            float a = x - g, b = x + w + g, c = y - g, e = y + h + g, k = z - g, l = z + d + g;
            face(out, u + d, v + d, w, h, a, c, l, b, c, l, a, e, l);
            face(out, u + 2 * d + w, v + d, w, h, b, c, k, a, c, k, b, e, k);
            face(out, u, v + d, d, h, a, c, k, a, c, l, a, e, k);
            face(out, u + d + w, v + d, d, h, b, c, l, b, c, k, b, e, l);
            face(out, u + d, v, w, d, a, c, k, b, c, k, a, c, l);
            face(out, u + d + w, v, w, d, a, e, l, b, e, l, a, e, k);
        }

        private void face(ArrayList<Face> out, int u, int v, int w, int h, float... pts) {
            float scale = Math.min(getWidth() / 20f, getHeight() / 36f);
            float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
            float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
            float[] dst = new float[6];
            float depth = 0;
            for (int i = 0; i < 3; i++) {
                float x = pts[i * 3], y = pts[i * 3 + 1], z = pts[i * 3 + 2];
                float rx = x * cy + z * sy, rz = -x * sy + z * cy;
                float ry = y * cp - rz * sp;
                float rz2 = y * sp + rz * cp;
                dst[i * 2] = getWidth() / 2f + rx * scale;
                dst[i * 2 + 1] = getHeight() / 2f + ry * scale;
                if (i > 0) depth += rz2;
            }
            float cross = (dst[2] - dst[0]) * (dst[5] - dst[1]) - (dst[3] - dst[1]) * (dst[4] - dst[0]);
            if (cross <= 0) return;
            Face q = new Face();
            int s = skin.getWidth() / 64;
            q.src = new Rect(u * s, v * s, (u + w) * s, (v + h) * s);
            q.dst = dst;
            q.z = depth / 2;
            out.add(q);
        }
    }
}
