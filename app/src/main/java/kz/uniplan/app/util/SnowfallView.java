package kz.uniplan.app.util;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import java.util.Random;

/** Decorative overlay with no controls. It never intercepts interaction or runs offscreen. */
final class SnowfallView extends View {
    private static final int COUNT = 28;
    private static final long FRAME_MS = 33;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] x0 = new float[COUNT], y0 = new float[COUNT], speed = new float[COUNT];
    private final float[] sway = new float[COUNT], radius = new float[COUNT];
    private final int[] opacity = new int[COUNT];
    private final float density;
    private long startedAt, heldAt;
    private boolean moving;
    private int snowColor;

    SnowfallView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        setClickable(false);
        setLongClickable(false);
        Random seeds = new Random(7919);
        for (int i = 0; i < COUNT; i++) {
            x0[i] = seeds.nextFloat();
            y0[i] = seeds.nextFloat();
            speed[i] = (15f + seeds.nextFloat() * 24f) * density;
            sway[i] = (3f + seeds.nextFloat() * 9f) * density;
            radius[i] = (0.85f + seeds.nextFloat() * 1.5f) * density;
            opacity[i] = 74 + seeds.nextInt(35);
        }
    }

    void updateColors(AppearancePalette palette) {
        int color = AppearancePalette.ink(palette.background) == Color.BLACK
                ? AppearancePalette.blend(palette.accent, 0xff315968, 0.64) : 0xffe9f6ff;
        if (color != snowColor) { snowColor = color; invalidate(); }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshMotion();
    }

    @Override protected void onDetachedFromWindow() {
        holdMotion();
        super.onDetachedFromWindow();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        refreshMotion();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        refreshMotion();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        refreshMotion();
    }

    private boolean animationAllowed() {
        if (Build.VERSION.SDK_INT >= 26) return ValueAnimator.areAnimatorsEnabled();
        return Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
    }

    private void refreshMotion() {
        boolean active = isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE
                && hasWindowFocus() && animationAllowed();
        if (active && !moving) {
            startedAt = SystemClock.uptimeMillis() - heldAt;
            moving = true;
            invalidate();
        } else if (!active) {
            holdMotion();
        }
    }

    private void holdMotion() {
        if (moving) {
            heldAt = SystemClock.uptimeMillis() - startedAt;
            moving = false;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        double elapsed = (moving ? SystemClock.uptimeMillis() - startedAt : heldAt) / 1000.0;
        float pad = 8 * density;
        float track = getHeight() + pad * 2;
        for (int i = 0; i < COUNT; i++) {
            float x = x0[i] * getWidth() + (float) Math.sin(elapsed * 0.8 + i) * sway[i];
            float y = (float) ((y0[i] * track + elapsed * speed[i]) % track) - pad;
            paint.setColor(snowColor);
            paint.setAlpha(opacity[i]);
            canvas.drawCircle(x, y, radius[i], paint);
            if (i % 7 == 0) {
                float arm = radius[i] * 2.2f;
                paint.setStrokeWidth(density * 0.75f);
                canvas.drawLine(x - arm, y, x + arm, y, paint);
                canvas.drawLine(x, y - arm, x, y + arm, paint);
            }
        }
        if (moving) postInvalidateDelayed(FRAME_MS);
    }
}
