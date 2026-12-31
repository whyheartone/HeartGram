/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;

import java.util.Arrays;
import java.util.Random;

import app.exteraless.appearance.ViewFrameClock;

public class SnowflakesEffect {
    private BatchParticlesDrawHelper.BatchParticlesBuffer batchParticlesBuffer;
    private final Paint batchParticlesPaint;

    private final Paint particlePaint;
    private final Paint bitmapPaint = new Paint();
    private int colorKey = Theme.key_actionBarDefaultTitle;
    private int forcedColor;
    private final int viewType;
    private final Random random = new Random();
    private Particle[] particles;
    private int count;
    private int angle;
    private int amount = 100;
    private int appliedAmount = 100;
    private float attempts;

    Bitmap particleBitmap;

    private final ViewFrameClock clock = new ViewFrameClock();
    private long lastAnimationTime = -1;
    private int batchColor;
    private int batchCount;

    private class Particle {
        float x;
        float y;
        float vx;
        float vy;
        int spread;
        float speed;
        float alpha;
        float lifeTime;
        float currentTime;
        float scale;
        int type;

        void aim() {
            double radians = Math.toRadians(angle + spread);
            vx = (float) Math.sin(radians) * speed;
            vy = (float) Math.cos(radians) * speed;
        }

        public void draw(Canvas canvas) {
            switch (type) {
                case 0: {
                    particlePaint.setAlpha((int) (255 * alpha));
                    canvas.drawPoint(x, y, particlePaint);
                    break;
                }
                case 1:
                default: {
                    if (particleBitmap == null) {
                        particleBitmap = createParticlesBitmap(false);
                    }
                    bitmapPaint.setAlpha((int) (255 * alpha));
                    canvas.save();
                    canvas.scale(scale, scale, x, y);
                    canvas.drawBitmap(particleBitmap, x, y, bitmapPaint);
                    canvas.restore();
                    break;
                }
            }

        }
    }

    private int color;

    public SnowflakesEffect(int viewType) {
        this.viewType = viewType;
        particles = new Particle[viewType == 0 ? 100 : 300];
        for (int i = 0; i < particles.length; i++) particles[i] = new Particle();
        particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        particlePaint.setStrokeWidth(dp(1.5f));
        particlePaint.setStrokeCap(Paint.Cap.ROUND);
        particlePaint.setStyle(Paint.Style.STROKE);

        if (BatchParticlesDrawHelper.isAvailable()) {
            batchParticlesBuffer = new BatchParticlesDrawHelper.BatchParticlesBuffer(particles.length);
            batchParticlesPaint = BatchParticlesDrawHelper.createBatchParticlesPaint(createParticlesBitmap(true));
        } else {
            batchParticlesBuffer = null;
            batchParticlesPaint = null;
        }

        updateColors();
    }

    /** Positive degrees lean right from vertical. Keep natural variation around that direction. */
    public void setMotion(int angle, int amount) {
        angle = Math.max(-60, Math.min(60, angle));
        if (this.angle != angle) {
            this.angle = angle;
            for (int i = 0; i < count; i++) particles[i].aim();
        }
        this.amount = Math.max(25, Math.min(200, amount));
        // Grow only once, outside the draw loop, when opting into extra wallpaper snow.
        if (viewType != 0 && this.amount > 100 && particles.length == 300) {
            particles = Arrays.copyOf(particles, 600);
            for (int i = 300; i < particles.length; i++) particles[i] = new Particle();
            if (batchParticlesBuffer != null) {
                batchParticlesBuffer = new BatchParticlesDrawHelper.BatchParticlesBuffer(particles.length);
                batchCount = 0;
            }
        }
    }

    public void setForcedColor(int forcedColor) {
        this.forcedColor = forcedColor;
        updateColors();
    }

    public void setColorKey(int key) {
        colorKey = key;
        updateColors();
    }

    public void updateColors() {
        final int color = forcedColor != 0 ? forcedColor : Theme.getColor(colorKey) & 0xffe6e6e6;
        if (this.color != color) {
            this.color = color;
            particlePaint.setColor(color);
        }
    }

    private void updateParticles(long dt) {
        for (int a = 0; a < count; a++) {
            Particle particle = particles[a];
            if (particle.currentTime >= particle.lifeTime) {
                particles[a] = particles[--count];
                particles[count] = particle;
                a--;
                continue;
            }
            if (viewType == 0) {
                if (particle.currentTime < 200.0f) {
                    particle.alpha = AndroidUtilities.accelerateInterpolator.getInterpolation(particle.currentTime / 200.0f);
                } else {
                    particle.alpha = 1.0f - AndroidUtilities.decelerateInterpolator.getInterpolation((particle.currentTime - 200.0f) / (particle.lifeTime - 200.0f));
                }
            } else {
                if (particle.currentTime < 200.0f) {
                    particle.alpha = AndroidUtilities.accelerateInterpolator.getInterpolation(particle.currentTime / 200.0f);
                } else if (particle.lifeTime - particle.currentTime < 2000) {
                    particle.alpha = AndroidUtilities.decelerateInterpolator.getInterpolation((particle.lifeTime - particle.currentTime) / 2000);
                } else {
                    particle.alpha = 1f;
                }
            }
            particle.x += particle.vx * dt;
            particle.y += particle.vy * dt;
            particle.currentTime += dt;
        }
    }

    public void onDraw(View parent, Canvas canvas) {
        onDraw(parent, canvas, false);
    }

    public void onDraw(View parent, Canvas canvas, boolean explicitlyEnabled) {
        onDraw(parent, canvas, explicitlyEnabled, false);
    }

    public void onDraw(View parent, Canvas canvas, boolean explicitlyEnabled, boolean overVideo) {
        if (parent == null || canvas == null || !parent.isShown() || parent.getWindowVisibility() != View.VISIBLE) return;
        boolean full = LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND);
        if (!full && !explicitlyEnabled) return;
        // Video, scrolling and blur passes may all redraw the same frame. Advance
        // once per tick and reuse the packed vertices for the other draws.
        long now = parent.getDrawingTime();
        int fps = !full ? 20 : overVideo ? 30 : 60;
        boolean advance = clock.advance(parent, now, fps, now < lastAnimationTime || amount != appliedAmount);
        if (advance) {
            long dt = lastAnimationTime >= 0 && now > lastAnimationTime && now - lastAnimationTime < 250
                    ? Math.min(64L, now - lastAnimationTime) : 0;
            lastAnimationTime = now;
            emit(parent, full, overVideo, fps, dt);
            updateParticles(dt);
        }

        updateColors();
        if (batchParticlesBuffer != null) {
            if (advance || batchColor != color) updateBatch();
            if (batchCount > 0) BatchParticlesDrawHelper.draw(canvas, batchParticlesBuffer, batchCount, batchParticlesPaint);
        } else {
            for (int a = 0; a < count; a++) particles[a].draw(canvas);
        }
    }

    private void updateBatch() {
        batchColor = color;
        final int texSize = dp(TEXTURE_SIZE_DP);

        for (int a = 0; a < count; a++) {
            Particle particle = particles[a];
            final float x = particle.x, y = particle.y;
            final float h = particle.type == 0 ? (texSize / 2f) : (texSize / 2f * particle.scale);
            final float tx = particle.type == 0 ? texSize : 0;

            batchParticlesBuffer.setParticleColor(a, ColorUtils.setAlphaComponent(color, (int) (255 * Utilities.clamp01(particle.alpha))));
            batchParticlesBuffer.setParticleVertexCords(a, x - h, y - h, x + h, y + h);
            batchParticlesBuffer.setParticleTextureCords(a, tx, 0, tx + texSize, texSize);
        }
        batchCount = count;
    }

    private void emit(View parent, boolean full, boolean overVideo, int fps, long dt) {
        final boolean header = viewType == 0;
        int budget = header ? 100 : 300;
        if (!full) budget /= 4;
        else if (overVideo) budget /= 2;
        final int limit = Math.min(particles.length, budget * amount / 100);
        int width = parent.getMeasuredWidth();
        int height = parent.getMeasuredHeight();
        int top = header && height > AndroidUtilities.statusBarHeight + dp(20) ? AndroidUtilities.statusBarHeight : 0;
        int span = header ? Math.max(1, height - top - dp(20)) : height;
        if (amount != appliedAmount) {
            // Populate a live preview immediately, with staggered ages so flakes
            // don't all fade out together. These are the old steady-state counts.
            int typical = header ? (!full ? 12 : overVideo ? 18 : 37) : full ? budget : 48;
            int target = Math.min(limit, Math.round(typical * amount / 100f));
            count = Math.min(count, target);
            while (count < target) {
                Particle p = spawn(width, top, span);
                p.currentTime = random.nextFloat() * p.lifeTime;
            }
            appliedAmount = amount;
        }
        count = Math.min(count, limit);
        // Match the original 30% spawn chance at nominal cadence. A missed
        // frame or a 90 Hz display must not change the selected density.
        int trials = header ? 1 : !full ? 2 : overVideo ? 5 : 10;
        attempts += trials * amount * (dt == 0 ? 1f : dt * fps * .001f) * .01f;
        int n = (int) attempts;
        attempts -= n;
        for (int i = 0; i < n && count < limit; i++) {
            if (random.nextFloat() > .7f) spawn(width, top, span);
        }
    }

    private Particle spawn(int width, int top, int span) {
        Particle p = particles[count++];
        p.x = random.nextFloat() * width;
        p.y = top + random.nextFloat() * span;
        p.spread = 20 - random.nextInt(40);
        p.speed = (20f + random.nextFloat() * 4f) / 500f;
        p.aim();
        p.currentTime = 0;
        p.scale = random.nextFloat() * 1.2f;
        p.type = random.nextInt(2);
        p.lifeTime = viewType == 0 ? 2000 + random.nextInt(100) : 3000 + random.nextInt(2000);
        return p;
    }

    private static final int TEXTURE_SIZE_DP = 10;
    private static Bitmap createParticlesBitmap(boolean useFull) {
        final Paint particleThinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        particleThinPaint.setStrokeWidth(dp(0.5f));
        particleThinPaint.setStrokeCap(Paint.Cap.ROUND);
        particleThinPaint.setStyle(Paint.Style.STROKE);
        particleThinPaint.setColor(0xFFFFFFFF);

        final Bitmap particleBitmap = Bitmap.createBitmap(useFull ? dp(TEXTURE_SIZE_DP * 2) : dp(TEXTURE_SIZE_DP), dp(TEXTURE_SIZE_DP), Bitmap.Config.ARGB_8888);
        final Canvas bitmapCanvas = new Canvas(particleBitmap);
        final float px = dpf2(2.0f) * 2;
        final float px1 = -dpf2(0.57f) * 2;
        final float py1 = dpf2(1.55f) * 2;
        final float x = dp(TEXTURE_SIZE_DP / 2f);
        final float y = dp(TEXTURE_SIZE_DP / 2f);
        final float angleDiff = (float) (Math.PI / 180 * 60);

        float angle = (float) -Math.PI / 2;
        for (int a = 0; a < 6; a++) {
            float x1 = (float) Math.cos(angle) * px;
            float y1 = (float) Math.sin(angle) * px;
            float cx = x1 * 0.66f;
            float cy = y1 * 0.66f;
            bitmapCanvas.drawLine(x, y, x + x1, y + y1, particleThinPaint);

            float angle2 = (float) (angle - Math.PI / 2);
            x1 = (float) (Math.cos(angle2) * px1 - Math.sin(angle2) * py1);
            y1 = (float) (Math.sin(angle2) * px1 + Math.cos(angle2) * py1);
            bitmapCanvas.drawLine(x + cx, y + cy, x + x1, y + y1, particleThinPaint);

            x1 = (float) (-Math.cos(angle2) * px1 - Math.sin(angle2) * py1);
            y1 = (float) (-Math.sin(angle2) * px1 + Math.cos(angle2) * py1);
            bitmapCanvas.drawLine(x + cx, y + cy, x + x1, y + y1, particleThinPaint);

            angle += angleDiff;
        }

        if (useFull) {
            final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            particlePaint.setStrokeWidth(dp(1.5f));
            particlePaint.setStrokeCap(Paint.Cap.ROUND);
            particlePaint.setStyle(Paint.Style.STROKE);
            particlePaint.setColor(0xFFFFFFFF);
            bitmapCanvas.drawPoint(dp(TEXTURE_SIZE_DP * 1.5f), dp(TEXTURE_SIZE_DP / 2f), particlePaint);
        }

        return particleBitmap;
    }
}
