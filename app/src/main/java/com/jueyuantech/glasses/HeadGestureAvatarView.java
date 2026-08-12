package com.jueyuantech.glasses;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;

public class HeadGestureAvatarView extends View {

    private static final int ORANGE = 0xFFFF7A00;
    private static final int FAN_DIR_RIGHT = 1;
    private static final int FAN_DIR_LEFT = -1;

    private float pitchDegrees = 0f;
    private ValueAnimator pitchAnimator;
    private int fanDirection = FAN_DIR_RIGHT;
    private float allowedMinDeg = -60f;
    private float allowedMaxDeg = 60f;

    private final RectF avatarBounds = new RectF();
    private final Rect tmpRect = new Rect();
    private final RectF arcRect = new RectF();
    private float pivotX;
    private float pivotY;
    private float fanRadius;

    private Drawable avatarDrawable;
    private final Paint baselinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rangePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint currentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pivotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public HeadGestureAvatarView(Context context) {
        this(context, null);
    }

    public HeadGestureAvatarView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public HeadGestureAvatarView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        avatarDrawable = AppCompatResources.getDrawable(context, R.drawable.ic_head_gesture_avatar);

        baselinePaint.setStyle(Paint.Style.STROKE);
        baselinePaint.setColor(ORANGE);
        baselinePaint.setAlpha(170);
        baselinePaint.setStrokeWidth(dp(2f));
        baselinePaint.setPathEffect(new DashPathEffect(new float[]{dp(8f), dp(6f)}, 0));

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setColor(Color.parseColor("#2B2F3F"));
        arcPaint.setAlpha(170);
        arcPaint.setStrokeWidth(dp(2f));
        arcPaint.setPathEffect(new DashPathEffect(new float[]{dp(8f), dp(6f)}, 0));

        rangePaint.setStyle(Paint.Style.STROKE);
        rangePaint.setColor(Color.parseColor("#2B2F3F"));
        rangePaint.setAlpha(110);
        rangePaint.setStrokeWidth(dp(2f));
        rangePaint.setPathEffect(new DashPathEffect(new float[]{dp(7f), dp(6f)}, 0));

        currentPaint.setStyle(Paint.Style.STROKE);
        currentPaint.setColor(getResources().getColor(R.color.venus_green));
        currentPaint.setStrokeWidth(dp(3f));
        currentPaint.setStrokeCap(Paint.Cap.ROUND);

        pivotPaint.setStyle(Paint.Style.FILL);
        pivotPaint.setColor(ORANGE);

        textPaint.setColor(Color.parseColor("#2B2F3F"));
        textPaint.setAlpha(220);
        textPaint.setTextSize(dp(14f));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float paddingH = dp(14f);
        float paddingV = dp(34f);

        float iconSize = Math.min(h * 0.78f, w * 0.34f);
        iconSize = Math.max(iconSize, dp(28f));
        iconSize = Math.min(iconSize, dp(168f));

        pivotY = h * 0.5f;
        pivotX = fanDirection == FAN_DIR_RIGHT
                ? paddingH + iconSize * 0.5f
                : w - paddingH - iconSize * 0.5f;

        float available = fanDirection == FAN_DIR_RIGHT
                ? Math.max(0f, w - pivotX - paddingH)
                : Math.max(0f, pivotX - paddingH);

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textHeight = Math.abs(fm.ascent) + Math.abs(fm.descent);
        float labelExtra = dp(12f) + textHeight;

        float halfHeightAvailable = Math.max(0f, h * 0.5f - paddingV);
        float verticalLimit = halfHeightAvailable / 0.8660254f - labelExtra;

        float horizontalLimit = available - labelExtra;
        fanRadius = Math.min(w * 0.70f, Math.min(Math.max(0f, horizontalLimit), Math.max(0f, verticalLimit)));

        avatarBounds.set(
                pivotX - iconSize * 0.5f,
                pivotY - iconSize * 0.5f,
                pivotX + iconSize * 0.5f,
                pivotY + iconSize * 0.5f
        );

        arcRect.set(
                pivotX - fanRadius,
                pivotY - fanRadius,
                pivotX + fanRadius,
                pivotY + fanRadius
        );
    }

    public float getPitchDegrees() {
        return pitchDegrees;
    }

    public void setPitchDegrees(float pitchDegrees) {
        setPitchDegrees(pitchDegrees, false);
    }

    public void setFanDirection(boolean expandToRight) {
        int dir = expandToRight ? FAN_DIR_RIGHT : FAN_DIR_LEFT;
        if (fanDirection == dir) {
            return;
        }
        fanDirection = dir;
        requestLayout();
        invalidate();
    }

    public void setAllowedRangeDegrees(float minDeg, float maxDeg) {
        float min = Math.min(minDeg, maxDeg);
        float max = Math.max(minDeg, maxDeg);
        allowedMinDeg = min;
        allowedMaxDeg = max;
        if (pitchDegrees < allowedMinDeg || pitchDegrees > allowedMaxDeg) {
            pitchDegrees = clamp(pitchDegrees, allowedMinDeg, allowedMaxDeg);
        }
        invalidate();
    }

    public void setPitchDegrees(float pitchDegrees, boolean animate) {
        float clamped = clamp(pitchDegrees, allowedMinDeg, allowedMaxDeg);
        if (!animate) {
            cancelAnimator();
            applyPitch(clamped);
            return;
        }

        float start = this.pitchDegrees;
        if (Math.abs(start - clamped) < 0.01f) {
            return;
        }
        cancelAnimator();

        pitchAnimator = ValueAnimator.ofFloat(start, clamped);
        pitchAnimator.setDuration(160L);
        pitchAnimator.setInterpolator(new DecelerateInterpolator());
        pitchAnimator.addUpdateListener(animation -> applyPitch((float) animation.getAnimatedValue()));
        pitchAnimator.start();
    }

    private void applyPitch(float pitchDegrees) {
        this.pitchDegrees = pitchDegrees;
        invalidate();
    }

    private void cancelAnimator() {
        if (pitchAnimator != null) {
            pitchAnimator.cancel();
            pitchAnimator = null;
        }
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        canvas.drawLine(pivotX, pivotY, pivotX + fanRadius * fanDirection, pivotY, baselinePaint);
        drawDecorativeArc(canvas);
        drawAllowedBoundaries(canvas);

        if (avatarDrawable != null) {
            tmpRect.set(
                    Math.round(avatarBounds.left),
                    Math.round(avatarBounds.top),
                    Math.round(avatarBounds.right),
                    Math.round(avatarBounds.bottom)
            );
            avatarDrawable.setBounds(tmpRect);
            canvas.save();
            canvas.rotate(-pitchDegrees, pivotX, pivotY);
            avatarDrawable.draw(canvas);
            canvas.restore();
        }

        drawRay(canvas, pitchDegrees, fanRadius, currentPaint);
        canvas.drawCircle(pivotX, pivotY, dp(3.5f), pivotPaint);
        drawAngleLabel(canvas, pitchDegrees, fanRadius);
    }

    private void drawRay(Canvas canvas, float angleDeg, float len, Paint paint) {
        double rad = fanDirection == FAN_DIR_RIGHT
                ? Math.toRadians(-angleDeg)
                : Math.toRadians(180f + angleDeg);
        float endX = (float) (pivotX + Math.cos(rad) * len);
        float endY = (float) (pivotY + Math.sin(rad) * len);
        canvas.drawLine(pivotX, pivotY, endX, endY, paint);
    }

    private void drawAngleLabel(Canvas canvas, float angleDeg, float len) {
        double rad = fanDirection == FAN_DIR_RIGHT
                ? Math.toRadians(-angleDeg)
                : Math.toRadians(180f + angleDeg);
        float labelR = len + dp(10f);
        float x = (float) (pivotX + Math.cos(rad) * labelR);
        float y = (float) (pivotY + Math.sin(rad) * labelR);
        String label = ((int) angleDeg) + "°";
        canvas.drawText(label, x, y, textPaint);
    }

    private void drawAllowedBoundaries(Canvas canvas) {
        drawRay(canvas, allowedMinDeg, fanRadius, rangePaint);
        drawRay(canvas, allowedMaxDeg, fanRadius, rangePaint);
    }

    private void drawDecorativeArc(Canvas canvas) {
        if (fanDirection == FAN_DIR_RIGHT) {
            canvas.drawArc(arcRect, -60f, 120f, false, arcPaint);
        } else {
            canvas.drawArc(arcRect, 120f, 120f, false, arcPaint);
        }
    }
}
