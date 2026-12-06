package com.sbancuz.offscreen.window;

/** Client-thread frame scheduling independent of native drawing resources. */
final class FrameLimiter {
    /** Selected cap; zero permits every render opportunity. */
    private int fps = -1;
    /** Minimum interval rounded up to the next nanosecond. */
    private long intervalNanos;
    /** Next deadline in the caller's monotonic clock domain. */
    private long nextFrameNanos;
    /** Whether a capped frame has established a deadline. */
    private boolean scheduled;

    /**
     * Creates a frame budget with an immediately available first frame.
     *
     * @param fps zero for unlimited, otherwise a positive FPS cap
     */
    FrameLimiter(int fps) {
        setFps(fps);
    }

    /**
     * Resets the deadline only when the selected cap changes.
     *
     * @param fps zero for unlimited, otherwise a positive FPS cap
     * @throws IllegalArgumentException if the cap is negative
     */
    void setFps(int fps) {
        if (fps < 0)
            throw new IllegalArgumentException("FPS limit must be nonnegative");
        if (this.fps == fps)
            return;
        this.fps = fps;
        intervalNanos = fps == 0 ? 0 : (1_000_000_000L + fps - 1L) / fps;
        scheduled = false;
    }

    /**
     * Claims a frame without accumulating missed frames when drawing falls behind.
     *
     * @param now current monotonic time in nanoseconds
     * @return true when drawing is permitted
     */
    boolean isTimeToRender(long now) {
        if (fps == 0)
            return true;
        // Subtraction also handles a deadline that wraps past Long.MAX_VALUE.
        if (scheduled && now - nextFrameNanos < 0)
            return false;
        nextFrameNanos = now + intervalNanos;
        scheduled = true;
        return true;
    }
}
