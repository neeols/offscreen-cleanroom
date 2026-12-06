package com.sbancuz.offscreen.api.animation;

import java.util.*;
import java.util.function.*;

/** Composable movement, size, color and opacity declarations; no Minecraft classes or native dependencies. */
public final class Motions {
    /** Static declarations only. */
    private Motions() {}

    /**
     * Declares paired horizontal and vertical movement.
     *
     * @param x destination x
     * @param y destination y
     * @param seconds duration
     * @param curve easing
     * @return parallel x/y movement
     */
    public static Timeline moveTo(double x, double y, double seconds, DoubleUnaryOperator curve) {
        return Timeline.parallel(Timeline.to(Channel.X, x, seconds, curve), Timeline.to(Channel.Y, y, seconds, curve));
    }

    /**
     * Declares paired width and height animation.
     *
     * @param width destination width
     * @param height destination height
     * @param seconds duration
     * @param curve easing
     * @return parallel size tween
     */
    public static Timeline resizeTo(double width, double height, double seconds, DoubleUnaryOperator curve) {
        return Timeline.parallel(Timeline.to(Channel.WIDTH, width, seconds, curve),
                Timeline.to(Channel.HEIGHT, height, seconds, curve));
    }

    /**
     * Declares opacity animation.
     *
     * @param opacity destination multiplier
     * @param seconds duration
     * @param curve easing
     * @return opacity track
     */
    public static Timeline fadeTo(double opacity, double seconds, DoubleUnaryOperator curve) {
        return Timeline.to(Channel.OPACITY, opacity, seconds, curve);
    }

    /**
     * Declares RGB tint animation.
     *
     * @param argb destination color; RGB components tint existing pixels
     * @param seconds duration
     * @param curve easing
     * @return parallel RGB tint tracks
     */
    public static Timeline colorTo(int argb, double seconds, DoubleUnaryOperator curve) {
        return Timeline.parallel(Timeline.to(Channel.RED, (argb >>> 16) & 255, seconds, curve),
                Timeline.to(Channel.GREEN, (argb >>> 8) & 255, seconds, curve),
                Timeline.to(Channel.BLUE, argb & 255, seconds, curve));
    }

    /**
     * Declares a sinusoidal property animation.
     *
     * @param channel property
     * @param center center value
     * @param amplitude oscillation amplitude
     * @param hertz cycles per second
     * @param seconds duration
     * @return sinusoidal property track
     */
    public static Timeline oscillate(Channel channel, double center, double amplitude, double hertz, double seconds) {
        if (!Double.isFinite(center) || !Double.isFinite(amplitude) || !Double.isFinite(hertz))
            throw new IllegalArgumentException("Oscillation parameters must be finite");
        return Timeline.sample(seconds, Set.of(channel),
                c -> c.value(channel, center + amplitude * Math.sin(c.seconds() * hertz * 2 * Math.PI)));
    }

    /**
     * Moves within bounds, reflecting at each edge and accounting for changes in the target's size.
     *
     * @param bounds movement area
     * @param velocityX horizontal units per second
     * @param velocityY vertical units per second
     * @param seconds duration
     * @return bounded procedural motion
     */
    public static Timeline bounce(MotionBounds bounds, double velocityX, double velocityY, double seconds) {
        if (!Double.isFinite(velocityX) || !Double.isFinite(velocityY))
            throw new IllegalArgumentException("Velocity must be finite");
        return procedural(seconds, Set.of(Channel.X, Channel.Y), (start, c) -> {
            c.value(Channel.X, reflect(start[Channel.X.ordinal()] - bounds.x() + velocityX * c.seconds(),
                    Math.max(0, bounds.width() - c.value(Channel.WIDTH))) + bounds.x());
            c.value(Channel.Y, reflect(start[Channel.Y.ordinal()] - bounds.y() + velocityY * c.seconds(),
                    Math.max(0, bounds.height() - c.value(Channel.HEIGHT))) + bounds.y());
        });
    }

    /**
     * Reflects a position repeatedly across a bounded interval.
     *
     * @param displacement unbounded displacement
     * @param span usable interval
     * @return mirrored position
     */
    private static double reflect(double displacement, double span) {
        if (span <= 0)
            return 0;
        double wrapped = ((displacement % (span * 2)) + span * 2) % (span * 2);
        return wrapped <= span ? wrapped : span * 2 - wrapped;
    }

    /**
     * Declares a sinusoidal trajectory.
     *
     * @param horizontalSpeed units per second
     * @param amplitude vertical amplitude
     * @param hertz cycles per second
     * @param seconds duration
     * @return motion relative to this clip's captured position
     */
    public static Timeline sine(double horizontalSpeed, double amplitude, double hertz, double seconds) {
        if (!Double.isFinite(horizontalSpeed) || !Double.isFinite(amplitude) || !Double.isFinite(hertz))
            throw new IllegalArgumentException("Sine parameters must be finite");
        return procedural(seconds, Set.of(Channel.X, Channel.Y), (start, c) -> {
            c.value(Channel.X, start[Channel.X.ordinal()] + horizontalSpeed * c.seconds());
            c.value(Channel.Y, start[Channel.Y.ordinal()] + amplitude * Math.sin(c.seconds() * hertz * 2 * Math.PI));
        });
    }

    /**
     * Captures a separate start-value array for every play, even when the declaration is shared.
     *
     * @param seconds duration
     * @param channels writable properties
     * @param sample callback receiving captured values
     * @return reusable procedural clip
     */
    private static Timeline procedural(double seconds, Set<Channel> channels,
            BiConsumer<double[], Animator.Context> sample) {
        return Timeline.captured(seconds, channels, sample);
    }

    /**
     * Visits a seeded sequence of positions, updates the RGB tint and calls an action at each stop.
     *
     * @param count number of spots, one to 1024
     * @param interval seconds between spots
     * @param bounds movement area
     * @param seed reproducible random seed
     * @param onSpot borrowed action after position/color updates
     * @return reusable finite sequence
     */
    public static Timeline randomSpots(int count, double interval, MotionBounds bounds, long seed,
            Consumer<Animator.Context> onSpot) {
        if (count < 1 || count > 1024)
            throw new IllegalArgumentException("Spot count must be 1..1024");
        Random random = new Random(seed);
        List<Timeline> clips = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double x = random.nextDouble(), y = random.nextDouble();
            int rgb = random.nextInt(0x1000000);
            clips.add(Timeline.call(c -> {
                c.value(Channel.X, bounds.x() + x * Math.max(0, bounds.width() - c.value(Channel.WIDTH)));
                c.value(Channel.Y, bounds.y() + y * Math.max(0, bounds.height() - c.value(Channel.HEIGHT)));
                c.value(Channel.RED, (rgb >>> 16) & 255);
                c.value(Channel.GREEN, (rgb >>> 8) & 255);
                c.value(Channel.BLUE, rgb & 255);
                c.flush();
                onSpot.accept(c);
            }));
            clips.add(Timeline.waitFor(interval));
        }
        return Timeline.sequence(clips.toArray(Timeline[]::new))
                .claims(Set.of(Channel.X, Channel.Y, Channel.RED, Channel.GREEN, Channel.BLUE));
    }
}
