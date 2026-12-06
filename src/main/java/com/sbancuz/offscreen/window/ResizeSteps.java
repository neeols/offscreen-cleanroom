package com.sbancuz.offscreen.window;

import java.util.Arrays;

/**
 * Fixed GUI dimensions and allowed integer scales.
 *
 * @param width content width in GUI units
 * @param height content height in GUI units
 * @param scales allowed scale factors
 */
record ResizeSteps(int width, int height, int[] scales) {
    /**
     * Validates the dimensions and copies the caller’s scale array.
     *
     * @param width content width in GUI units
     * @param height content height in GUI units
     * @param scales allowed scale factors
     */
    ResizeSteps {
        scales = Arrays.stream(scales).sorted().distinct().toArray();
        if (width <= 0 || height <= 0 || scales.length == 0 || scales[0] < 1 || scales[scales.length - 1] > 16
                || width > (Integer.MAX_VALUE / 2) / scales[scales.length - 1]
                || height > (Integer.MAX_VALUE / 2) / scales[scales.length - 1])
            throw new IllegalArgumentException("Resize steps require positive GUI dimensions and scales from 1 to 16");
    }

    /**
     * Selects the nearest allowed scale, rounding up at a midpoint.
     *
     * @param requestedScale scale implied by the drag
     * @return an allowed scale factor
     */
    int nearest(double requestedScale) {
        for (int i = 1; i < scales.length; i++) {
            if (requestedScale < (scales[i - 1] + scales[i]) / 2.0)
                return scales[i - 1];
        }
        return scales[scales.length - 1];
    }
}
