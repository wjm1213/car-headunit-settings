package com.tencent.mm;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Checkable;

/**
 * 自绘现代圆角药丸开关组件，支持平滑位移与轨道渐变动画。
 */
public class PillSwitch extends View implements Checkable {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(PillSwitch view, boolean isChecked);
    }

    private static final int COLOR_TRACK_ON = 0xFF3B82F6;
    private static final int COLOR_TRACK_OFF = 0xFF334155;
    private static final int COLOR_THUMB = 0xFFFFFFFF;
    private static final int COLOR_SHADOW = 0x38000000;
    private static final long ANIM_DURATION_MS = 180L;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final ArgbEvaluator colorEvaluator = new ArgbEvaluator();

    private boolean checked;
    private float progress; // 0f = 关闭, 1f = 开启
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    public PillSwitch(Context context) {
        super(context);
        trackPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(COLOR_SHADOW);
        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(COLOR_THUMB);

        setClickable(true);
        setFocusable(true);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isEnabled()) {
                    toggle();
                }
            }
        });
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1.0f : 0.38f);
    }

    @Override
    public boolean isChecked() {
        return checked;
    }

    @Override
    public void setChecked(boolean checked) {
        setCheckedInternal(checked, false, true);
    }

    /**
     * 静默同步开关状态（无动画且不触发回调），用于 UI 状态刷新。
     */
    public void setCheckedSilently(boolean checked) {
        setCheckedInternal(checked, false, false);
    }

    public void setChecked(boolean checked, boolean animate) {
        setCheckedInternal(checked, animate, true);
    }

    @Override
    public void toggle() {
        setCheckedInternal(!checked, true, true);
    }

    private void setCheckedInternal(boolean target, boolean animate, boolean notify) {
        boolean changed = (this.checked != target);
        this.checked = target;
        float targetProgress = target ? 1.0f : 0.0f;

        if (animator != null) {
            animator.cancel();
            animator = null;
        }

        if (animate && isAttachedToWindow()) {
            animator = ValueAnimator.ofFloat(progress, targetProgress);
            animator.setDuration(ANIM_DURATION_MS);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    progress = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        } else {
            progress = targetProgress;
            invalidate();
        }

        if (changed && notify && listener != null) {
            listener.onCheckedChanged(this, target);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        int defaultW = Math.round(52.0f * density);
        int defaultH = Math.round(30.0f * density);
        int w = resolveSize(defaultW, widthMeasureSpec);
        int h = resolveSize(defaultH, heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        float radius = h * 0.5f;
        trackRect.set(0f, 0f, w, h);

        int trackColor = (Integer) colorEvaluator.evaluate(progress, COLOR_TRACK_OFF, COLOR_TRACK_ON);
        trackPaint.setColor(trackColor);
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint);

        float pad = Math.max(2.0f, h * 0.11f);
        float thumbRadius = radius - pad;
        float startCx = pad + thumbRadius;
        float endCx = w - pad - thumbRadius;
        float cx = startCx + (endCx - startCx) * progress;
        float cy = radius;

        // 柔和下投影
        float shadowOffset = Math.max(1.0f, h * 0.04f);
        canvas.drawCircle(cx, cy + shadowOffset, thumbRadius + 0.5f, shadowPaint);
        canvas.drawCircle(cx, cy, thumbRadius, thumbPaint);
    }
}
