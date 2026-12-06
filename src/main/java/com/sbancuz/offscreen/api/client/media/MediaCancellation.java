package com.sbancuz.offscreen.api.client.media;

import java.util.*;
import java.util.concurrent.CancellationException;

/** One decoding generation's resource scope. Cancellation closes active inputs, processes and audio lines. */
public final class MediaCancellation implements AutoCloseable {
    /** Resources are released in reverse installation order. */
    private final List<AutoCloseable> resources = new ArrayList<>();
    /** Monotonic cancellation flag. */
    private boolean cancelled;
    /** Retained cleanup failures; one failure never skips another resource. */
    private final List<Throwable> failures = new ArrayList<>();
    /** Creates an empty generation. */
    public MediaCancellation() {}

    /** Throws when this generation must no longer publish results. */
    public synchronized void check() {
        if (cancelled || Thread.currentThread().isInterrupted())
            throw new CancellationException("Media generation cancelled");
    }

    /**
     * Registers an exact resource, closing it immediately if cancellation already won the race.
     *
     *
     * @param resource owned resource
     *
     * @param <T> resource type
     *
     * @return the same resource
     */
    public <T extends AutoCloseable> T own(T resource) {
        Objects.requireNonNull(resource);
        synchronized (this) {
            if (!cancelled) {
                resources.add(resource);
                return resource;
            }
        }
        release(resource);
        throw new CancellationException("Media generation cancelled during setup");
    }

    /**
     * Returns detached cleanup failures.
     *
     * @return immutable errors
     */
    public synchronized List<Throwable> failures() {
        return List.copyOf(failures);
    }

    /**
     * Attempts one resource cleanup.
     *
     *
     * @param resource exact resource
     */
    private void release(AutoCloseable resource) {
        try {
            resource.close();
        } catch (Throwable failure) {
            synchronized (this) {
                failures.add(failure);
            }
        }
    }

    /** Cancels and attempts every installed cleanup once, without holding the scope lock during callbacks. */
    @Override
    public void close() {
        List<AutoCloseable> copy;
        synchronized (this) {
            if (cancelled)
                return;
            cancelled = true;
            copy = List.copyOf(resources);
            resources.clear();
        }
        for (int i = copy.size() - 1; i >= 0; i--)
            release(copy.get(i));
    }
}
