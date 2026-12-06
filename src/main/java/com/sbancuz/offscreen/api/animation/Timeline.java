package com.sbancuz.offscreen.api.animation;

import java.util.*;
import java.util.function.*;

/** Immutable, reusable animation declaration; every play receives independent cursors and captured start values. */
public final class Timeline {
    /** Per-play sampler, never retained in the reusable declaration. */
    interface Cursor {
        /**
         * Samples the declared clip using its local time.
         *
         * @param seconds monotonic local time, bounded by this node
         */
        void sample(double seconds);
    }
    /** Finite duration in real seconds, independent of client tick rate. */
    final double seconds;
    /** Properties reserved by this declaration. */
    final Set<Channel> channels;
    /** Per-play cursor constructor. */
    private final Function<Animator.Context, Cursor> factory;
    /** Expanded leaf count bounds instantaneous callback work, including nested repeats. */
    private final int leaves;
    /**
     * Constructs an immutable node after validating its finite duration and bounded work.
     *
     * @param seconds duration
     * @param channels affected properties
     * @param leaves expanded leaf count
     * @param factory fresh cursor factory
     */
    private Timeline(double seconds, Set<Channel> channels, int leaves, Function<Animator.Context, Cursor> factory) {
        if (!Double.isFinite(seconds) || seconds < 0 || leaves < 1 || leaves > 16384)
            throw new IllegalArgumentException(
                    "Timeline duration must be finite/nonnegative and expanded work at most 16384 leaves");
        this.seconds = seconds;
        this.channels = Set.copyOf(channels);
        this.leaves = leaves;
        this.factory = Objects.requireNonNull(factory);
    }

    /**
     * Returns finite duration in real seconds.
     *
     * @return finite duration in real seconds
     */
    public double duration() {
        return seconds;
    }

    /**
     * Returns detached immutable property set.
     *
     * @return detached immutable property set
     */
    public Set<Channel> channels() {
        return channels;
    }

    /**
     * Creates a one-shot cursor so completed children never rewrite properties during longer parallel siblings.
     *
     * @param context exact playback owner
     * @return independent cursor
     */
    Cursor cursor(Animator.Context context) {
        Cursor inner = factory.apply(context);
        return new Cursor() {
            /** Whether terminal sampling already happened. */
            boolean done;
            @Override
            public void sample(double time) {
                if (done)
                    return;
                inner.sample(Math.min(seconds, Math.max(0, time)));
                if (time >= seconds)
                    done = true;
            }
        };
    }

    /**
     * Creates a procedural clip with declared property ownership.
     *
     * @param seconds finite nonnegative duration
     * @param channels properties this sampler may write
     * @param sampler borrowed callback; time and progress are exposed by the context
     * @return reusable clip
     */
    public static Timeline sample(double seconds, Set<Channel> channels, Consumer<Animator.Context> sampler) {
        Objects.requireNonNull(sampler);
        return new Timeline(seconds, channels, 1,
                context -> time -> context.invoke(seconds, time, channels, () -> sampler.accept(context)));
    }

    /**
     * Captures start values separately for each cursor, including repeated occurrences in the same playback.
     *
     * @param seconds duration
     * @param channels readable/writable starting properties
     * @param sampler callback with this occurrence's captured values
     * @return immutable procedural declaration
     */
    static Timeline captured(double seconds, Set<Channel> channels, BiConsumer<double[], Animator.Context> sampler) {
        return new Timeline(seconds, channels, 1, context -> new Cursor() {
            private double[] start;
            @Override
            public void sample(double time) {
                context.invoke(seconds, time, channels, () -> {
                    if (start == null) {
                        start = new double[Channel.values().length];
                        for (Channel channel : channels)
                            start[channel.ordinal()] = context.value(channel);
                    }
                    sampler.accept(start, context);
                });
            }
        });
    }

    /**
     * Interpolates from the value captured when this clip starts, not when its declaration is built.
     *
     * @param channel property
     * @param end destination
     * @param seconds duration
     * @param easing standard or custom normalized curve; overshoot is permitted
     * @return reusable tween
     */
    public static Timeline to(Channel channel, double end, double seconds, DoubleUnaryOperator easing) {
        if (!Double.isFinite(end))
            throw new IllegalArgumentException("Tween endpoint must be finite");
        Objects.requireNonNull(easing);
        Set<Channel> properties = Set.of(channel);
        return new Timeline(seconds, properties, 1, context -> new Cursor() {
            /** Captured initial value for this play only. */
            double start;
            /** Whether capture occurred. */
            boolean captured;
            @Override
            public void sample(double time) {
                context.invoke(seconds, time, properties, () -> {
                    if (!captured) {
                        start = context.value(channel);
                        captured = true;
                    }
                    double eased = easing.applyAsDouble(context.progress());
                    if (!Double.isFinite(eased))
                        throw new IllegalArgumentException("Easing returned a non-finite sample");
                    context.value(channel, start + (end - start) * eased);
                });
            }
        });
    }

    /**
     * Sets an explicit starting value before interpolation, useful for zero-opacity entrances.
     *
     * @param channel property
     * @param start initial value
     * @param end destination
     * @param seconds duration
     * @param easing curve
     * @return reusable from/to tween
     */
    public static Timeline fromTo(Channel channel, double start, double end, double seconds,
            DoubleUnaryOperator easing) {
        return sequence(set(channel, start), to(channel, end, seconds, easing));
    }

    /**
     * Declares an instantaneous property assignment.
     *
     * @param channel property
     * @param value finite value
     * @return instantaneous property change
     */
    public static Timeline set(Channel channel, double value) {
        if (!Double.isFinite(value))
            throw new IllegalArgumentException("Sample must be finite");
        return sample(0, Set.of(channel), c -> c.value(channel, value));
    }

    /**
     * Declares a delay without changing any properties.
     *
     * @param seconds wait duration
     * @return a clip that changes no properties
     */
    public static Timeline waitFor(double seconds) {
        return sample(seconds, Set.of(), c -> {});
    }

    /**
     * Executes a client action once. Use sample with declared channels for parent-property changes in parallel plans.
     *
     * @param action borrowed context, with ownership helpers for spawned resources
     * @return instantaneous action
     */
    public static Timeline call(Consumer<Animator.Context> action) {
        return sample(0, EnumSet.allOf(Channel.class), action).withoutClaims();
    }

    /**
     * Assigns explicit property ownership to a declaration.
     *
     * @param properties reserved properties
     * @return same cursor with explicit ownership metadata
     */
    Timeline claims(Set<Channel> properties) {
        return new Timeline(seconds, properties, leaves, factory);
    }

    /**
     * Returns same action factory without claiming parent channels; action side effects remain caller-owned.
     *
     * @return same action factory without claiming parent channels; action side effects remain caller-owned
     */
    private Timeline withoutClaims() {
        return new Timeline(seconds, Set.of(), leaves, factory);
    }

    /**
     * Runs clips in order, preserving fractional time when a frame crosses multiple boundaries.
     *
     * @param clips ordered declarations
     * @return reusable sequence
     */
    public static Timeline sequence(Timeline... clips) {
        List<Timeline> children = List.of(clips);
        if (children.isEmpty())
            return waitFor(0);
        double duration = 0;
        int work = 0;
        Set<Channel> properties = EnumSet.noneOf(Channel.class);
        for (Timeline clip : children) {
            duration += clip.seconds;
            work = Math.addExact(work, clip.leaves);
            properties.addAll(clip.channels);
        }
        return new Timeline(duration, properties, work, context -> new Cursor() {
            /** Next child. */
            int index;
            /** Accumulated duration of completed children. */
            double offset;
            /** Current per-play child. */
            Cursor current;
            @Override
            public void sample(double time) {
                while (index < children.size()) {
                    Timeline child = children.get(index);
                    if (current == null)
                        current = child.cursor(context);
                    double local = Math.max(0, time - offset);
                    current.sample(local);
                    if (local < child.seconds)
                        return;
                    offset += child.seconds;
                    index++;
                    current = null;
                }
            }
        });
    }

    /**
     * Runs disjoint property tracks together. Conflicting writes are rejected before a native window is changed.
     *
     * @param clips parallel tracks
     * @return reusable parallel declaration
     */
    public static Timeline parallel(Timeline... clips) {
        List<Timeline> children = List.of(clips);
        if (children.isEmpty())
            return waitFor(0);
        double duration = 0;
        int work = 0;
        Set<Channel> properties = EnumSet.noneOf(Channel.class);
        for (Timeline clip : children) {
            for (Channel channel : clip.channels)
                if (!properties.add(channel))
                    throw new IllegalArgumentException("Parallel tracks both write " + channel);
            duration = Math.max(duration, clip.seconds);
            work = Math.addExact(work, clip.leaves);
        }
        return new Timeline(duration, properties, work, context -> {
            List<Cursor> cursors = children.stream().map(c -> c.cursor(context)).toList();
            return time -> {
                for (Cursor cursor : cursors)
                    cursor.sample(time);
            };
        });
    }

    /**
     * Sequences this reusable declaration before another.
     *
     * @param next next declaration
     * @return a reusable sequence of this plan followed by next
     */
    public Timeline then(Timeline next) {
        return sequence(this, next);
    }

    /**
     * Combines disjoint animation tracks in parallel.
     *
     * @param sibling disjoint parallel declaration
     * @return both declarations running together
     */
    public Timeline together(Timeline sibling) {
        return parallel(this, sibling);
    }

    /**
     * Repeats with fresh captured starts and action cursors for every iteration.
     *
     * @param count finite count from one to 16384, also bounded by expanded leaf count
     * @return reusable repeated declaration
     */
    public Timeline repeat(int count) {
        if (count < 1 || count > 16384)
            throw new IllegalArgumentException("Repeat count must be 1..16384");
        Math.multiplyExact(leaves, count);
        if ((long) leaves * count > 16384)
            throw new IllegalArgumentException("Expanded timeline is too large");
        Timeline[] copies = new Timeline[count];
        Arrays.fill(copies, this);
        return sequence(copies);
    }
}
