package com.sbancuz.offscreen.core;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.OffscreenAPI;
import com.sbancuz.offscreen.api.WindowStatus;
import com.sbancuz.offscreen.window.Window;
import com.sbancuz.offscreen.window.input.InputRouter;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Runs offscreen windows alongside Minecraft's normal client event loop.
 *
 * <p>
 * Render-tick endings draw frames; client-tick endings update screens and synchronized sessions. Each window enforces
 * its own frame-rate limit. Closing a window may remove it during iteration, so the registry permits that change. Its
 * concurrent map does not authorize rendering or native calls off-thread.
 */
public class Driver {
    /** Creates a window driver; ordinary mod startup registers the shared INSTANCE. */
    public Driver() {}

    /** Shared driver registered on the Forge event bus during client initialization. */
    public static final Driver INSTANCE = new Driver();

    /** Native SDL IDs mapped to their live window objects; iteration order is unspecified. */
    private final Map<Integer, Window> windows = new ConcurrentHashMap<>();
    /** Client work deferred until the next tick, after previous borrowed callbacks have ended. */
    private final java.util.Queue<Runnable> deferred = new java.util.concurrent.ConcurrentLinkedQueue<>();

    /**
     * Queues a client task without Minecraft's inline-on-client-thread scheduling behavior.
     *
     * @param task callback to run after prior input/render scopes have returned
     */
    public void defer(Runnable task) {
        deferred.add(java.util.Objects.requireNonNull(task));
    }

    /** Previous tick's world presence, used to detect leaving a world. */
    private boolean hadWorld;
    /** Input ownership controller borrowing this same live window registry. */
    private final InputRouter router = new InputRouter(windows);

    /**
     * Lets each tracked window render after the main render phase.
     *
     * @param event Forge render tick; START events are ignored
     */
    @SubscribeEvent
    public void onRenderTick(final TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END)
            return;
        for (final Window w : windows.values()) {
            service(w, w::tryRenderFrame);
        }
    }

    /**
     * Lets addons render window-attached world geometry using Minecraft's current camera matrices.
     *
     * @param event current client world-render event
     */
    @SubscribeEvent
    public void onWorldRender(net.minecraftforge.client.event.RenderWorldLastEvent event) {
        for (Window window : windows.values())
            window.renderExternal(com.sbancuz.offscreen.api.client.RenderAttachments.Stage.WORLD,
                    event.getPartialTicks());
    }

    /**
     * Lets addons render owned HUD projections without modifying Minecraft's screen hierarchy.
     *
     * @param event current HUD event
     */
    @SubscribeEvent
    public void onHudRender(net.minecraftforge.client.event.RenderGameOverlayEvent.Post event) {
        if (event.getType() == net.minecraftforge.client.event.RenderGameOverlayEvent.ElementType.ALL)
            for (Window window : windows.values())
                window.renderExternal(com.sbancuz.offscreen.api.client.RenderAttachments.Stage.HUD,
                        event.getPartialTicks());
    }

    /**
     * Updates screens and sessions, closing all hosted state when the world ends. Sessions are released first on world
     * exit so their framework bindings can clean up before remaining standalone windows are destroyed.
     *
     * @param event Forge client tick; START events are ignored
     */
    @SubscribeEvent
    public void onClientTick(final TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END)
            return;
        boolean hasWorld = Minecraft.getMinecraft().world != null;
        if (hadWorld && !hasWorld) {
            SessionRegistry.INSTANCE.disposeAll();
            closeAll();
        }
        hadWorld = hasWorld;
        int queued = deferred.size();
        for (int i = 0; i < queued; i++) {
            Runnable task = deferred.poll();
            if (task == null)
                break;
            try {
                task.run();
            } catch (Throwable failure) {
                Offscreen.LOG.error("[Offscreen] deferred client action failed", failure);
            }
        }
        for (final Window w : windows.values()) {
            service(w, w::update);
        }
        SessionRegistry.INSTANCE.tickAll();
    }

    /**
     * Isolates a failing script window from the other hosted windows and the main game event loop.
     *
     * @param window exact native owner
     * @param action one client update or frame with its own scope restoration
     */
    private static void service(Window window, Runnable action) {
        try {
            action.run();
        } catch (Throwable failure) {
            Offscreen.LOG.error("[Offscreen] callback failed in window " + window.getId(), failure);
            try {
                var session = SessionRegistry.INSTANCE.get(window);
                if (session != null)
                    session.fail(OffscreenAPI.isReady(window)
                            ? WindowStatus.FailureReason.CALLBACK_FAILED
                            : WindowStatus.FailureReason.ATTACHMENT_FAILED);
                else
                    OffscreenAPI.closeImmediately(window);
            } catch (Throwable cleanup) {
                Offscreen.LOG.error("[Offscreen] failed callback session cleanup", cleanup);
                window.destroy();
            }
        }
    }

    /**
     * Starts driving a native window unless its ID is already registered.
     *
     * @param window initialized native window with a valid SDL ID
     */
    public void trackWindow(final Window window) {
        if (windows.containsKey(window.getId()))
            return;
        windows.put(window.getId(), window);
    }

    /**
     * Releases input ownership before forgetting a tracked window. This prevents held-key/button state from remaining
     * assigned to a destroyed window.
     *
     * @param window window being destroyed; unknown IDs do nothing
     */
    public void removeWindow(final Window window) {
        if (!windows.containsKey(window.getId()))
            return;
        router.releaseIfOwner(window);
        windows.remove(window.getId());
    }

    /**
     * Exposes the current registry without allowing callers to mutate the collection.
     *
     * @return live read-only view, not a copied snapshot
     */
    public Collection<Window> getWindows() {
        return Collections.unmodifiableCollection(windows.values());
    }

    /**
     * Counts tracked native windows.
     *
     * @return current registry size
     */
    public int getWindowCount() {
        return windows.size();
    }

    /**
     * Resolves a native SDL window ID for event routing or API lookup.
     *
     * @param id process-local SDL ID
     * @return tracked window, or null if no entry exists
     */
    public Window getWindow(int id) {
        return windows.get(id);
    }

    /** Destroys all tracked windows; each destruction removes its own registry entry. */
    public void closeAll() {
        for (final Window w : windows.values()) {
            w.destroy();
        }
    }

    /**
     * Destroys selected windows during a mutation-tolerant registry traversal. Predicate exceptions propagate rather
     * than silently closing other windows.
     *
     * @param predicate non-null rule deciding which windows to destroy
     */
    public void closeAll(Predicate<Window> predicate) {
        for (final Window w : windows.values()) {
            if (predicate.test(w)) {
                w.destroy();
            }
        }
    }
}
