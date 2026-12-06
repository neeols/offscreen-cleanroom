package com.sbancuz.offscreen.api;

import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.core.SessionRegistry;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.Minecraft;

/**
 * Manages the lifetime of a server-bound screen in an offscreen {@link Window}.
 *
 * <p>
 * Open, update, and close the session on Minecraft's main client thread. The base class coordinates queued replies,
 * per-tick health checks, and closure through hooks supplied by the subclass.
 *
 * <p>
 * A session is the agreement between one desktop window and one framework/server binding. The window may exist before
 * the server reply arrives. While waiting, the session gives that reply a limited number of ticks to arrive rather than
 * freezing the client. Subclasses must safely hand background/network results to {@link #poll()} and must not mutate a
 * window directly from a network thread. The atomic closed flag prevents duplicate teardown; it does not make the other
 * fields or native resources thread-safe.
 *
 * <p>
 * To receive the driver's tick maintenance, initialize the subclass fields and register the session with
 * {@link SessionRegistry#track(Session) SessionRegistry.INSTANCE.track(this)} on the client thread. The base
 * constructor only stores the window reference. Registration also lets the public window-close API find this session;
 * {@link #dispose()} removes that registration before releasing the binding and closing the window.
 */
public abstract class Session {

    /** Waiting budget: 200 maintenance ticks, about ten seconds at 20 ticks/second. */
    private static final int DEFAULT_OPEN_TIMEOUT_TICKS = 200;

    /** Native window owned by this session; retained even after closure. */
    private final Window window;
    /** One-way latch claimed by the first disposal request. */
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /** Whether a request has been sent but its reply has not yet been accepted. */
    private boolean awaiting;
    /** Unhealthy maintenance ticks spent awaiting the current request. */
    private int awaitingTicks;
    /** Maximum allowed waiting ticks before disposal. */
    private int timeoutTicks = DEFAULT_OPEN_TIMEOUT_TICKS;

    /**
     * Associates a new session with its owning window without registering the session.
     *
     * @param window non-null window whose lifetime the subclass will manage
     */
    protected Session(final Window window) {
        this.window = window;
    }

    /**
     * Returns the owning window. Sessions and windows are created one-to-one.
     *
     * @return retained window, which may already be closed
     */
    public final @Nonnull Window window() {
        return window;
    }

    /**
     * Checks whether teardown has been claimed, even if resource release is ongoing.
     *
     * @return true once disposal begins; never becomes false again
     */
    public final boolean isClosed() {
        return closed.get();
    }

    /**
     * Performs one client-thread health check, called by the driver each tick.
     *
     * <p>
     * First accept queued replies, then check the world/player/window, then the framework binding. If no reply is
     * pending and the subclass permits recovery, try to recreate a lost binding. Otherwise the session waits within the
     * timeout or closes. Exceptions from polling or health hooks propagate to the registry, which logs them. A failed
     * recovery attempt is logged here and immediately disposes the session.
     */
    public final void tick() {
        if (closed.get())
            return;
        // Accept an arriving reply before deciding that its old waiting state timed out.
        poll();
        if (closed.get())
            return;
        final Minecraft mc = Minecraft.getMinecraft();
        if (!window.isOpen() || mc.world == null || mc.player == null) {
            dispose();
            return;
        }
        if (isAlive())
            return;
        if (!awaiting && shouldHeal()) {
            try {
                heal();
            } catch (final Throwable t) {
                Offscreen.LOG.error("[Offscreen] session heal failed", t);
                fail(WindowStatus.FailureReason.REQUEST_FAILED);
            }
            return;
        }
        if (awaiting && ++awaitingTicks <= timeoutTicks)
            return;
        if (awaiting)
            fail(WindowStatus.FailureReason.TIMEOUT);
        else
            dispose();
    }

    /**
     * Tears down the session once: untrack, release the binding, close the window.
     *
     * <p>
     * Call on the client thread. Framework release failures are logged, but do not prevent attempting native window
     * closure. A second disposal request returns immediately, including one made recursively by a close callback.
     */
    public final void dispose() {
        if (!closed.compareAndSet(false, true))
            return;
        awaiting = false;
        awaitingTicks = 0;
        // Remove the ownership link before close(window) looks up its session again.
        SessionRegistry.INSTANCE.untrack(this);
        try {
            onRelease();
        } catch (final Throwable e) {
            Offscreen.LOG.error("[Offscreen] failed to release session", e);
        } finally {
            try {
                if (window.isOpen())
                    OffscreenAPI.close(window);
            } catch (final Throwable e) {
                Offscreen.LOG.error("[Offscreen] failed to close session window", e);
            }
        }
    }

    /**
     * Releases ownership without destroying the native window, for a local error screen.
     *
     * @return true if this call claimed teardown
     */
    protected final boolean releaseKeepingWindow() {
        if (!closed.compareAndSet(false, true))
            return false;
        awaiting = false;
        awaitingTicks = 0;
        SessionRegistry.INSTANCE.untrack(this);
        try {
            onRelease();
        } catch (Throwable failure) {
            Offscreen.LOG.error("[Offscreen] failed to release failed session", failure);
        }
        return true;
    }

    /**
     * Reports a failed attempt after borrowed render/input scopes have been restored.
     *
     * @param reason stable failure classification
     */
    public final void fail(WindowStatus.FailureReason reason) {
        if (isClosed())
            return;
        try {
            onFailure(reason);
        } catch (Throwable failure) {
            Offscreen.LOG.error("[Offscreen] failed to display session error", failure);
            dispose();
            if (window.isOpen())
                OffscreenAPI.close(window);
        }
    }

    /**
     * Handles a failed attempt. The default preserves legacy subclass closure behavior.
     *
     * @param reason stable failure classification
     */
    protected void onFailure(WindowStatus.FailureReason reason) {
        dispose();
    }

    /**
     * Checks binding health without advancing recovery or consuming replies.
     *
     * @return true only for a live accepted binding
     */
    public final boolean isBindingReady() {
        return !closed.get() && !awaiting && isAlive();
    }

    /**
     * Accepts safely queued network/background results on the client thread. Session's default implementation does
     * nothing. Subclasses own the thread-safe handoff mechanism.
     */
    protected void poll() {}

    /**
     * Checks the framework's current server/client binding.
     *
     * @return true when the session is usable and should remain open
     */
    protected abstract boolean isAlive();

    /**
     * Decides whether an unhealthy binding should be recreated when no reply is pending.
     *
     * @return true to attempt recreating the binding, false to close
     */
    protected abstract boolean shouldHeal();

    /**
     * Re-establishes the framework binding in the same window. If this sends an asynchronous request, call
     * {@link #beginAwait()} to bound the wait.
     */
    protected abstract void heal();

    /**
     * Releases framework references and performs any required server close handshake. Runs after untracking and before
     * the final native window close attempt.
     */
    protected abstract void onRelease();

    /**
     * Marks an asynchronous open request as awaiting a reply and resets its waiting budget. Call before sending the
     * request.
     */
    protected final void beginAwait() {
        awaiting = true;
        awaitingTicks = 0;
    }

    /**
     * Tests whether this still-open session expects a reply.
     *
     * @return true only while awaiting and not disposed
     */
    protected final boolean isAwaiting() {
        return awaiting && !closed.get();
    }

    /**
     * Consumes the expected-reply flag so a second reply is not accepted as the first. This does not itself attach a
     * binding or validate the arriving reply.
     *
     * @return previous waiting flag
     */
    protected final boolean takeAwaiting() {
        final boolean keep = awaiting;
        awaiting = false;
        return keep;
    }
}
