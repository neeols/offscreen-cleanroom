package com.sbancuz.offscreen.api.animation;

/** Numeric binding to existing UI/window state; no second widget or window model is created. */
public interface AnimationTarget {
    /**
     * Returns true while this exact target may still be animated.
     *
     * @return true while this exact target may still be animated
     */
    boolean alive();

    /**
     * Reads a named animation property.
     *
     * @param channel named property
     * @return current value in the target's coordinate system
     */
    double read(Channel channel);

    /**
     * Writes a finite value to a named animation property.
     *
     * @param channel property to update
     * @param value finite sampled value; built-in targets clamp constrained properties
     */
    void write(Channel channel, double value);

    /**
     * Checks whether this target can animate the requested property.
     *
     * @param channel property to inspect
     * @return whether this binding implements that property
     */
    default boolean supports(Channel channel) {
        return true;
    }

    /** Flushes a frame's accumulated properties; native bindings combine x/y and width/height changes. */
    default void commit() {}
}
