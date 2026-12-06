package com.sbancuz.offscreen.api.animation;

/**
 * Explicit motion area, supporting monitors with negative desktop coordinates.
 *
 * @param x left edge
 * @param y top edge
 * @param width positive width
 * @param height positive height
 */
public record MotionBounds(double x, double y, double width, double height) {
    /**
     * Validates a finite nonempty motion area.
     *
     * @param x left edge
     * @param y top edge
     * @param width positive width
     * @param height positive height
     */
    public MotionBounds {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)
                || width <= 0 || height <= 0)
            throw new IllegalArgumentException("Motion bounds must be finite and nonempty");
    }
}
