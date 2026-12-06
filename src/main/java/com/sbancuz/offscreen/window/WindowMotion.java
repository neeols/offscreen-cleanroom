package com.sbancuz.offscreen.window;

import com.sbancuz.offscreen.api.animation.*;
import com.sbancuz.offscreen.api.client.FrameImage;

/** Per-native-window animation binding and frozen exit ownership. No global mutable trajectory exists. */
final class WindowMotion implements AnimationTarget, AutoCloseable {
    /** Exact native owner. */
    private final Window window;
    /** Common timeline player, also used by widgets and custom elements. */
    final Animator animator;
    /** Pending geometry, committed together after each sample. */
    private double x, y, width, height;
    /** Whether position or size changed in the current sample. */
    private boolean positionDirty, sizeDirty;
    /** Independent visual channels, preserving user-configured base window opacity. */
    double opacity = 1, red = 255, green = 255, blue = 255, effectProgress;
    /** Optional exit declaration; null preserves immediate legacy closure. */
    Timeline exit;
    /** Frozen closing frame; input/server interaction has already ended. */
    FrameImage frozen;
    /** Exit lifecycle flag. */
    boolean closing;
    /**
     * Binds independent animation values to one native window.
     *
     * @param window exact native owner
     */
    WindowMotion(Window window) {
        this.window = window;
        animator = new Animator(this);
    }

    /**
     * Returns true while native resources still exist.
     *
     * @return true while native resources still exist
     */
    @Override
    public boolean alive() {
        return window.isOpen();
    }

    /**
     * Checks whether this target can animate the requested property.
     *
     * @param channel property
     * @return false for element-only affine transforms; native OS borders cannot rotate
     */
    @Override
    public boolean supports(Channel channel) {
        return channel != Channel.ROTATION && channel != Channel.SCALE_X && channel != Channel.SCALE_Y;
    }

    /**
     * Reads a named animation property.
     *
     * @param channel named property
     * @return current pending/native value
     */
    @Override
    public double read(Channel channel) {
        var bounds = window.desktopBounds();
        return switch (channel) {
            case X -> positionDirty ? x : bounds.x();
            case Y -> positionDirty ? y : bounds.y();
            case WIDTH -> sizeDirty ? width : bounds.width();
            case HEIGHT -> sizeDirty ? height : bounds.height();
            case OPACITY -> opacity;
            case RED -> red;
            case GREEN -> green;
            case BLUE -> blue;
            case EFFECT_PROGRESS -> effectProgress;
            case ROTATION, SCALE_X, SCALE_Y ->
                throw new IllegalArgumentException("Use an AnimatedElement for affine transforms");
        };
    }

    /**
     * Writes a finite value to a named animation property.
     *
     * @param channel property
     * @param value finite sample
     */
    @Override
    public void write(Channel channel, double value) {
        if (!Double.isFinite(value))
            throw new IllegalArgumentException("Animation value is non-finite");
        switch (channel) {
            case X, Y -> {
                if (!positionDirty) {
                    var b = window.desktopBounds();
                    x = b.x();
                    y = b.y();
                }
                positionDirty = true;
                if (channel == Channel.X)
                    x = value;
                else
                    y = value;
            }
            case WIDTH, HEIGHT -> {
                if (!sizeDirty) {
                    var b = window.desktopBounds();
                    width = b.width();
                    height = b.height();
                }
                sizeDirty = true;
                if (channel == Channel.WIDTH)
                    width = Math.max(1, value);
                else
                    height = Math.max(1, value);
            }
            case OPACITY -> opacity = Math.max(0, Math.min(1, value));
            case RED -> red = Math.max(0, Math.min(255, value));
            case GREEN -> green = Math.max(0, Math.min(255, value));
            case BLUE -> blue = Math.max(0, Math.min(255, value));
            case EFFECT_PROGRESS -> effectProgress = Math.max(0, Math.min(1, value));
            case ROTATION, SCALE_X, SCALE_Y ->
                throw new IllegalArgumentException("Use an AnimatedElement for affine transforms");
        }
    }

    /** Flushes paired geometry and the effective whole-window opacity once per sample. */
    @Override
    public void commit() {
        if (!window.isOpen())
            return;
        if (positionDirty) {
            positionDirty = false;
            if (!window.position((int) Math.round(x), (int) Math.round(y)))
                throw new IllegalStateException(Window.sdlError());
        }
        if (sizeDirty) {
            sizeDirty = false;
            window.resize((int) Math.min(Integer.MAX_VALUE, Math.round(width)),
                    (int) Math.min(Integer.MAX_VALUE, Math.round(height)));
        }
        if (!window.animationOpacity((float) opacity))
            throw new IllegalStateException(Window.sdlError());
    }

    /**
     * Releases interaction immediately, retaining only the captured visual until the configured exit finishes.
     *
     * @return true if closure is already animated or was just started
     */
    boolean beginExit() {
        if (closing)
            return true;
        if (exit == null || !window.hasFrame())
            return false;
        frozen = window.snapshot();
        closing = true;
        animator.close();
        if (!window.isOpen())
            return true;
        // A separate finite exit player cannot be cancelled by an old action-animation receipt.
        Animator closingPlayer = new Animator(this);
        window.exitPlayer(closingPlayer);
        closingPlayer.play("exit", exit).whenFinished(result -> window.destroy());
        return true;
    }

    /** Cancels normal tracks and releases a frozen visual; native resources are closed by Window. */
    @Override
    public void close() {
        animator.close();
        if (frozen != null) {
            frozen.close();
            frozen = null;
        }
    }
}
