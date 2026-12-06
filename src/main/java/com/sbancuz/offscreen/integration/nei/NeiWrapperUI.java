package com.sbancuz.offscreen.integration.nei;

import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.mixins.late.HeiInputAccessor;
import com.sbancuz.offscreen.scope.Scope;
import com.sbancuz.offscreen.window.input.InputRouter;
import com.sbancuz.offscreen.window.input.KeyEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.client.event.GuiScreenEvent;

/**
 * Adds window-local HEI drawing and lets HEI handle input before the wrapped screen.
 *
 * <p>
 * The historical NEI name is preserved, but the implementation targets HEI's jei APIs. The surrounding HostedStack
 * enters a {@link NeiScope}; this wrapper borrows that active scope rather than owning a separate overlay. Without an
 * active scope it delegates ordinary GUI work.
 *
 * <p>
 * Disposing this wrapper disposes its underlying adapter. The stack separately disposes the HEI scope.
 */
public final class NeiWrapperUI implements HostUI {
    /** Underlying vanilla or ModularUI adapter whose lifecycle this wrapper forwards. */
    private final HostUI delegate;

    /**
     * Retains an adapter to decorate; no HEI runtime is created here.
     *
     * @param delegate non-null adapter to wrap exactly once
     */
    public NeiWrapperUI(HostUI delegate) {
        this.delegate = delegate;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Uses the delegate's screen scope; HEI's window scope is owned by the stack.
     */
    @Override
    public Scope scope() {
        return delegate.scope();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Releases the delegate; the stack separately releases its HEI scope.
     */
    @Override
    public void dispose() {
        delegate.dispose();
    }

    /** {@inheritDoc} Keeps the delegate's screen identity for navigation and framework events. */
    @Override
    public GuiScreen getGuiScreen() {
        return delegate.getGuiScreen();
    }

    /** {@inheritDoc} Forwards the host's GUI-unit layout dimensions. */
    @Override
    public void onResize(int width, int height) {
        delegate.onResize(width, height);
    }

    /**
     * {@inheritDoc} Surrounds delegate drawing with HEI background/post-screen events. Background event coordinates are
     * overridden because its normal constructor would read the main window. The draw guard suppresses duplicate
     * background events.
     */
    @Override
    public void draw(Minecraft mc, int mouseX, int mouseY, float partialTicks, long now) {
        NeiScope scope = NeiScope.active();
        if (scope == null) {
            delegate.draw(mc, mouseX, mouseY, partialTicks, now);
            return;
        }
        scope.beginDraw();
        try {
            scope.events().onDrawBackgroundEventPost(new GuiScreenEvent.BackgroundDrawnEvent(getGuiScreen()) {
                /** @return hosted GUI pointer X instead of the constructor's main-window coordinate */
                @Override
                public int getMouseX() {
                    return mouseX;
                }

                /** @return hosted GUI pointer Y instead of the constructor's main-window coordinate */
                @Override
                public int getMouseY() {
                    return mouseY;
                }
            });
            delegate.draw(mc, mouseX, mouseY, partialTicks, now);
            scope.events().onDrawScreenEventPost(
                    new GuiScreenEvent.DrawScreenEvent.Post(getGuiScreen(), mouseX, mouseY, partialTicks));
        } finally {
            scope.endDraw();
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Updates the delegate first, then the active window-local ingredient overlay.
     */
    @Override
    public void update() {
        delegate.update();
        NeiScope scope = NeiScope.active();
        if (scope != null)
            scope.overlay().handleTick();
    }

    /**
     * Offers a synthetic mouse event to the active HEI input handler.
     *
     * @param x GUI pointer X
     * @param y GUI pointer Y
     * @param button GUI button index, or -1 for hover/wheel
     * @param pressed button transition state
     * @param wheel wheel movement, zero for other input
     * @return true if HEI consumed it; false without an active scope
     */
    private boolean mouse(int x, int y, int button, boolean pressed, float wheel) {
        NeiScope scope = NeiScope.active();
        return scope != null && InputRouter.dispatchMouse(x, y, button, pressed, wheel,
                () -> scope.input().handleMouseEvent(getGuiScreen(), x, y));
    }

    /**
     * Refreshes hover state in both HEI and the underlying adapter.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onHoverUpdate(int x, int y, float partialTicks) {
        mouse(x, y, -1, false, 0);
        delegate.onHoverUpdate(x, y, partialTicks);
    }

    /**
     * Offers mouse presses to HEI and forwards only unhandled presses. Clears the underlying adapter's widget focus
     * when HEI handles a press.
     */
    @Override
    public void onMouseClicked(int x, int y, int button) {
        if (mouse(x, y, button, true, 0))
            delegate.clearComponentFocus();
        else
            delegate.onMouseClicked(x, y, button);
    }

    /**
     * Offers mouse releases to HEI and forwards only unhandled releases.
     */
    @Override
    public void onMouseReleased(int x, int y, int button) {
        if (!mouse(x, y, button, false, 0))
            delegate.onMouseReleased(x, y, button);
    }

    /**
     * Forwards drag callbacks directly to the underlying adapter.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onMouseDrag(int x, int y, int button, long heldMs) {
        delegate.onMouseDrag(x, y, button, heldMs);
    }

    /**
     * Offers wheel input to HEI and forwards it only if unhandled.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onMouseScroll(int x, int y, int scroll) {
        if (!mouse(x, y, -1, false, scroll))
            delegate.onMouseScroll(x, y, scroll);
    }

    /**
     * Offers key presses to HEI and forwards releases and unhandled presses. HEI receives each press under the matching
     * legacy event state.
     */
    @Override
    public void onKeyPressed(KeyEvent key) {
        NeiScope scope = NeiScope.active();
        if (scope != null && key.pressed() && InputRouter.dispatchKey(key,
                () -> ((HeiInputAccessor) scope.input()).invokeHandleKeyDown(key.character(), key.keyCode())))
            return;
        delegate.onKeyPressed(key);
    }

    /**
     * Forwards direct key-release calls to the underlying adapter.
     */
    @Override
    public void onKeyReleased(char character, int code) {
        delegate.onKeyReleased(character, code);
    }

    /**
     * Offers text to HEI and forwards only unhandled characters. HEI receives UTF-16 characters, allowing its search
     * field to consume typing without also editing a widget beneath it.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onTextInput(String text) {
        NeiScope scope = NeiScope.active();
        if (scope == null) {
            delegate.onTextInput(text);
            return;
        }
        StringBuilder unhandled = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (!((HeiInputAccessor) scope.input()).invokeHandleKeyDown(character, 0))
                unhandled.append(character);
        }
        if (!unhandled.isEmpty())
            delegate.onTextInput(unhandled.toString());
    }

    /**
     * Forwards focus clearing to the underlying widget framework.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void clearComponentFocus() {
        delegate.clearComponentFocus();
    }
}
