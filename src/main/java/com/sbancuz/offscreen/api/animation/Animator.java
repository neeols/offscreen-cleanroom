package com.sbancuz.offscreen.api.animation;

import java.util.*;
import java.util.function.*;

/**
 * Per-element timeline owner. All operations belong to the target's client/UI thread. Replacement cancels older
 * overlapping tracks; no global animation state or worker threads are used.
 */
public final class Animator implements AutoCloseable {
    /** Exact existing window/widget binding. */
    private final AnimationTarget target;
    /** Injectable monotonic clock, in nanoseconds. */
    private final LongSupplier clock;
    /** Named active contributions in insertion order. */
    private final Map<String, Playback> active = new LinkedHashMap<>();
    /** One-way lifetime guard. */
    private boolean closed;
    /** Reentrant replacement generation. */
    private long generation;
    /**
     * Binds a timeline player to an existing element and clock.
     *
     * @param target existing element binding
     */
    public Animator(AnimationTarget target) {
        this(target, System::nanoTime);
    }

    /**
     * Binds a timeline player to an existing element and clock.
     *
     * @param target existing binding
     * @param clock monotonic nanosecond clock, injectable for deterministic callers
     */
    public Animator(AnimationTarget target, LongSupplier clock) {
        this.target = Objects.requireNonNull(target);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Starts immediately at time zero. The same declaration can be reused on many independent targets.
     *
     * @param name owner-local identity; replacement invalidates only old playback receipts
     * @param timeline immutable declaration
     * @return observable cancellation/pause/completion receipt
     */
    public Playback play(String name, Timeline timeline) {
        if (closed || !target.alive())
            throw new IllegalStateException("Animation target is disposed");
        if (name == null || name.isBlank())
            throw new IllegalArgumentException("Animation name is empty");
        Objects.requireNonNull(timeline);
        for (Channel channel : timeline.channels)
            if (!target.supports(channel))
                throw new IllegalArgumentException("Target does not support " + channel);
        if (active.size() >= 256 && !active.containsKey(name))
            throw new IllegalStateException("At most 256 tracks may be active on one element");
        long request = ++generation;
        for (Playback old : List.copyOf(active.values()))
            if (old.name.equals(name) || !Collections.disjoint(old.timeline.channels, timeline.channels))
                old.cancel();
        Playback next = new Playback(name, timeline, clock.getAsLong());
        if (closed || request != generation) {
            next.cancel();
            return next;
        }
        active.put(name, next);
        next.advance(next.last);
        return next;
    }

    /** Advances all active tracks using the injected real-time clock. */
    public void update() {
        updateAt(clock.getAsLong());
    }

    /**
     * Samples at an explicit monotonic timestamp; fractional-second durations are preserved.
     *
     * @param now nanoseconds from the same timebase used for play
     */
    public void updateAt(long now) {
        if (closed)
            return;
        if (!target.alive()) {
            close();
            return;
        }
        for (Playback playback : List.copyOf(active.values())) {
            playback.advance(now);
        }
    }

    /**
     * Returns number of currently active named tracks.
     *
     * @return number of currently active named tracks
     */
    public int activeCount() {
        return active.size();
    }

    /**
     * Reads a target property, including progress consumed by an addon-authored rendering effect.
     *
     * @param channel named property
     * @return current value
     */
    public double value(Channel channel) {
        if (closed || !target.alive())
            throw new IllegalStateException("Animation target is disposed");
        return target.read(Objects.requireNonNull(channel));
    }

    /** Cancels every active contribution and releases every owned resource, even after callback exceptions. */
    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        for (Playback playback : List.copyOf(active.values()))
            playback.cancel();
        active.clear();
    }
    /** Observable receipt state; cancellation never implies a rollback of already applied values. */
    public enum State {
        /** Clock is advancing. */
        RUNNING,
        /** Clock is paused. */
        PAUSED,
        /** Endpoint and cleanup completed. */
        COMPLETED,
        /** Future actions were suppressed. */
        CANCELLED,
        /** Sampling, native commit or cleanup failed. */
        FAILED
    }

    /** One play of a reusable declaration. Receipts remain inspectable after cancellation/disposal. */
    public final class Playback implements AutoCloseable {
        /** Stable local identity. */
        private final String name;
        /** Immutable shared declaration. */
        private final Timeline timeline;
        /** Per-play callback context and resource ownership. */
        private final Context context;
        /** Per-play tree of captured cursors. */
        private final Timeline.Cursor cursor;
        /** Retained resource stack, released in reverse order. */
        private final List<AutoCloseable> resources = new ArrayList<>();
        /** Completion callbacks, delivered once including late subscriptions. */
        private final List<Consumer<Playback>> listeners = new ArrayList<>();
        /** Exceptions in observers are retained independently of successful application. */
        private final List<Throwable> observerFailures = new ArrayList<>();
        /** Current observable state. */
        private State state = State.RUNNING;
        /** Monotonic timestamp of previous sample. */
        private long last;
        /** Accumulated unpaused seconds. */
        private double elapsed;
        /** First sampling/cleanup failure, with later cleanup failures suppressed. */
        private Throwable failure;
        /**
         * Creates independent playback state for one declaration.
         *
         * @param name local identity
         * @param timeline reusable plan
         * @param now initial clock sample
         */
        private Playback(String name, Timeline timeline, long now) {
            this.name = name;
            this.timeline = timeline;
            last = now;
            context = new Context(this);
            cursor = timeline.cursor(context);
        }

        /**
         * Returns stable local identity.
         *
         * @return stable local identity
         */
        public String name() {
            return name;
        }

        /**
         * Returns current receipt state.
         *
         * @return current receipt state
         */
        public State state() {
            return state;
        }

        /**
         * Returns accumulated unpaused seconds.
         *
         * @return accumulated unpaused seconds
         */
        public double elapsed() {
            return elapsed;
        }

        /**
         * Returns retained failure, or null.
         *
         * @return retained failure, or null
         */
        public Throwable failure() {
            return failure;
        }

        /**
         * Returns detached observer failures.
         *
         * @return detached observer failures
         */
        public List<Throwable> observerFailures() {
            return List.copyOf(observerFailures);
        }

        /**
         * Returns true after completion, cancellation or failure.
         *
         * @return true after completion, cancellation or failure
         */
        public boolean finished() {
            return state == State.COMPLETED || state == State.CANCELLED || state == State.FAILED;
        }

        /** Stops time progression without running later actions. */
        public void pause() {
            if (state == State.RUNNING)
                state = State.PAUSED;
        }

        /** Resumes without counting wall-clock time spent paused. */
        public void resume() {
            if (state == State.PAUSED) {
                last = clock.getAsLong();
                state = State.RUNNING;
            }
        }

        /** Cancels future actions and releases owned resources; current visual values are retained. */
        public void cancel() {
            finish(State.CANCELLED, null);
        }

        /** Equivalent to cancel; old receipts cannot cancel a replacement. */
        @Override
        public void close() {
            cancel();
        }

        /**
         * Registers an exactly-once completion observer.
         *
         * @param listener once-only completion observer; late observers run immediately
         * @return this receipt
         */
        public Playback whenFinished(Consumer<Playback> listener) {
            Objects.requireNonNull(listener);
            if (finished())
                notifyOne(listener);
            else
                listeners.add(listener);
            return this;
        }

        /**
         * Delivers one completion observer without preventing later observers.
         *
         * @param observer isolated completion callback
         */
        private void notifyOne(Consumer<Playback> observer) {
            try {
                observer.accept(this);
            } catch (Throwable error) {
                observerFailures.add(error);
            }
        }

        /**
         * Advances this receipt using a monotonic clock sample.
         *
         * @param now explicit monotonic clock sample
         */
        private void advance(long now) {
            if (state != State.RUNNING)
                return;
            double delta = Math.max(0, (now - last) / 1_000_000_000d);
            last = Math.max(last, now);
            elapsed = Math.min(timeline.seconds, elapsed + delta);
            try {
                cursor.sample(elapsed);
                target.commit();
                if (elapsed >= timeline.seconds)
                    finish(State.COMPLETED, null);
            } catch (Throwable error) {
                finish(State.FAILED, error);
            }
        }

        /**
         * Claims terminal state and attempts every owned cleanup and observer.
         *
         * @param terminal desired final state
         * @param error sampling/native failure, or null
         */
        private void finish(State terminal, Throwable error) {
            if (finished())
                return;
            state = terminal;
            failure = error;
            active.remove(name, this);
            context.valid = false;
            for (int i = resources.size() - 1; i >= 0; i--)
                try {
                    resources.get(i).close();
                } catch (Throwable cleanup) {
                    if (failure == null)
                        failure = cleanup;
                    else if (failure != cleanup)
                        failure.addSuppressed(cleanup);
                }
            resources.clear();
            if (failure != null)
                state = State.FAILED;
            List<Consumer<Playback>> pending = List.copyOf(listeners);
            listeners.clear();
            for (Consumer<Playback> listener : pending)
                notifyOne(listener);
        }
    }

    /** Borrowed callback access. It expires when a sample/action returns, including exceptional returns. */
    public final class Context {
        /** Owning receipt. */
        private final Playback owner;
        /** Whether a callback currently owns this context. */
        private boolean valid;
        /** Current clip duration and elapsed seconds. */
        private double duration, time;
        /** Properties declared by this callback. */
        private Set<Channel> allowed = Set.of();
        /**
         * Retains metadata for one borrowed callback.
         *
         * @param owner exact receipt
         */
        private Context(Playback owner) {
            this.owner = owner;
        }

        /**
         * Returns owning receipt, inspectable after the callback.
         *
         * @return owning receipt, inspectable after the callback
         */
        public Playback playback() {
            check();
            return owner;
        }

        /**
         * Returns local clip time in seconds.
         *
         * @return local clip time in seconds
         */
        public double seconds() {
            check();
            return time;
        }

        /**
         * Returns local normalized progress, with instantaneous actions at one.
         *
         * @return local normalized progress, with instantaneous actions at one
         */
        public double progress() {
            check();
            return duration == 0 ? 1 : time / duration;
        }

        /**
         * Reads or writes the current callback-owned animation property.
         *
         * @param channel property
         * @return current target value
         */
        public double value(Channel channel) {
            check();
            return target.read(channel);
        }

        /**
         * Reads or writes the current callback-owned animation property.
         *
         * @param channel declared property
         * @param value finite sample
         */
        public void value(Channel channel, double value) {
            check();
            if (!allowed.contains(channel))
                throw new IllegalStateException("Sampler did not declare " + channel);
            if (!Double.isFinite(value))
                throw new IllegalArgumentException("Animation sample is non-finite");
            target.write(channel, value);
        }

        /** Flushes pending property changes before an action reads native geometry or captures a trail. */
        public void flush() {
            check();
            target.commit();
        }

        /**
         * Retains cleanup for children, render registrations or other resources created by this action.
         *
         * @param resource exact owned resource, never a borrowed global renderer
         * @return the same resource
         * @param <T> cleanup type
         */
        public <T extends AutoCloseable> T own(T resource) {
            Objects.requireNonNull(resource);
            if (!valid || owner.finished()) {
                try {
                    resource.close();
                } catch (Exception cleanup) {
                    throw new IllegalStateException("Animation context expired during resource creation", cleanup);
                }
                check();
            }
            owner.resources.add(resource);
            return resource;
        }

        /** Rejects stale callback access and calls made after reentrant cancellation. */
        private void check() {
            if (!valid || owner.finished())
                throw new IllegalStateException("Animation context expired");
        }

        /**
         * Borrows a context for one synchronous callback.
         *
         * @param duration clip duration
         * @param time local seconds
         * @param allowed declared properties
         * @param action synchronous sampler
         */
        void invoke(double duration, double time, Set<Channel> allowed, Runnable action) {
            if (owner.finished())
                return;
            this.duration = duration;
            this.time = time;
            this.allowed = allowed;
            valid = true;
            try {
                action.run();
            } finally {
                valid = false;
            }
        }
    }
}
