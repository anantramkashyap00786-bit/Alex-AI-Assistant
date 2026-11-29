package com.alexai;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.LinearGradient;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.Locale;

public final class VoiceOrbView extends View {

    public enum State {
        IDLE,
        LISTENING,
        THINKING,
        SPEAKING,
        ERROR
    }

    private static final float DESIGN_SIZE = 240f;
    private static final float CENTER = DESIGN_SIZE / 2f;
    private static final float TWO_PI = (float) (Math.PI * 2f);
    private static final int WAVE_SAMPLES = 128;
    private static final int RADIAL_TRACE_COUNT = 84;
    private static final float[] WAVE_RADII = {54f, 69f, 84f, 99f};

    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path signalPath = new Path();
    private final Path radialTracePath = new Path();
    private final Path[] energyWavePaths = new Path[WAVE_RADII.length];
    private final Shader waveGradient;
    private final Shader centerGlowGradient;

    private ValueAnimator animator;
    private State state = State.IDLE;
    private float phase;
    private float audioLevel;
    private boolean animationsEnabled = true;

    public VoiceOrbView(Context context, AttributeSet attrs) {
        super(context, attrs);
        auraPaint.setShader(new RadialGradient(
            CENTER,
            CENTER,
            112f,
            new int[]{0x552EDFFF, 0x221B86CB, 0x00070D19},
            new float[]{0f, 0.58f, 1f},
            Shader.TileMode.CLAMP
        ));
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
        ringPaint.setStrokeJoin(Paint.Join.ROUND);
        waveGradient = new SweepGradient(
            CENTER,
            CENTER,
            new int[]{0x00349DCE, 0xFF35BFFF, 0xFFA0F7FF, 0xFF35BFFF, 0x00349DCE},
            new float[]{0f, 0.18f, 0.5f, 0.82f, 1f}
        );
        centerGlowGradient = new RadialGradient(
            CENTER,
            CENTER,
            16f,
            new int[]{0xFFB8F8FF, 0xAA35BFFF, 0x00349DCE},
            new float[]{0f, 0.28f, 1f},
            Shader.TileMode.CLAMP
        );
        ringPaint.setShader(waveGradient);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(1.4f);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeWidth(2.4f);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        barPaint.setShader(new LinearGradient(
            55f,
            0f,
            185f,
            0f,
            new int[]{0x00349DCE, 0xFF35BFFF, 0xFFA0F7FF, 0xFF35BFFF, 0x00349DCE},
            new float[]{0f, 0.18f, 0.5f, 0.82f, 1f},
            Shader.TileMode.CLAMP
        ));
        for (int index = 0; index < energyWavePaths.length; index++) {
            energyWavePaths[index] = new Path();
        }
        setClickable(true);
        setFocusable(true);
        setContentDescription(
            "Alex AI abstract signal interface. Hands-free listening is available."
        );
    }

    public void setState(State newState) {
        if (newState == null || state == newState) {
            return;
        }
        state = newState;
        setContentDescription(
            "Alex AI waveform, "
                + newState.name().toLowerCase(Locale.ROOT)
                + "."
        );
        restartAnimator();
        invalidate();
    }

    public void setAudioLevel(float level) {
        audioLevel = Math.max(0f, Math.min(1f, level));
        if (state == State.LISTENING || state == State.SPEAKING) {
            invalidate();
        }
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
        if (!isAnimationVisible() || state == State.IDLE) {
            invalidate();
            return;
        }
        long duration = state == State.LISTENING ? 2200L
            : state == State.THINKING ? 3800L
            : state == State.SPEAKING ? 1600L
            : 2600L;
        animator = ValueAnimator.ofFloat(0f, TWO_PI);
        animator.setDuration(duration);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(value -> {
            phase = (float) value.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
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

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(
            getWidth() / DESIGN_SIZE,
            getHeight() / DESIGN_SIZE
        );
        int save = canvas.save();
        canvas.translate(
            (getWidth() - DESIGN_SIZE * scale) / 2f,
            (getHeight() - DESIGN_SIZE * scale) / 2f
        );
        canvas.scale(scale, scale);

        float pulse = (float) ((Math.sin(phase) + 1f) * 0.5f);
        int accent = state == State.ERROR ? 0xFFFF795E
            : state == State.THINKING ? 0xFF63BFFF
            : state == State.SPEAKING ? 0xFF7CF1FF
            : state == State.LISTENING ? 0xFF35CFFF
            : 0xFF2C7798;
        drawAura(canvas, pulse);
        drawEnergyWaves(canvas, accent, pulse);
        drawEnergyCore(canvas, accent, pulse);
        drawSignalTrace(canvas, accent, pulse);
        drawParticles(canvas, accent, pulse);

        if (state == State.IDLE && isAnimationVisible()) {
            phase = (phase + 0.018f) % TWO_PI;
            postInvalidateDelayed(120L);
        }
        canvas.restoreToCount(save);
    }

    private void drawAura(Canvas canvas, float pulse) {
        auraPaint.setAlpha(state == State.IDLE ? 34 : 76 + (int) (74f * pulse));
        canvas.drawCircle(CENTER, CENTER, 108f, auraPaint);
    }

    private void drawEnergyWaves(Canvas canvas, int accent, float pulse) {
        boolean active = state == State.LISTENING || state == State.THINKING
            || state == State.SPEAKING;
        ringPaint.setShader(state == State.ERROR ? null : waveGradient);
        if (state == State.ERROR) {
            ringPaint.setColor(accent);
        }
        ringPaint.setStyle(Paint.Style.STROKE);
        float amplitude = state == State.LISTENING
            ? 3.5f + audioLevel * 2f
            : state == State.THINKING ? 2f + pulse * 1.2f
            : state == State.SPEAKING ? 2.4f + audioLevel * 4f + pulse
            : state == State.ERROR ? 0.8f
            : 1.1f;
        float speed = state == State.LISTENING ? 1.25f
            : state == State.THINKING ? 0.42f
            : state == State.SPEAKING ? 1.05f
            : 0.14f;
        float alpha = state == State.IDLE ? 76f
            : state == State.ERROR ? 85f
            : 155f + pulse * 80f;
        if (state == State.LISTENING) {
            alpha += audioLevel * 24f;
        } else if (state == State.SPEAKING) {
            alpha += audioLevel * 35f;
        }

        for (int layer = 0; layer < energyWavePaths.length; layer++) {
            Path wavePath = energyWavePaths[layer];
            wavePath.reset();
            float layerOffset = layer * 1.37f;
            float breathing = state == State.LISTENING
                ? (float) Math.sin(phase * 0.9f + layerOffset) * 2.4f
                : state == State.THINKING
                    ? (float) Math.sin(phase * 0.48f + layerOffset) * 1.3f
                    : state == State.SPEAKING
                        ? (float) Math.sin(phase + layerOffset) * 1.2f
                            + audioLevel * 1.3f
                        : 0f;
            for (int sample = 0; sample <= WAVE_SAMPLES; sample++) {
                float angle = -((float) Math.PI / 2f)
                    + TWO_PI * sample / WAVE_SAMPLES;
                float carrier = (float) (
                    Math.sin(angle * (layer + 3f) - phase * speed + layerOffset)
                        * 0.58f
                        + Math.sin(angle * (layer * 2f + 5f)
                            + phase * speed * 0.73f - layerOffset) * 0.29f
                        + Math.sin(angle * 11f - phase * speed * 1.61f
                            + layerOffset * 0.63f) * 0.13f
                );
                float radius = WAVE_RADII[layer] + breathing
                    + carrier * amplitude * (0.72f + layer * 0.11f);
                float rotatedAngle = angle + phase * speed * 0.025f;
                float x = CENTER + (float) Math.cos(rotatedAngle) * radius;
                float y = CENTER + (float) Math.sin(rotatedAngle) * radius * 0.84f;
                if (sample == 0) {
                    wavePath.moveTo(x, y);
                } else {
                    wavePath.lineTo(x, y);
                }
            }
            wavePath.close();
            ringPaint.setStrokeWidth(layer == 1 ? 1.45f : 0.9f);
            ringPaint.setAlpha((int) Math.min(
                255f,
                alpha * (layer == 0 ? 0.62f : 1f)
            ));
            canvas.drawPath(wavePath, ringPaint);
        }

        drawRadialEnergyTraces(canvas, amplitude, speed, active);
        ringPaint.setShader(waveGradient);
    }

    private void drawRadialEnergyTraces(
            Canvas canvas,
            float amplitude,
            float speed,
            boolean active) {
        radialTracePath.reset();
        float phaseMotion = phase * speed;
        for (int index = 0; index < RADIAL_TRACE_COUNT; index++) {
            float normalized = (float) index / RADIAL_TRACE_COUNT;
            float angle = TWO_PI * (
                normalized
                    + 0.006f * (float) Math.sin(index * 1.37f + phaseMotion)
                    + 0.003f * (float) Math.sin(index * 0.43f - phaseMotion * 0.6f)
            );
            float energy = 0.5f + 0.5f * (float) (
                Math.sin(index * 0.73f - phaseMotion * 1.8f)
                    * 0.68f
                    + Math.sin(index * 1.91f + phaseMotion * 0.9f)
                        * 0.32f
            );
            if (energy < 0.19f) {
                continue;
            }
            float innerRadius = 80f + energy * 7f;
            float outerRadius = innerRadius + 1f + energy * (5f + amplitude);
            float innerX = CENTER + (float) Math.cos(angle) * innerRadius;
            float innerY = CENTER + (float) Math.sin(angle) * innerRadius * 0.84f;
            float outerX = CENTER + (float) Math.cos(angle) * outerRadius;
            float outerY = CENTER + (float) Math.sin(angle) * outerRadius * 0.84f;
            radialTracePath.moveTo(innerX, innerY);
            radialTracePath.lineTo(outerX, outerY);
        }
        ringPaint.setStrokeWidth(0.75f);
        ringPaint.setAlpha(active ? 128 : 43);
        canvas.drawPath(radialTracePath, ringPaint);
    }

    private void drawSignalTrace(Canvas canvas, int accent, float pulse) {
        float response = state == State.LISTENING || state == State.SPEAKING
            ? audioLevel
            : 0f;
        float energy = state == State.LISTENING ? 0.25f + response * 0.75f
            : state == State.SPEAKING ? 0.12f + response * 0.76f + pulse * 0.2f
            : state == State.THINKING ? 0.22f + pulse * 0.26f
            : state == State.ERROR ? 0.1f
            : 0.035f;
        float motion = state == State.IDLE || state == State.ERROR
            ? 0f
            : phase;
        signalPath.reset();
        for (int index = 0; index <= 12; index++) {
            float x = 81f + index * 6.5f;
            float envelope = (float) Math.sin(Math.PI * index / 12f);
            float carrier = (float) (
                Math.sin(index * 1.31f - motion * 2.2f) * 0.68f
                    + Math.sin(index * 0.57f + motion) * 0.32f
            );
            float y = CENTER + carrier * envelope * (7f + energy * 28f);
            if (index == 0) {
                signalPath.moveTo(x, y);
            } else {
                signalPath.lineTo(x, y);
            }
        }
        barPaint.setAlpha(state == State.IDLE ? 65
            : state == State.ERROR ? 72
            : 160 + (int) (95f * Math.min(1f, energy)));
        barPaint.setStrokeWidth(state == State.IDLE ? 1.4f : 2f);
        canvas.drawPath(signalPath, barPaint);
    }

    private void drawEnergyCore(Canvas canvas, int accent, float pulse) {
        float centerGlow = state == State.IDLE ? 4f
            : state == State.THINKING ? 6f + pulse * 3f
            : state == State.SPEAKING ? 5f + audioLevel * 5f + pulse * 2f
            : state == State.LISTENING ? 5f + audioLevel * 4f
            : 3f;
        corePaint.setStyle(Paint.Style.FILL);
        corePaint.setShader(centerGlowGradient);
        corePaint.setAlpha(state == State.IDLE ? 110 : state == State.ERROR ? 100 : 225);
        canvas.drawCircle(CENTER, CENTER, centerGlow, corePaint);
        corePaint.setShader(null);
        corePaint.setColor(accent);
        corePaint.setAlpha(state == State.IDLE ? 115 : 240);
        float nodeSize = state == State.THINKING ? 2.2f + pulse * 1.5f
            : state == State.SPEAKING ? 2.2f + audioLevel * 1.2f
            : 2.5f;
        canvas.drawCircle(CENTER, CENTER, nodeSize, corePaint);
    }

    private void drawParticles(Canvas canvas, int accent, float pulse) {
        barPaint.setColor(accent);
        barPaint.setStrokeWidth(1.5f);
        for (int index = 0; index < 12; index++) {
            float x = 38f + (index % 6) * 32.5f;
            float y = index < 6 ? 65f : 175f;
            float drift = (float) Math.sin(phase + index * 0.9f) * 2.5f;
            barPaint.setAlpha(state == State.IDLE ? 28
                : 55 + (int) (85f * pulse));
            canvas.drawLine(x, y + drift, x + (index % 2 == 0 ? 7f : -7f),
                y + drift, barPaint);
        }
    }
}
