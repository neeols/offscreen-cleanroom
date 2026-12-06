package com.sbancuz.offscreen.window.input;

/**
 * Reusable, consumable input gathered for one hosted render frame.
 *
 * <p>
 * This is not an immutable event log. The default dispatcher clears consumed button, wheel, key, and text fields.
 * Wrappers can handle a callback without forwarding it to the underlying screen.
 *
 * <p>
 * Key objects are preallocated and overwritten on later frames. Consumers must copy values they need to keep and must
 * not retain this frame as a snapshot.
 */
public class FrameEvent {

    /** Shared empty sentinel for scoped actions without input; do not mutate or dispatch it. */
    public static final FrameEvent EMPTY = new FrameEvent();

    /** Maximum number of key transitions that fit in one frame aggregate. */
    private static final int RING_CAPACITY = 256;

    /** Latest GUI-space pointer X; -1 before any pointer position is known. */
    public int mouseX = -1;
    /** Latest GUI-space pointer Y from the top; -1 before any position is known. */
    public int mouseY = -1;

    /** Most recent queued press's GUI button index, or -1 when absent/consumed. */
    public int pressButton = -1;
    /** Most recent queued release's GUI button index, or -1 when absent/consumed. */
    public int releaseButton = -1;
    /** Press location, independent of later motion; MIN_VALUE lets legacy producers use the latest pointer. */
    public int pressX = Integer.MIN_VALUE, pressY = Integer.MIN_VALUE;
    /** Release location, independent of later motion; MIN_VALUE preserves legacy producer behavior. */
    public int releaseX = Integer.MIN_VALUE, releaseY = Integer.MIN_VALUE;

    /**
     * Returns the press X coordinate.
     *
     * @return event-local X, or the latest pointer for legacy producers
     */
    public int pressedX() {
        return pressX == Integer.MIN_VALUE ? mouseX : pressX;
    }

    /**
     * Returns the press Y coordinate.
     *
     * @return event-local Y, or the latest pointer for legacy producers
     */
    public int pressedY() {
        return pressY == Integer.MIN_VALUE ? mouseY : pressY;
    }

    /**
     * Returns the release X coordinate.
     *
     * @return event-local X, or the latest pointer for legacy producers
     */
    public int releasedX() {
        return releaseX == Integer.MIN_VALUE ? mouseX : releaseX;
    }

    /**
     * Returns the release Y coordinate.
     *
     * @return event-local Y, or the latest pointer for legacy producers
     */
    public int releasedY() {
        return releaseY == Integer.MIN_VALUE ? mouseY : releaseY;
    }

    /** Accumulated vertical wheel delta; zero when absent/consumed. */
    public float wheelDelta;
    /** Sticky close request for this window; closing ends use of the buffer. */
    public boolean closeRequested;

    /** Reused key slots; only indices below keyCount contain current frame events. */
    public final KeyEvent[] keys = new KeyEvent[RING_CAPACITY];
    /** Number of valid pending key entries; zero after default dispatch consumes them. */
    public int keyCount;

    /** Decoded Unicode text awaiting dispatch, cleared when consumed. */
    public final StringBuilder text = new StringBuilder();

    /** Creates empty input state and allocates key objects once rather than per frame. */
    public FrameEvent() {
        for (int i = 0; i < keys.length; i++)
            keys[i] = new KeyEvent(0, (char) 0, false, 0, 0, 0);
    }

    /**
     * Tests whether a press remains available to a wrapper or screen.
     *
     * @return true when the press sentinel is not -1
     */
    public boolean isButtonPressed() {
        return pressButton != -1;
    }

    /** Consumes this frame's press without changing the native held-button state. */
    public void clearButtonPressed() {
        pressButton = -1;
    }

    /**
     * Tests whether a release remains available to a wrapper or screen.
     *
     * @return true when the release sentinel is not -1
     */
    public boolean isButtonReleased() {
        return releaseButton != -1;
    }

    /** Consumes this frame's release without changing the native held-button state. */
    public void clearButtonReleased() {
        releaseButton = -1;
    }
}
