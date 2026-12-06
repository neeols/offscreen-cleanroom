package com.sbancuz.offscreen.window;

import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/** Owns a presentation sync until Minecraft's context is current again. */
final class PresentationFence {

    /** Starts with no pending presentation sync. */
    PresentationFence() {}

    /** Fence still owned by this window, or zero. */
    private long pending;

    /**
     * Stores the sync created after drawing in Minecraft’s context.
     *
     * @param fence function that creates an OpenGL sync
     * @return owned sync handle
     */
    long create(LongSupplier fence) {
        if (pending != 0)
            throw new IllegalStateException("Previous presentation fence is still pending");
        pending = fence.getAsLong();
        if (pending == 0)
            throw new IllegalStateException("Could not create an Offscreen presentation fence");
        return pending;
    }

    /**
     * Presents one frame and releases any sync after returning to Minecraft.
     *
     * @param frame frame rendering and presentation
     * @param restorePrimary action to restore Minecraft’s context
     * @param delete OpenGL sync deletion
     */
    void runFrame(Runnable frame, Runnable restorePrimary, LongConsumer delete) {
        Throwable failure = null;
        try {
            if (pending != 0)
                restoreAndRelease(restorePrimary, delete);
            frame.run();
        } catch (Throwable thrown) {
            failure = thrown;
            throw thrown;
        } finally {
            try {
                restoreAndRelease(restorePrimary, delete);
            } catch (Throwable cleanup) {
                if (failure == null)
                    throw cleanup;
                if (failure != cleanup)
                    failure.addSuppressed(cleanup);
            }
        }
    }

    /**
     * Makes the owning context current before releasing the sync.
     *
     * @param restorePrimary action to restore Minecraft’s context
     * @param delete OpenGL sync deletion
     */
    void restoreAndRelease(Runnable restorePrimary, LongConsumer delete) {
        restorePrimary.run();
        release(delete);
    }

    /**
     * Releases a pending sync while its context is current.
     *
     * @param delete OpenGL sync deletion
     */
    void release(LongConsumer delete) {
        if (pending == 0)
            return;
        long handle = pending;
        pending = 0;
        delete.accept(handle);
    }
}
