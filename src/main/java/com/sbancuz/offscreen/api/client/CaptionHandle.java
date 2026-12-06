package com.sbancuz.offscreen.api.client;

/** Identity-owned caption-renderer registration, safe to close after a newer renderer replaced it. */
public interface CaptionHandle extends AutoCloseable {
    /**
     * Returns true after replacement, failure or explicit cleanup.
     *
     * @return true after replacement, failure or explicit cleanup
     */
    boolean closed();

    /**
     * Returns retained draw/cleanup failure, or null.
     *
     * @return retained draw/cleanup failure, or null
     */
    Throwable failure();

    /** Removes only this registration and releases its owned resources once. */
    @Override
    void close();
}
