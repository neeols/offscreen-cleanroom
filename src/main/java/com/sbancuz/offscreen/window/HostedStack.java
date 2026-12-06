package com.sbancuz.offscreen.window;

import java.util.function.Consumer;

import javax.annotation.Nullable;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.api.UIRegistry;
import com.sbancuz.offscreen.compat.ModCompat;
import com.sbancuz.offscreen.compat.NeiCompat;
import com.sbancuz.offscreen.scope.ScopePipeline;
import com.sbancuz.offscreen.window.input.FrameEvent;
import com.sbancuz.offscreen.window.input.MouseShadow;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Navigation stack for one detached window, with the root at the bottom.
 *
 * <p>
 * Hosted GUI code may call Minecraft's ordinary displayGuiScreen mechanism. While scoped, this stack interprets that
 * request as a child screen, a return to an existing parent, or a request to close the current child. The root stays
 * pinned during navigation. Closing the native window disposes the stack; {@link Window#setUI(HostUI)} replaces it with
 * a new root without closing the window. All operations belong on the client thread. Use the window's navigation
 * methods for normal callers rather than mutating this inherited list directly, which would bypass lifecycle
 * bookkeeping.
 */
public class HostedStack extends ObjectArrayList<HostedScreen<?>> {
    /** Creates an empty hosted-screen stack; no screen is owned until one is pushed. */
    public HostedStack() {}

    /** Stack currently executing a hosted action; the previous stack is restored afterward. */
    private static HostedStack active;

    /**
     * Tests whether a screen belongs to the currently active hosted action. Used by lifecycle mixins to avoid closing
     * an owned screen prematurely.
     *
     * @param screen screen identity to look for
     * @return true if an active stack contains that exact screen
     */
    public static boolean managesScreen(GuiScreen screen) {
        return active != null && active.findEntry(screen) != null;
    }

    /** Window-wide optional HEI state, entered outside the current screen's own scope. */
    private final ScopePipeline windowScopes = ScopePipeline.builder()
            .ifMod(ModCompat.NEI, () -> NeiCompat.windowScope(this::resolveCurrentContainer)).build();

    /**
     * Resolves the top container for the compatibility supplier. The current HEI scope retains that supplier without
     * invoking it.
     *
     * @return top backing screen if it is a container, otherwise null
     */
    private @Nullable GuiContainer resolveCurrentContainer() {
        if (isEmpty())
            return null;
        final HostedScreen<?> t = top();
        final GuiScreen gs = t.getGuiScreen();
        return gs instanceof GuiContainer gc ? gc : null;
    }

    /**
     * Disposes window-wide scopes and removes entries without disposing those entries. The owning window must dispose
     * its screen adapters before calling this method.
     */
    @Override
    public void clear() {
        windowScopes.dispose();
        super.clear();
    }

    /**
     * Finds an entry by backing-screen identity, not equals or screen class.
     *
     * @param screen screen instance to find
     * @return matching entry, or null
     */
    public @Nullable HostedScreen<?> findEntry(final GuiScreen screen) {
        for (HostedScreen<?> hostedScreen : this) {
            if (hostedScreen.getGuiScreen() == screen)
                return hostedScreen;
        }
        return null;
    }

    /**
     * Disposes children until the target is on top or only the root remains. Requires a nonempty stack. An absent
     * target still leaves the root intact.
     *
     * @param target existing entry to reveal, normally found through {@link #findEntry}
     */
    public void popTo(final HostedScreen<?> target) {
        while (top() != target && size() > 1) {
            pop().dispose();
        }
    }

    /**
     * Runs a screen action without supplying current pointer/drawable dimensions.
     *
     * @param action callback for the top entry; skipped when empty
     */
    public void runScoped(final Consumer<HostedScreen<?>> action) {
        runScoped(FrameEvent.EMPTY, -1, -1, action);
    }

    /**
     * Borrows window and screen state, runs an action, then restores it in reverse order.
     *
     * <p>
     * Action and navigation failures propagate after scope restoration so the driver can close only the failed window.
     * Navigation is skipped after a failed action because currentScreen may be only partly changed.
     *
     * <p>
     * Scope-entry and restoration failures propagate. If screen-scope entry fails, the entered window scopes are still
     * restored. After an action, the mouse override is cleared before restoring the screen scope.
     *
     * @param event input buffer supplying pointer coordinates
     * @param pixelWidth drawable width for HEI coordinate conversion, or -1 if unavailable
     * @param pixelHeight drawable height for HEI coordinate conversion, or -1 if unavailable
     * @param action callback operating on the top entry; skipped when empty
     */
    public void runScoped(final FrameEvent event, final int pixelWidth, final int pixelHeight,
            final Consumer<HostedScreen<?>> action) {
        if (isEmpty())
            return;
        final HostedScreen<?> screen = top();
        final HostedStack previous = active;
        boolean poisoned = false;

        windowScopes.enter();
        active = this;
        try {
            screen.scope().enter();

            try {
                MouseShadow.set(event.mouseX, event.mouseY, pixelWidth, pixelHeight);
                action.accept(screen);
            } catch (final Throwable t) {
                poisoned = true;
                if (t instanceof RuntimeException failure)
                    throw failure;
                if (t instanceof Error failure)
                    throw failure;
                throw new IllegalStateException("Hosted callback failed", t);
            } finally {
                // A successful GUI may have requested navigation. Inspect it while
                // its borrowed currentScreen is still installed, before restoration.
                try {
                    if (!poisoned)
                        handleScreenChange(screen.getGuiScreen());
                } finally {
                    try {
                        MouseShadow.clear();
                    } finally {
                        screen.scope().restore();
                    }
                }
            }
        } finally {
            try {
                windowScopes.restore();
            } finally {
                active = previous;
            }
        }
    }

    /**
     * Translates a scoped currentScreen change into this window's navigation. Existing parents are revealed, null
     * closes a child, and unfamiliar screens are adapted as new children. A close-to-null at root keeps the root
     * installed.
     *
     * @param prevTop screen that was current when the action started
     */
    private void handleScreenChange(final GuiScreen prevTop) {
        final Minecraft mc = Minecraft.getMinecraft();
        final GuiScreen now = mc.currentScreen;
        if (isEmpty() || now == prevTop)
            return;

        final HostedScreen<?> match = findEntry(now);
        if (match != null) {
            popTo(match);
            match.requestResize();
            return;
        }

        if (now == null) {
            if (size() > 1) {
                final HostedScreen<?> t = pop();
                Offscreen.LOG.info("[Offscreen] pop {} (close-to-null, depth {})", t, size());
                t.dispose();
                top().requestResize();
            }
            mc.currentScreen = top().getGuiScreen();
            return;
        }

        pushStolen(now);
    }

    /**
     * Adopts a new screen requested through Minecraft's global navigation path. An unsupported screen logs a warning
     * and leaves the stack unchanged.
     *
     * @param stolen non-null screen to adapt and initialize on the next frame
     */
    public void pushStolen(final GuiScreen stolen) {
        final HostUI ui = UIRegistry.resolve(stolen);
        if (ui == null) {
            Offscreen.LOG.warn("[Offscreen] no UI factory for stolen screen: {}", stolen.getClass().getSimpleName());
            return;
        }
        final HostedScreen<?> entry = new HostedScreen<>(ui);
        entry.requestResize();
        push(entry);
        Offscreen.LOG.info("[Offscreen] STEAL {} (adapter: {}, depth {})", stolen.getClass().getSimpleName(),
                ui.getClass().getSimpleName(), size());
    }
}
