package com.limelight.binding.input.virtual_controller.keyboard;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/**
 * Analog stick that continuously emits relative mouse deltas proportional to stick deflection,
 * allowing camera control in PC games without gamepad support.
 */
public class KeyBoardMouseStickButton extends KeyAnalogStick {
    public static final float DEFAULT_DEADZONE = 0.12f;
    public static final float DEFAULT_SENSITIVITY = 18.0f;
    private static final long TICK_INTERVAL_MS = 16L; // ~60 Hz

    private final Handler tickHandler = new Handler(Looper.getMainLooper());
    private float deadzone = DEFAULT_DEADZONE;
    private float sensitivity = DEFAULT_SENSITIVITY;
    private boolean invertY = false;

    private float currentX = 0f;
    private float currentY = 0f;
    private boolean ticking = false;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            int[] delta = computeDelta(currentX, currentY, deadzone, sensitivity, invertY);
            if (delta[0] != 0 || delta[1] != 0) {
                virtualController.sendMouseMove(delta[0], delta[1]);
                tickHandler.postDelayed(this, TICK_INTERVAL_MS);
            } else {
                ticking = false;
            }
        }
    };

    public KeyBoardMouseStickButton(KeyBoardController controller, String elementId, Context context) {
        super(controller, context, elementId);
        addAnalogStickListener(new AnalogStickListener() {
            @Override
            public void onMovement(float x, float y) {
                currentX = x;
                currentY = y;
                int[] delta = computeDelta(currentX, currentY, deadzone, sensitivity, invertY);
                if (delta[0] != 0 || delta[1] != 0) {
                    if (!ticking) {
                        ticking = true;
                        virtualController.sendMouseMove(delta[0], delta[1]);
                        tickHandler.postDelayed(tickRunnable, TICK_INTERVAL_MS);
                    }
                } else {
                    stopTicking();
                }
            }

            @Override
            public void onClick() {
                // No-op
            }

            @Override
            public void onDoubleClick() {
                // No-op
            }

            @Override
            public void onRevoke() {
                currentX = 0f;
                currentY = 0f;
                stopTicking();
            }
        });
    }

    public void setSensitivity(float sensitivity) {
        this.sensitivity = Math.max(2f, Math.min(80f, sensitivity));
    }

    public float getSensitivity() {
        return sensitivity;
    }

    public void setInvertY(boolean invertY) {
        this.invertY = invertY;
    }

    public boolean isInvertY() {
        return invertY;
    }

    public void setDeadzone(float deadzone) {
        this.deadzone = Math.max(0.02f, Math.min(0.45f, deadzone));
    }

    private void stopTicking() {
        ticking = false;
        tickHandler.removeCallbacks(tickRunnable);
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) {
            currentX = 0f;
            currentY = 0f;
            stopTicking();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        currentX = 0f;
        currentY = 0f;
        stopTicking();
        super.onDetachedFromWindow();
    }

    /**
     * Converts normalized stick deflection (-1..1) to relative integer mouse deltas.
     */
    static int[] computeDelta(float stickX, float stickY, float deadzone, float sensitivity, boolean invertY) {
        float mag = (float) Math.hypot(stickX, stickY);
        if (mag <= deadzone || mag == 0f) {
            return new int[]{0, 0};
        }
        float clampedMag = Math.min(1f, mag);
        float rescaled = (clampedMag - deadzone) / (1f - deadzone);
        // Mild quadratic curve for fine aiming near center and faster turns near edge
        float curved = rescaled * (0.45f + 0.55f * rescaled);
        float nx = stickX / mag;
        float ny = stickY / mag;

        // KeyAnalogStick reports +Y up; Windows mouse deltas use +Y down
        float ySign = invertY ? 1f : -1f;
        int dx = Math.round(nx * curved * sensitivity);
        int dy = Math.round(ny * curved * sensitivity * ySign);
        return new int[]{dx, dy};
    }
}
