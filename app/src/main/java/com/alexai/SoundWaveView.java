package com.alexai;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

public class SoundWaveView extends View {

    private static final float TWO_PI = (float) (Math.PI * 2);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private ValueAnimator animator;
    private float phase;
    private float audioLevel;
    private VoiceOrbView.State state = VoiceOrbView.State.IDLE;
    private boolean animationsEnabled = true;

    public SoundWaveView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2 * density);
    }

    public void setListening(boolean listening) {
        setState(listening
            ? VoiceOrbView.State.LISTENING
            : VoiceOrbView.State.IDLE);
    }

    public void setAudioLevel(float level) {
        audioLevel = Math.max(0f, Math.min(1f, level));
        if (state == VoiceOrbView.State.LISTENING
                || state == VoiceOrbView.State.SPEAKING) {
            invalidate();
        }
    }

    public void setState(VoiceOrbView.State state) {
        if (state == null || this.state == state) {
            return;
        }
        this.state = state;
        if (state != VoiceOrbView.State.LISTENING
                && state != VoiceOrbView.State.SPEAKING) {
            audioLevel = 0f;
        }
        restartAnimator();
        invalidate();
    }

    public void setAnimationsEnabled(boolean enabled) {
        if (animationsEnabled == enabled) {
            return;
        }
        animationsEnabled = enabled;
        if (enabled) {
            restartAnimator();
        } else {
            stopAnimator();
        }
        invalidate();
    }

    private boolean isAnimationVisible() {
        return animationsEnabled
            && isAttachedToWindow()
            && getWindowVisibility() == VISIBLE
            && isShown();
    }

    private void restartAnimator() {
        stopAnimator();
        if (!isAnimationVisible() || state == VoiceOrbView.State.IDLE) {
            invalidate();
            return;
        }
        long duration = state == VoiceOrbView.State.SPEAKING ? 800L
            : state == VoiceOrbView.State.LISTENING ? 1800L
            : state == VoiceOrbView.State.THINKING ? 4200L
            : 2200L;
        animator = ValueAnimator.ofFloat(0f, TWO_PI);
        animator.setDuration(duration);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(valueAnimator -> {
            phase = (float) valueAnimator.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        restartAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimator();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            restartAnimator();
        } else {
            stopAnimator();
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            restartAnimator();
        } else {
            stopAnimator();
        }
    }

    private void stopAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int bars = 35;
        float barWidth = 2 * density;
        float gap = 2.5f * density;
        float totalWidth = bars * barWidth + (bars - 1) * gap;
        float startX = (getWidth() - totalWidth) / 2f;
        float centerY = getHeight() / 2f;

        for (int index = 0; index < bars; index++) {
            float envelope = (float) Math.sin(
                Math.PI * (index + 1) / (bars + 1)
            );
            float modulation = (float) Math.abs(
                Math.sin(phase + index * 0.53f)
            );
            float response;
            if (state == VoiceOrbView.State.LISTENING
                    || state == VoiceOrbView.State.SPEAKING) {
                response = audioLevel;
            } else if (state == VoiceOrbView.State.THINKING) {
                response = 0.16f + 0.22f * modulation;
            } else if (state == VoiceOrbView.State.ERROR) {
                response = 0.12f + 0.08f * modulation;
            } else {
                response = 0.035f + 0.025f * modulation;
            }
            float height = (2f + 23f * envelope * response) * density;
            paint.setColor(state == VoiceOrbView.State.ERROR
                ? 0xFFE9785E
                : state == VoiceOrbView.State.THINKING
                    ? 0xFFFFC45C
                    : 0xFF42DFFF);
            paint.setAlpha(state == VoiceOrbView.State.IDLE ? 95 : 225);
            float x = startX + index * (barWidth + gap) + barWidth / 2f;
            canvas.drawLine(
                x,
                centerY - height / 2f,
                x,
                centerY + height / 2f,
                paint
            );
        }

        if (state == VoiceOrbView.State.IDLE && isAnimationVisible()) {
            phase = (phase + 0.035f) % TWO_PI;
            postInvalidateDelayed(120L);
        }
    }
}
