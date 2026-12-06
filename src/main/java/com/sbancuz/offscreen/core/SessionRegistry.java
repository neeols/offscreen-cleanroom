package com.sbancuz.offscreen.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.Session;
import com.sbancuz.offscreen.api.WindowStatus;
import com.sbancuz.offscreen.window.Window;

/**
 * Tracks live {@link Session}s by owning window for client maintenance and closure. Sessions normally dispose and
 * untrack themselves; world unload calls {@link #disposeAll()} to release all remaining bindings.
 *
 * <p>
 * The concurrent map tolerates removal during tick/disposal loops. Session lifecycle methods still belong on the client
 * thread. Register at most one live session per window; replacing a map entry does not dispose the old session.
 */
public final class SessionRegistry {

    /** Shared registry consulted by the driver and public close API. */
    public static final SessionRegistry INSTANCE = new SessionRegistry();

    /** Window ownership links; entries are removed before their sessions close windows. */
    private final Map<Window, Session> sessions = new ConcurrentHashMap<>();

    /** Keeps ownership bookkeeping in one shared registry. */
    private SessionRegistry() {}

    /**
     * Associates a session with its window, replacing any previous association.
     *
     * @param session non-null session with a non-null owning window
     */
    public void track(final Session session) {
        sessions.put(session.window(), session);
    }

    /**
     * Removes ownership only if the window still belongs to this exact session. An old session finishing teardown
     * cannot remove a newer replacement.
     *
     * @param session association to remove
     */
    public void untrack(final Session session) {
        sessions.remove(session.window(), session);
    }

    /**
     * Finds the session that currently owns a window.
     *
     * @param window window to inspect; null matches nothing
     * @return associated session, or null
     */
    public @Nullable Session get(final @Nullable Window window) {
        if (window == null)
            return null;
        return sessions.get(window);
    }

    /**
     * Searches sessions in unspecified iteration order.
     *
     * @param filter match rule; null matches nothing; exceptions propagate
     * @return first accepted session encountered, or null
     */
    public @Nullable Session find(final @Nullable Predicate<Session> filter) {
        if (filter == null)
            return null;
        for (final Session session : sessions.values()) {
            if (filter.test(session))
                return session;
        }
        return null;
    }

    /**
     * Runs one maintenance tick per encountered session. Logs failures separately so one broken integration does not
     * prevent other sessions from updating. The failed session is not automatically removed by this method.
     */
    public void tickAll() {
        for (final Session session : sessions.values()) {
            try {
                session.tick();
            } catch (final Throwable t) {
                Offscreen.LOG.error("[Offscreen] session tick failed", t);
                session.fail(WindowStatus.FailureReason.CALLBACK_FAILED);
            }
        }
    }

    /**
     * Attempts every session's teardown, logs failures, then clears all associations. Called when leaving a world so
     * server bindings cannot leak into the next world.
     */
    public void disposeAll() {
        for (final Session session : sessions.values()) {
            try {
                session.dispose();
            } catch (final Throwable t) {
                Offscreen.LOG.error("[Offscreen] session dispose failed", t);
            }
        }
        sessions.clear();
    }
}
