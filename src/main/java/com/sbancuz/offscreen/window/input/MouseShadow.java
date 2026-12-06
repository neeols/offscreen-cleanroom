package com.sbancuz.offscreen.window.input;

/**
 * Temporary GUI-coordinate override used by the HEI mouse helper mixin.
 *
 * <p>
 * HEI's normal helper reads the main window. A hosted action instead publishes its pointer and drawable dimensions
 * here, then clears the active marker. This is client-thread global state with one slot, not a nested or thread-local
 * stack.
 */
public final class MouseShadow {

    /** Hosted pointer X in GUI units; negative means no active override. */
    private static int overrideX = -1;
    /** Hosted pointer Y in GUI units from the top. */
    private static int overrideY = -1;

    /** Published drawable width; meaningful only while an override is active. */
    private static int overridePixelWidth;
    /** Published drawable height; meaningful only while an override is active. */
    private static int overridePixelHeight;

    /** Static scoped state holder; no instances are needed. */
    private MouseShadow() {}

    /**
     * Publishes one hosted action's pointer and dimensions.
     *
     * @param guiX GUI pointer X; a negative X leaves the override inactive
     * @param guiY GUI pointer Y
     * @param pixelWidth drawable width, or a nonpositive sentinel when unavailable
     * @param pixelHeight drawable height, or a nonpositive sentinel when unavailable
     */
    public static void set(final int guiX, final int guiY, final int pixelWidth, final int pixelHeight) {
        overrideX = guiX;
        overrideY = guiY;
        overridePixelWidth = pixelWidth;
        overridePixelHeight = pixelHeight;
    }

    /** Deactivates the override without resetting the now-irrelevant cached dimensions. */
    public static void clear() {
        overrideX = -1;
        overrideY = -1;
    }

    /**
     * Tests the pointer-X sentinel used by the mixin.
     *
     * @return true when a nonnegative hosted X has been published
     */
    public static boolean isActive() {
        return overrideX >= 0;
    }

    /**
     * Reads the borrowed hosted pointer X.
     *
     * @return GUI X, or -1 after clearing
     */
    public static int getX() {
        return overrideX;
    }

    /**
     * Reads the borrowed hosted pointer Y.
     *
     * @return GUI Y, or -1 after clearing
     */
    public static int getY() {
        return overrideY;
    }

    /**
     * Reads the last published drawable width; check {@link #isActive()} first.
     *
     * @return width in pixels, possibly a nonpositive unavailable sentinel
     */
    public static int getPixelWidth() {
        return overridePixelWidth;
    }

    /**
     * Reads the last published drawable height; check {@link #isActive()} first.
     *
     * @return height in pixels, possibly a nonpositive unavailable sentinel
     */
    public static int getPixelHeight() {
        return overridePixelHeight;
    }
}
