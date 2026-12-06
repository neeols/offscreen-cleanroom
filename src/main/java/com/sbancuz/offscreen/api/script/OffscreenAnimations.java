package com.sbancuz.offscreen.api.script;

import java.util.*;
import java.util.function.DoubleUnaryOperator;

import com.sbancuz.offscreen.api.animation.*;

/** Shared animation declarations over the common timeline engine. */

public final class OffscreenAnimations {
    /** Static factories only. */
    private OffscreenAnimations() {}

    /**
     * Resolves a channel name to a validated property token.
     *
     * @param name exact Channel enum name, case insensitive
     * @return validated typed property token
     */

    public static Property property(String name) {
        return new Property(Channel.valueOf(name.toUpperCase(Locale.ROOT)));
    }

    /**
     * Selects a standard easing family and direction.
     *
     * @param family standard Easing enum name
     * @param direction in, out or inOut
     * @return validated standard curve
     */

    public static Curve ease(String family, String direction) {
        return new Curve(Easing.curve(family, direction));
    }

    /**
     * Accepts an arbitrary finite easing callback.
     *
     * @param function custom normalized easing callback
     * @return arbitrary user curve
     */

    public static Curve curve(EaseFunction function) {
        return new Curve(function::sample);
    }

    /**
     * Declares a property tween over real seconds.
     *
     * @param channel validated property
     * @param end destination
     * @param seconds duration
     * @param easing curve
     * @return shared-engine tween
     */

    public static Animation to(Property channel, double end, double seconds, Curve easing) {
        return new Animation(Timeline.to(channel.value, end, seconds, easing.value));
    }

    /**
     * Declares opacity animation.
     *
     * @param opacity destination
     * @param seconds duration
     * @param easing curve
     * @return opacity tween
     */

    public static Animation fade(double opacity, double seconds, Curve easing) {
        return new Animation(Motions.fadeTo(opacity, seconds, easing.value));
    }

    /**
     * Declares paired position animation.
     *
     * @param x destination x
     * @param y destination y
     * @param seconds duration
     * @param easing curve
     * @return x/y tween
     */

    public static Animation move(double x, double y, double seconds, Curve easing) {
        return new Animation(Motions.moveTo(x, y, seconds, easing.value));
    }

    /**
     * Declares paired size animation.
     *
     * @param width destination width
     * @param height destination height
     * @param seconds duration
     * @param easing curve
     * @return size tween
     */

    public static Animation size(double width, double height, double seconds, Curve easing) {
        return new Animation(Motions.resizeTo(width, height, seconds, easing.value));
    }

    /**
     * Declares RGB animation.
     *
     * @param rgb destination tint
     * @param seconds duration
     * @param easing curve
     * @return RGB tween
     */

    public static Animation color(int rgb, double seconds, Curve easing) {
        return new Animation(Motions.colorTo(rgb, seconds, easing.value));
    }

    /**
     * Declares an instantaneous property assignment.
     *
     * @param property channel
     * @param value explicit initial value
     * @return instantaneous assignment
     */

    public static Animation set(Property property, double value) {
        return new Animation(Timeline.set(property.value, value));
    }

    /**
     * Declares a real-time delay.
     *
     * @param seconds delay
     * @return clock-only declaration
     */

    public static Animation delay(double seconds) {
        return new Animation(Timeline.waitFor(seconds));
    }

    /**
     * Declares a once-per-play action.
     *
     * @param callback client action, once per play/iteration
     * @return instantaneous action
     */

    public static Animation call(FrameAction callback) {
        return new Animation(Timeline.call(c -> callback.run(new Frame(c))));
    }

    /**
     * Samples the declared clip using its local time.
     *
     * @param seconds duration
     * @param properties declared writable channels
     * @param callback borrowed procedural sampler
     * @return procedural clip
     */

    public static Animation sample(double seconds, Property[] properties, FrameAction callback) {
        Set<Channel> channels = EnumSet.noneOf(Channel.class);
        for (Property property : properties)
            channels.add(property.value);
        return new Animation(Timeline.sample(seconds, channels, c -> callback.run(new Frame(c))));
    }

    /**
     * Declares a sinusoidal property animation.
     *
     * @param property channel
     * @param center center
     * @param amplitude amplitude
     * @param hertz cycles per second
     * @param seconds duration
     * @return sine-valued track
     */

    public static Animation oscillate(Property property, double center, double amplitude, double hertz,
            double seconds) {
        return new Animation(Motions.oscillate(property.value, center, amplitude, hertz, seconds));
    }

    /**
     * Declares reflected movement within explicit bounds.
     *
     * @param x bounds x
     * @param y bounds y
     * @param width bounds width
     * @param height bounds height
     * @param vx x speed
     * @param vy y speed
     * @param seconds duration
     * @return movement that reflects at the bounds
     */

    public static Animation bounce(double x, double y, double width, double height, double vx, double vy,
            double seconds) {
        return new Animation(Motions.bounce(new MotionBounds(x, y, width, height), vx, vy, seconds));
    }

    /**
     * Declares a sinusoidal trajectory.
     *
     * @param vx horizontal speed
     * @param amplitude vertical amplitude
     * @param hertz frequency
     * @param seconds duration
     * @return sine trajectory
     */

    public static Animation sine(double vx, double amplitude, double hertz, double seconds) {
        return new Animation(Motions.sine(vx, amplitude, hertz, seconds));
    }

    /**
     * Declares seeded teleportation, colors and per-spot actions.
     *
     * @param count spot count
     * @param interval seconds between spots
     * @param x bounds x
     * @param y bounds y
     * @param width area width
     * @param height area height
     * @param seed deterministic seed
     * @param callback once-per-spot action
     * @return seeded movement/color sequence
     */

    public static Animation randomSpots(int count, double interval, double x, double y, double width, double height,
            long seed, FrameAction callback) {
        return new Animation(Motions.randomSpots(count, interval, new MotionBounds(x, y, width, height), seed,
                c -> callback.run(new Frame(c))));
    }
    /** Common typed channel token. */

    public static final class Property {
        /** Exact core enum. */
        final Channel value;
        /**
         * Retains a validated property token.
         *
         * @param value core token
         */
        private Property(Channel value) {
            this.value = value;
        }

        /**
         * Returns stable property name.
         *
         * @return stable property name
         */

        public String name() {
            return value.name();
        }
    }

    /** Standard or custom curve without a second easing catalog. */

    public static final class Curve {
        /** Exact core function. */
        final DoubleUnaryOperator value;
        /**
         * Retains a normalized easing callback.
         *
         * @param value curve
         */
        private Curve(DoubleUnaryOperator value) {
            this.value = Objects.requireNonNull(value);
        }
    }

    /** Immutable reusable timeline wrapper. */

    public static final class Animation {
        /** Exact common declaration. */
        final Timeline value;
        /**
         * Wraps the shared immutable timeline.
         *
         * @param value common declaration
         */
        Animation(Timeline value) {
            this.value = Objects.requireNonNull(value);
        }

        /**
         * Sequences this reusable declaration before another.
         *
         * @param next following declaration
         * @return reusable sequence
         */

        public Animation then(Animation next) {
            return new Animation(value.then(next.value));
        }

        /**
         * Combines disjoint tracks in parallel.
         *
         * @param sibling disjoint track
         * @return reusable parallel declaration
         */

        public Animation with(Animation sibling) {
            return new Animation(value.together(sibling.value));
        }

        /**
         * Repeats with independent per-iteration cursors.
         *
         * @param count bounded finite count
         * @return reusable repeated declaration
         */

        public Animation repeat(int count) {
            return new Animation(value.repeat(count));
        }

        /**
         * Returns exact real-second duration.
         *
         * @return exact real-second duration
         */

        public double duration() {
            return value.duration();
        }
    }

    /** Observable shared-engine receipt; no facade-side cancellation race. */

    public static final class Handle {
        /** Exact core receipt. */
        private final Animator.Playback value;
        /**
         * Retains an observable playback receipt.
         *
         * @param value receipt
         */
        Handle(Animator.Playback value) {
            this.value = value;
        }

        /**
         * Returns RUNNING, PAUSED, COMPLETED, CANCELLED or FAILED.
         *
         * @return RUNNING, PAUSED, COMPLETED, CANCELLED or FAILED
         */

        public String state() {
            return value.state().name();
        }

        /**
         * Returns retained failure explanation, or empty.
         *
         * @return retained failure explanation, or empty
         */

        public String error() {
            return value.failure() == null ? "" : value.failure().toString();
        }

        /**
         * Returns elapsed unpaused real seconds.
         *
         * @return elapsed unpaused real seconds
         */

        public double elapsed() {
            return value.elapsed();
        }

        /** Pauses this exact contribution. */

        public void pause() {
            value.pause();
        }

        /** Resumes without counting paused wall time. */

        public void resume() {
            value.resume();
        }

        /** Cancels future callbacks and releases owned resources. */

        public void cancel() {
            value.cancel();
        }

        /**
         * Registers an exactly-once completion observer.
         *
         * @param callback exactly-once observer, including late subscriptions
         * @return this handle
         */

        public Handle whenFinished(Finished callback) {
            value.whenFinished(p -> callback.run(this));
            return this;
        }
    }

    /** Borrowed procedural/action context; all access delegates expiry checks to the common engine. */

    public static final class Frame {
        /** Exact borrowed context. */
        private final Animator.Context value;
        /**
         * Borrows the current animation callback context.
         *
         * @param value borrowed context
         */
        private Frame(Animator.Context value) {
            this.value = value;
        }

        /**
         * Returns local clip seconds.
         *
         * @return local clip seconds
         */

        public double seconds() {
            return value.seconds();
        }

        /**
         * Returns normalized local progress.
         *
         * @return normalized local progress
         */

        public double progress() {
            return value.progress();
        }

        /**
         * Reads a named animation property.
         *
         * @param property property
         * @return current value
         */

        public double read(Property property) {
            return value.value(property.value);
        }

        /**
         * Writes a finite value to a named animation property.
         *
         * @param property declared property
         * @param sample finite sample
         */

        public void write(Property property, double sample) {
            value.value(property.value, sample);
        }

        /** Flushes paired native geometry before a capture/spawn. */

        public void flush() {
            value.flush();
        }

        /**
         * Creates an owned fading visual child without copying a server GUI.
         *
         * @param source source window
         * @param width child width
         * @param height child height
         * @param rgb tint
         * @param seconds lifetime
         */

        public void trail(OffscreenWindows.Window source, int width, int height, int rgb, double seconds) {
            Client.trail(value, source, width, height, rgb, seconds);
        }
    }

    /** Callable custom easing. */

    @FunctionalInterface
    public interface EaseFunction {
        /**
         * Samples the declared clip using its local time.
         *
         * @param progress normalized input
         * @return finite eased sample
         */

        double sample(double progress);
    }

    /** Borrowed action/sampler callback. */

    @FunctionalInterface
    public interface FrameAction {
        /**
         * Invokes the registered client-thread callback.
         *
         * @param frame borrowed current frame
         */

        void run(Frame frame);
    }

    /** Completion callback. */

    @FunctionalInterface
    public interface Finished {
        /**
         * Invokes the registered client-thread callback.
         *
         * @param handle exact finished receipt
         */

        void run(Handle handle);
    }

    /** Native visual calls remain behind the physical-client facade boundary. */
    private static final class Client {
        /** Utility class. */
        private Client() {}

        /**
         * Creates an owned fading visual child without copying a server GUI.
         *
         * @param context borrowed owner
         * @param source source
         * @param width width
         * @param height height
         * @param rgb tint
         * @param seconds lifetime
         */
        private static void trail(Animator.Context context, OffscreenWindows.Window source, int width, int height,
                int rgb, double seconds) {
            context.flush();
            context.own(com.sbancuz.offscreen.api.client.WindowTrails.spawn(
                    (com.sbancuz.offscreen.window.Window) source.animationHandle(), width, height, rgb, seconds));
        }
    }
}
