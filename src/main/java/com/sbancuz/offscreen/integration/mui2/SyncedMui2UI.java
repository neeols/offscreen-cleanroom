package com.sbancuz.offscreen.integration.mui2;

import com.cleanroommc.modularui.screen.ModularContainer;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.value.sync.ModularSyncManager;
import com.sbancuz.offscreen.Offscreen;

/**
 * {@link Mui2UI} for a server-synced screen: reuses its wrapper and ticks the sync manager. Lifetime is owned by
 * {@link MuiSyncedSession}; use its release handshake rather than unrelated main-window close paths.
 */
public class SyncedMui2UI extends Mui2UI {

    /** Session teardown callback; replaced with a no-op before swapping out an obsolete host. */
    private volatile Runnable disposeHook = () -> {};

    /**
     * Creates a host for a synchronized screen after the framework has constructed it. The caller must supply a
     * genuinely server-bound screen; the wrapper check alone is not a synchronization handshake.
     *
     * @param screen framework screen with its server-created container/wrapper
     * @throws IllegalStateException if no usable wrapper exists after base initialization
     */
    public SyncedMui2UI(final ModularScreen screen) {
        super(screen);
        if (screen.getScreenWrapper() == null || screen.getScreenWrapper().getGuiScreen() == null) {
            throw new IllegalStateException("Synced MUI screen has no wrapper; use Mui2UI for client-only screens");
        }
    }

    /**
     * Changes the owning-session callback run after panel cleanup is attempted.
     *
     * @param disposeHook non-null callback, including a no-op for a replaced host
     */
    void setDisposeHook(final Runnable disposeHook) {
        this.disposeHook = disposeHook;
    }

    /**
     * Detects a non-client-only container with a synchronization manager and wrapper. Unconstructed screens or failed
     * container lookups are treated as not server-bound.
     *
     * @param screen framework screen to inspect
     * @return true when it needs a synchronized host/session instead of a local adapter
     */
    public static boolean isServerBound(final ModularScreen screen) {
        if (screen.getScreenWrapper() == null || screen.getScreenWrapper().getGuiScreen() == null) {
            return false;
        }
        try {
            final ModularContainer container = screen.getContainer();
            return container != null && !container.isClientOnly() && container.getSyncManager() != null;
        } catch (final RuntimeException e) {
            return false;
        }
    }

    /**
     * Updates the UI, then ticks the container if its synchronization manager is live. UI update failures propagate;
     * container update failures are logged.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void update() {
        super.update();
        try {
            final ModularContainer container = screen().getContainer();
            final ModularSyncManager msm = container.getSyncManager();
            if (msm != null && !msm.isClosed() && !msm.isDisposed()) {
                container.onUpdate();
            }
        } catch (final Throwable t) {
            Offscreen.LOG.warn("[Offscreen] synced MUI container tick failed", t);
        }
    }

    /**
     * Runs the current disposal hook after panel cleanup, even if cleanup throws. Before replacing an obsolete adapter,
     * the session changes its hook to a no-op.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void dispose() {
        try {
            super.dispose();
        } finally {
            disposeHook.run();
        }
    }
}
