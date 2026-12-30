package git.artdeell.mojo.utils;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

public final class HybridUI {
    private HybridUI() {}

    /** Block-assembly intro + voice. Shown for ~4.5s on launcher start. */
    public static class Intro extends View {
        private static boolean showing;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float t; // 0..1
        private boolean started;
        private TextToSpeech tts;
        private boolean spoke;
        private ValueAnimator animator;
        private MediaPlayer chimePlayer;
        private final Runnable startRunnable = this::startAnimation;

        // 5x5 pixel letter H
        private static final String[] H = {"#...#", "#...#", "#####", "#...#", "#...#"};

        private Intro(Activity a) {
            super(a);
            setClickable(true);
            setAlpha(1f);
        }

        public static void show(Activity a) {
            if (showing || a == null || a.isFinishing()) return;
            showing = true;
            Intro v = new Intro(a);
            ((ViewGroup) a.getWindow().getDecorView()).addView(v, new ViewGroup.LayoutParams(-1, -1));
            // Do NOT start the timed animator during onCreate: the window may not
            // be attached or laid out yet, so the animation would burn through its
            // first frames unseen and look like a black screen. Wait for the first
            // real draw after attach, then run the full 4.3s animation.
            v.post(v.startRunnable);
        }

        private void startAnimation() {
            if (started || animator != null || getParent() == null) return;
            Activity a = (Activity) getContext();
            started = true;
            speak(a);
            playChime(a);
            ValueAnimator an = ValueAnimator.ofFloat(0f, 1f);
            animator = an;
            an.setDuration(4300);
            an.setInterpolator(new LinearInterpolator());
            an.addUpdateListener(x -> {
                t = (float) x.getAnimatedValue();
                setAlpha(t < .88f ? 1f : (1f - t) / .12f);
                invalidate();
                if (t >= 1f) {
                    finishIntro();
                }
            });
            an.start();
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            post(startRunnable);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) post(startRunnable);
        }

        private void playChime(Activity a) {
            try {
                chimePlayer = MediaPlayer.create(a.getApplicationContext(), git.artdeell.mojo.R.raw.intro_chime);
                if (chimePlayer != null) {
                    chimePlayer.setOnCompletionListener(mp -> {
                        try { mp.release(); } catch (Throwable ignored) {}
                        if (chimePlayer == mp) chimePlayer = null;
                    });
                    chimePlayer.start();
                }
            } catch (Throwable e) {
                Log.w("HybridUI", "Intro chime failed", e);
                chimePlayer = null;
            }
        }

        private void finishIntro() {
            removeCallbacks(startRunnable);
            if (animator != null) {
                try { animator.cancel(); } catch (Throwable ignored) {}
                animator = null;
            }
            if (chimePlayer != null) {
                try { chimePlayer.stop(); } catch (Throwable ignored) {}
                try { chimePlayer.release(); } catch (Throwable ignored) {}
                chimePlayer = null;
            }
            if (getParent() != null) {
                ((ViewGroup) getParent()).removeView(this);
            }
            showing = false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                finishIntro();
                return true;
            }
            return super.onTouchEvent(event);
        }

        private void speak(Activity a) {
            // Intro voice setting (Settings -> Appearance): default on.
            try {
                if (git.artdeell.mojo.prefs.LauncherPreferences.DEFAULT_PREF != null
                        && !git.artdeell.mojo.prefs.LauncherPreferences.DEFAULT_PREF.getBoolean("introVoiceEnabled", true)) {
                    return;
                }
            } catch (Throwable ignored) {
            }
            try {
                tts = new TextToSpeech(a.getApplicationContext(), status -> {
                    if (status != TextToSpeech.SUCCESS || tts == null || spoke) return;
                    try {
                        int res = tts.setLanguage(Locale.US);
                        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            res = tts.setLanguage(Locale.getDefault());
                        }
                        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            res = tts.setLanguage(Locale.ENGLISH);
                        }
                        tts.setSpeechRate(0.95f);
                        tts.setPitch(1.0f);
                        spoke = true;
                        tts.speak("Welcome to Hybrid Launcher", TextToSpeech.QUEUE_FLUSH, new Bundle(), "hybrid_welcome");
                        Log.i("HybridUI", "TTS welcome spoken, lang result=" + res);
                    } catch (Throwable e) {
                        Log.w("HybridUI", "TTS speak failed", e);
                    }
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        try { tts.shutdown(); } catch (Throwable ignored) {}
                    }, 9000);
                });
            } catch (Throwable e) {
                Log.w("HybridUI", "TTS init failed", e);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            // Deep-space backdrop with violet/teal glows (Volt-style intro)
            c.drawColor(0xFF07070F);
            float glowR = Math.max(w, h) * 0.55f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x337C5CFF);
            c.drawCircle(w * 0.28f, h * 0.30f, glowR * (0.55f + 0.1f * t), p);
            p.setColor(0x2622D3C5);
            c.drawCircle(w * 0.74f, h * 0.72f, glowR * (0.5f + 0.08f * t), p);
            p.setColor(0x1AFFFFFF);
            c.drawCircle(w * 0.5f, h * 0.42f, glowR * 0.42f, p);
            float cell = Math.min(w, h) / 13f;
            float left = w / 2f - cell * 2.5f, top = h / 2f - cell * 4.6f;
            int i = 0;
            for (int r = 0; r < 5; r++) {
                for (int col = 0; col < 5; col++) {
                    if (H[r].charAt(col) != '#') continue;
                    float k = Math.max(0f, Math.min(1f, (t + .12f - i++ * .012f) / .18f));
                    float e = 1f - (1f - k) * (1f - k) * (1f - k);
                    // Rise from slightly below the logo area so the H is visible
                    // in the very first frames instead of starting off-screen.
                    float x = left + col * cell, y = top + r * cell + (1f - e) * cell * 1.6f;
                    p.setAlpha(255);
                    p.setShadowLayer(cell * 0.25f, 0f, 0f,
                            col < 2 ? 0xFF7C5CFF : col > 2 ? 0xFF22D3C5 : 0xFF9A7CFF);
                    p.setColor(col < 2 ? 0xFF7C5CFF : col > 2 ? 0xFF22D3C5 : 0xFF9A7CFF);
                    c.drawRect(x + 2, y + 2, x + cell - 2, y + cell - 2, p);
                    p.setColor(0x40F4E8D9);
                    c.drawRect(x + 2, y + 2, x + cell - 2, y + cell * .2f, p);
                }
            }

            float titleK = Math.max(0f, Math.min(1f, (t + .08f - .28f) / .22f));
            float titleY = top + cell * 6.4f + (1f - titleK) * cell * .8f;
            p.setShadowLayer(0f, 0f, 0f, 0);
            p.setColor(0xFFF4F6FB);
            p.setAlpha((int) (255 * titleK));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(cell * .85f);
            try { p.setLetterSpacing(0.12f); } catch (Throwable ignored) {}
            c.drawText("HYBRID LAUNCHER", w / 2f, titleY, p);
            try { p.setLetterSpacing(0f); } catch (Throwable ignored) {}

            float subK = Math.max(0f, Math.min(1f, (t - .35f) / .22f));
            p.setColor(0xFF8B93A7);
            p.setAlpha((int) (255 * subK));
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
            p.setTextSize(cell * .52f);
            c.drawText("Welcome to Hybrid Launcher", w / 2f, titleY + cell * 1.05f, p);

            // White loading bar filling 0 -> 100%
            float barW = Math.min(w * .55f, cell * 9.5f);
            float barH = Math.max(6f, cell * .22f);
            float barX = (w - barW) / 2f;
            float barY = titleY + cell * 1.7f;
            p.setAlpha(255);
            p.setColor(0xFF252B3D);
            c.drawRoundRect(new RectF(barX, barY, barX + barW, barY + barH), barH / 2f, barH / 2f, p);
            float fill = barW * Math.max(0f, Math.min(1f, t));
            if (fill > 1f) {
                p.setShader(new LinearGradient(barX, 0f, barX + barW, 0f,
                        0xFF7C5CFF, 0xFF22D3C5, Shader.TileMode.CLAMP));
                c.drawRoundRect(new RectF(barX, barY, barX + fill, barY + barH), barH / 2f, barH / 2f, p);
                p.setShader(null);
            }

            // Diagonal shine sweep across the logo while it settles in
            float sweep = (t - 0.15f) / 0.5f;
            if (sweep > 0f && sweep < 1.4f) {
                p.setColor(0x33FFFFFF);
                float sx = left + cell * 5f * sweep - cell * 1.2f;
                android.graphics.Path shine = new android.graphics.Path();
                shine.moveTo(sx, top - cell * 0.6f);
                shine.lineTo(sx + cell * 0.9f, top - cell * 0.6f);
                shine.lineTo(sx + cell * 0.2f, top + cell * 5.6f);
                shine.lineTo(sx - cell * 0.7f, top + cell * 5.6f);
                shine.close();
                c.drawPath(shine, p);
            }
        }
    }

    /** Draggable 3D Minecraft skin preview (classic arms). Sharp nearest-neighbour pixels, no blur. */
    public static class SkinView3D extends View {
        private Bitmap skin;
        private boolean slim;
        private float yaw = .42f, pitch = -.16f, lastX, lastY, downX, downY;
        private long downTime;
        private final Paint paint = new Paint();
        private final Paint shadePaint = new Paint();
        private final Paint shadowPaint = new Paint();
        private final Matrix m = new Matrix();

        public SkinView3D(Context c) { super(c); init(); }
        public SkinView3D(Context c, AttributeSet a) { super(c, a); init(); }

        private void init() {
            // Crisp pixels: disable all filtering/anti-aliasing so the 64x64 skin stays sharp.
            paint.setFilterBitmap(false);
            paint.setAntiAlias(false);
            shadePaint.setStyle(Paint.Style.FILL);
            shadePaint.setAntiAlias(false);
            shadowPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(Color.BLACK);
            shadowPaint.setAlpha(60);
            // Software layer guarantees nearest-neighbour sampling on every device.
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        public void setSkin(Bitmap b) {
            skin = (b != null && b.getWidth() >= 64 && b.getHeight() >= 32) ? b : null;
            slim = SkinPreviewHelper.isSlimSkin(skin);
            invalidate();
        }

        public void resetView() {
            yaw = .42f;
            pitch = -.16f;
            invalidate();
        }

        private static class Face {
            Rect src;
            float[] dst = new float[8]; // 4 corners (x,y)
            float z;
            int shadeAlpha;
            Path path = new Path();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = e.getX();
                    downY = lastY = e.getY();
                    downTime = System.currentTimeMillis();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    break;
                case MotionEvent.ACTION_MOVE:
                    yaw += (e.getX() - lastX) * .012f;
                    pitch = Math.max(-.7f, Math.min(.7f, pitch - (e.getY() - lastY) * .008f));
                    invalidate();
                    break;
                case MotionEvent.ACTION_UP: {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (dx * dx + dy * dy < 28f * 28f && System.currentTimeMillis() - downTime < 400) {
                        performClick();
                    }
                    break;
                }
                default:
                    break;
            }
            lastX = e.getX();
            lastY = e.getY();
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (skin == null) return;
            int vw = getWidth(), vh = getHeight();
            if (vw == 0 || vh == 0) return;
            float scale = Math.min(vw / 20f, vh / 36f);
            float cx = vw / 2f, cy = vh / 2f;

            // Soft ground shadow under the feet.
            float shadowY = cy + 16.4f * scale * (float) Math.cos(pitch);
            canvas.drawOval(new RectF(cx - 7.5f * scale, shadowY - 1.3f * scale,
                    cx + 7.5f * scale, shadowY + 1.3f * scale), shadowPaint);

            boolean modern = skin.getHeight() >= skin.getWidth();
            ArrayList<Face> f = new ArrayList<>();
            box(f, -4, -16, -4, 8, 8, 8, 0, 0, 0);
            box(f, -4, -8, -2, 8, 12, 4, 16, 16, 0);
            // Arms: classic is 4 wide; slim (Alex) is 3 wide, depth stays 4, same texture origin.
            if (slim) {
                box(f, -7, -8, -2, 3, 12, 4, 40, 16, 0);
            } else {
                box(f, -8, -8, -2, 4, 12, 4, 40, 16, 0);
            }
            box(f, -4, 4, -2, 4, 12, 4, 0, 16, 0);
            if (slim) {
                box(f, 4, -8, -2, 3, 12, 4, 32, 48, 0);
            } else {
                box(f, 4, -8, -2, 4, 12, 4, modern ? 32 : 40, modern ? 48 : 16, 0);
            }
            box(f, 0, 4, -2, 4, 12, 4, modern ? 16 : 0, modern ? 48 : 16, 0);
            box(f, -4, -16, -4, 8, 8, 8, 32, 0, .5f);
            if (modern) {
                box(f, -4, -8, -2, 8, 12, 4, 16, 32, .25f);
                box(f, slim ? -7 : -8, -8, -2, slim ? 3 : 4, 12, 4, 40, 32, .25f);
                box(f, 4, -8, -2, slim ? 3 : 4, 12, 4, 48, 48, .25f);
                box(f, -4, 4, -2, 4, 12, 4, 0, 32, .25f);
                box(f, 0, 4, -2, 4, 12, 4, 0, 48, .25f);
            }
            // Painter's algorithm: far faces first, near faces last.
            Collections.sort(f, (a, b) -> Float.compare(a.z, b.z));

            for (Face q : f) {
                float sw = q.src.width(), sh = q.src.height();
                if (sw <= 0 || sh <= 0) continue;
                float[] from = {0, 0, sw, 0, 0, sh};
                float[] to = {q.dst[0], q.dst[1], q.dst[2], q.dst[3], q.dst[6], q.dst[7]};
                m.setPolyToPoly(from, 0, to, 0, 3);
                canvas.save();
                canvas.concat(m);
                canvas.drawBitmap(skin, q.src, new RectF(0, 0, sw, sh), paint);
                canvas.restore();
                if (q.shadeAlpha > 0) {
                    shadePaint.setColor(Color.BLACK);
                    shadePaint.setAlpha(q.shadeAlpha);
                    canvas.drawPath(q.path, shadePaint);
                }
            }
        }

        private void box(ArrayList<Face> out, float x, float y, float z, int w, int h, int d, int u, int v, float g) {
            float a = x - g, b = x + w + g, c = y - g, e = y + h + g, k = z - g, l = z + d + g;
            float bcx = x + w / 2f, bcy = y + h / 2f, bcz = z + d / 2f;
            // front (+z)
            face(out, u + d, v + d, w, h, bcx, bcy, bcz, a, c, l, b, c, l, b, e, l, a, e, l);
            // back (-z)
            face(out, u + 2 * d + w, v + d, w, h, bcx, bcy, bcz, b, c, k, a, c, k, a, e, k, b, e, k);
            // player's right (-x)
            face(out, u, v + d, d, h, bcx, bcy, bcz, a, c, k, a, c, l, a, e, l, a, e, k);
            // player's left (+x)
            face(out, u + d + w, v + d, d, h, bcx, bcy, bcz, b, c, l, b, c, k, b, e, k, b, e, l);
            // top (-y)
            face(out, u + d, v, w, d, bcx, bcy, bcz, a, c, k, b, c, k, b, c, l, a, c, l);
            // bottom (+y)
            face(out, u + d + w, v, w, d, bcx, bcy, bcz, a, e, l, b, e, l, b, e, k, a, e, k);
        }

        private void face(ArrayList<Face> out, int u, int v, int w, int h,
                          float bcx, float bcy, float bcz, float... pts) {
            // pts: p0 p1 p2 p3 (TL, TR, BR, BL), 12 floats
            if (pts.length < 12 || skin == null) return;
            // Face normal from 3D points (p1-p0) x (p3-p0), flipped to point outwards.
            float ux = pts[3] - pts[0], uy = pts[4] - pts[1], uz = pts[5] - pts[2];
            float vx = pts[9] - pts[0], vy = pts[10] - pts[1], vz = pts[11] - pts[2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len == 0f) return;
            nx /= len; ny /= len; nz /= len;
            float fcx = (pts[0] + pts[3] + pts[6] + pts[9]) / 4f;
            float fcy = (pts[1] + pts[4] + pts[7] + pts[10]) / 4f;
            float fcz = (pts[2] + pts[5] + pts[8] + pts[11]) / 4f;
            if (nx * (fcx - bcx) + ny * (fcy - bcy) + nz * (fcz - bcz) < 0f) {
                nx = -nx; ny = -ny; nz = -nz;
            }

            float scale = Math.min(getWidth() / 20f, getHeight() / 36f);
            float cyw = (float) Math.cos(yaw), syw = (float) Math.sin(yaw);
            float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);

            // Rotate the normal; viewer sits at +z, so visible faces have rnz2 > 0.
            float rnx = nx * cyw + nz * syw;
            float rnz1 = -nx * syw + nz * cyw;
            float rny = ny * cp - rnz1 * sp;
            float rnz2 = ny * sp + rnz1 * cp;
            if (rnz2 <= 0.01f) return;

            Face q = new Face();
            float depth = 0f;
            for (int i = 0; i < 4; i++) {
                float x = pts[i * 3], y = pts[i * 3 + 1], z = pts[i * 3 + 2];
                float rx = x * cyw + z * syw;
                float rz1 = -x * syw + z * cyw;
                float ry = y * cp - rz1 * sp;
                float rz2 = y * sp + rz1 * cp;
                q.dst[i * 2] = getWidth() / 2f + rx * scale;
                q.dst[i * 2 + 1] = getHeight() / 2f + ry * scale;
                depth += rz2;
            }
            q.z = depth / 4f;
            q.path.moveTo(q.dst[0], q.dst[1]);
            q.path.lineTo(q.dst[2], q.dst[3]);
            q.path.lineTo(q.dst[4], q.dst[5]);
            q.path.lineTo(q.dst[6], q.dst[7]);
            q.path.close();

            // Lambert shading against a fixed light dir -> strong 3D depth cue.
            // Light mostly frontal/top: front faces brightest, sides darker, bottom darkest.
            float diff = rnx * 0.25f + rny * -0.50f + rnz2 * 0.85f;
            if (diff < 0f) diff = 0f;
            if (diff > 1f) diff = 1f;
            q.shadeAlpha = (int) ((1f - diff) * 130f);

            int s = Math.max(1, skin.getWidth() / 64); // HD skins
            q.src = new Rect(u * s, v * s, (u + w) * s, (v + h) * s);
            if (q.src.left < 0 || q.src.top < 0
                    || q.src.right > skin.getWidth() || q.src.bottom > skin.getHeight()) return;
            out.add(q);
        }
    }
}
