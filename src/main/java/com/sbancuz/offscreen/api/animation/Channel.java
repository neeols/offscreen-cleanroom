package com.sbancuz.offscreen.api.animation;

/** Named numeric properties shared by native-window and widget animation targets. */
public enum Channel {
    /** Horizontal position: desktop coordinates for windows, parent-relative GUI units for widgets. */
    X,
    /** Vertical position in the target's coordinate system. */
    Y,
    /** Logical window width or widget width in GUI units. */
    WIDTH,
    /** Logical window height or widget height in GUI units. */
    HEIGHT,
    /** Animation opacity multiplier, clamped to zero through one by built-in targets. */
    OPACITY,
    /** Red tint component, zero through 255. */
    RED,
    /** Green tint component, zero through 255. */
    GREEN,
    /** Blue tint component, zero through 255. */
    BLUE,
    /** Generic progress for addon-authored effects; it has no built-in visual behavior. */
    EFFECT_PROGRESS,
    /** Per-element rotation in degrees; supplied by render-layer targets. */
    ROTATION,
    /** Per-element horizontal visual scale; supplied by render-layer targets. */
    SCALE_X,
    /** Per-element vertical visual scale; supplied by render-layer targets. */
    SCALE_Y
}
