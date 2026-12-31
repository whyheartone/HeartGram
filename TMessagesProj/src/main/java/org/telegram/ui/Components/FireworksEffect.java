/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;

import java.util.Random;

import app.exteraless.appearance.ViewFrameClock;

public class FireworksEffect {
    private static final int[] COLORS = {0xff342eda, 0xfff32015, 0xfffcd753, 0xff19c43a};
    private static final int BURST = 8;
    private static final int MAX_SPARKS = 300;
    private final Paint paint;
    private final BatchParticlesDrawHelper.BatchParticlesBuffer batch;
    private final ViewFrameClock clock = new ViewFrameClock();
    private final Random random = new Random();
    private final Spark[] sparks = new Spark[MAX_SPARKS];
    private long lastTime = -1;
    private float attempts;
    private int count;
    private int angle;
    private float windX, windY = 1f;
    private int amount = 100;
    private boolean changed;

    private static final class Spark {
        float x, y, vx, vy, speed, width, age, lifetime;
        int color, alpha;

        void rotate(float sin, float cos) {
            float x = vx;
            vx = x * cos + vy * sin;
            vy = vy * cos - x * sin;
        }
    }

    public FireworksEffect() {
        for (int i = 0; i < sparks.length; i++) sparks[i] = new Spark();
        if (BatchParticlesDrawHelper.isAvailable()) {
            // One texture and one submit for all sparks, including their individual fades.
            Bitmap dot = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
            brush.setColor(0xffffffff);
            new Canvas(dot).drawCircle(8, 8, 7, brush);
            paint = BatchParticlesDrawHelper.createBatchParticlesPaint(dot);
            batch = new BatchParticlesDrawHelper.BatchParticlesBuffer(MAX_SPARKS);
            batch.fillParticleTextureCords(0, 0, 16, 16);
        } else {
            paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            batch = null;
        }
    }

    public void setMotion(int angle, int amount) {
        angle = Math.max(-60, Math.min(60, angle));
        amount = Math.max(25, Math.min(200, amount));
        if (this.angle != angle) {
            double delta = Math.toRadians(angle - this.angle);
            float sin = (float) Math.sin(delta), cos = (float) Math.cos(delta);
            for (int i = 0; i < count; i++) sparks[i].rotate(sin, cos);
            this.angle = angle;
            windX = (float) Math.sin(Math.toRadians(angle));
            windY = (float) Math.cos(Math.toRadians(angle));
        }
        if (this.amount != amount) {
            this.amount = amount;
            changed = true;
        }
    }

    public void onDraw(View parent, Canvas canvas) {
        if (parent == null || canvas == null || !parent.isShown() || parent.getWindowVisibility() != View.VISIBLE) return;
        long now = parent.getDrawingTime();
        boolean lite = !LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND);
        int fps = lite ? 20 : 60;
        if (clock.advance(parent, now, fps, changed || now < lastTime)) {
            long dt = lastTime >= 0 && now > lastTime && now - lastTime < 250 ? Math.min(64L, now - lastTime) : 0;
            lastTime = now;
            changed = false;
            advance(parent, dt, fps, (lite ? 50 : 150) * amount / 100);
        }
        if (count == 0) return;
        if (batch != null) {
            BatchParticlesDrawHelper.draw(canvas, batch, count, paint);
        } else {
            for (int i = 0; i < count; i++) {
                Spark p = sparks[i];
                paint.setColor(p.color);
                paint.setAlpha(p.alpha);
                paint.setStrokeWidth(p.width);
                canvas.drawPoint(p.x, p.y, paint);
            }
        }
    }

    private void advance(View parent, long dt, int fps, int limit) {
        count = Math.min(count, limit);
        for (int i = 0; i < count; i++) {
            Spark p = sparks[i];
            p.age += dt;
            if (p.age >= p.lifetime) {
                sparks[i--] = sparks[--count];
                sparks[count] = p;
                continue;
            }
            p.alpha = (int) (255 * (1f - AndroidUtilities.decelerateInterpolator.getInterpolation(p.age / p.lifetime)));
            p.x += p.vx * p.speed * dt;
            p.y += p.vy * p.speed * dt;
            p.vx += windX * dt * .01f;
            p.vy += windY * dt * .01f;
        }
        attempts += (dt == 0 ? 1f : dt * fps * .001f) * amount * .01f;
        int trials = (int) attempts;
        attempts -= trials;
        for (int i = 0; i < trials && count + BURST <= limit; i++) {
            if (random.nextBoolean()) burst(parent);
        }
        if (batch == null) return;
        for (int i = 0; i < count; i++) {
            Spark p = sparks[i];
            float r = p.width * (8f / 14f);
            batch.setParticleColor(i, (p.color & 0x00ffffff) | p.alpha << 24);
            batch.setParticleVertexCords(i, p.x - r, p.y - r, p.x + r, p.y + r);
        }
    }

    private void burst(View parent) {
        int height = parent.getMeasuredHeight();
        int top = height > AndroidUtilities.statusBarHeight + AndroidUtilities.dp(20) ? AndroidUtilities.statusBarHeight : 0;
        float cx = random.nextFloat() * parent.getMeasuredWidth();
        float cy = top + random.nextFloat() * Math.max(1, height - top - AndroidUtilities.dp(20));
        int color = COLORS[random.nextInt(COLORS.length)];
        float width = AndroidUtilities.dp(1.5f);
        for (int i = 0; i < BURST; i++) {
            Spark p = sparks[count++];
            p.x = cx;
            p.y = cy;
            double direction = Math.toRadians(random.nextInt(270) - 225);
            p.vx = (float) Math.cos(direction) * 1.5f;
            p.vy = (float) Math.sin(direction);
            p.rotate(windX, windY);
            p.speed = (20f + random.nextFloat() * 4f) / 500f;
            p.color = color;
            p.alpha = 255;
            p.age = 0;
            p.lifetime = 1000 + random.nextInt(1000);
            p.width = width * Math.max(1f, random.nextFloat() * 1.5f);
        }
    }
}
