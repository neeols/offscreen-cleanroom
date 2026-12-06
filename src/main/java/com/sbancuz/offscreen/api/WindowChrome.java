package com.sbancuz.offscreen.api;

/**
 * Immutable opt-in custom title bar. Ordinary opens keep the operating system's title bar. Create a window with these
 * options to enable per-pixel transparency; applying them later to an ordinary opaque window supports opaque custom
 * bars only. All button combinations are independent. Hiding Close does not block OS shortcuts or the public close API.
 *
 * @param visible whether to draw the custom title bar; false creates a borderless window
 *
 * @param background packed ARGB background tint
 *
 * @param foreground packed RGB title color; controls choose contrasting ink automatically
 *
 * @param minimize whether to show Minimize
 *
 * @param middle whether to show Maximize/Restore or Fullscreen/Restore
 *
 * @param close whether to show Close
 *
 * @param resizable whether native edge dragging may resize the window
 *
 * @param fullscreen whether the middle button toggles true fullscreen instead of maximizing
 *
 * @param opacity independent opacity of the entire custom bar, from zero to one
 */
public record WindowChrome(boolean visible, int background, int foreground, boolean minimize, boolean middle,
        boolean close, boolean resizable, boolean fullscreen, float opacity) {
    /**
     * Validates custom chrome before any native state is changed.
     *
     * @param visible draw a title bar
     *
     * @param background ARGB background tint
     *
     * @param foreground RGB title color; control ink is automatic
     *
     * @param minimize show Minimize
     *
     * @param middle show middle control
     *
     * @param close show Close
     *
     * @param resizable allow native edge resizing
     *
     * @param fullscreen middle control selects fullscreen rather than maximize
     *
     * @param opacity bar opacity, inclusive zero to one
     * @throws IllegalArgumentException if opacity is non-finite or outside zero to one
     */
    public WindowChrome {
        if (!Float.isFinite(opacity) || opacity < 0 || opacity > 1)
            throw new IllegalArgumentException("Title bar opacity must be finite and between 0 and 1");
    }

    /**
     * Chooses whichever of pure black and pure white has greater WCAG contrast against a tint. Alpha does not reveal
     * the desktop's unknown background; the configured RGB tint is used.
     *
     * @param background packed background RGB or ARGB
     * @return 0x000000 for light tints, 0xFFFFFF for dark tints
     */
    public static int contrastingColor(int background) {
        double[] components = {((background >>> 16) & 255) / 255d, ((background >>> 8) & 255) / 255d,
                (background & 255) / 255d};
        for (int i = 0; i < 3; i++)
            components[i] = components[i] <= 0.04045
                    ? components[i] / 12.92
                    : Math.pow((components[i] + 0.055) / 1.055, 2.4);
        double luminance = components[0] * 0.2126 + components[1] * 0.7152 + components[2] * 0.0722;
        return (luminance + 0.05) / 0.05 >= 1.05 / (luminance + 0.05) ? 0x000000 : 0xFFFFFF;
    }

    /**
     * Returns opaque custom bar with all three controls and normal resizing.
     *
     *
     * @return opaque custom bar with all three controls and normal resizing
     */
    public static WindowChrome defaults() {
        return new WindowChrome(true, 0xFF253441, 0xFFFFFF, true, true, true, true, false, 1);
    }

    /**
     * Updates the immutable caption settings.
     *
     *
     * @param value show the bar; false hides all its controls
     * @return a new configuration
     */
    public WindowChrome titleBar(boolean value) {
        return new WindowChrome(value, background, foreground, minimize, middle, close, resizable, fullscreen, opacity);
    }

    /**
     * Updates the immutable caption settings.
     *
     *
     * @param argb background ARGB tint
     * @param rgb text/control RGB
     * @return a new configuration
     */
    public WindowChrome colors(int argb, int rgb) {
        return new WindowChrome(visible, argb, rgb, minimize, middle, close, resizable, fullscreen, opacity);
    }

    /**
     * Updates the immutable caption settings.
     *
     *
     * @param minimize show Minimize
     * @param middle show Maximize/Fullscreen
     * @param close show Close
     * @return a new configuration
     */
    public WindowChrome buttons(boolean minimize, boolean middle, boolean close) {
        return new WindowChrome(visible, background, foreground, minimize, middle, close, resizable, fullscreen,
                opacity);
    }

    /**
     * Updates the immutable caption settings.
     *
     *
     * @param value allow edge resizing
     * @return a new configuration
     */
    public WindowChrome resizable(boolean value) {
        return new WindowChrome(visible, background, foreground, minimize, middle, close, value, fullscreen, opacity);
    }

    /**
     * Updates the immutable caption settings.
     *
     *
     * @param value choose fullscreen instead of maximize for the middle control
     * @return a new configuration
     */
    public WindowChrome fullscreenButton(boolean value) {
        return new WindowChrome(visible, background, foreground, minimize, middle, close, resizable, value, opacity);
    }

    /**
     * Updates the immutable caption settings.
     *
     *
     * @param value independent opacity of the whole bar, including its controls
     * @return a new configuration
     */
    public WindowChrome opacity(float value) {
        return new WindowChrome(visible, background, foreground, minimize, middle, close, resizable, fullscreen, value);
    }
}
