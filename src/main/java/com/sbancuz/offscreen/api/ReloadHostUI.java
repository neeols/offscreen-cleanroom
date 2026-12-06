package com.sbancuz.offscreen.api;

import java.util.Objects;
import java.util.function.BooleanSupplier;

import com.sbancuz.offscreen.scope.Scope;
import com.sbancuz.offscreen.window.input.KeyEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * Stops an adapter from handling new work after the script that created it is reloaded.
 *
 * <p>
 * The reload check prevents an old screen from continuing to use unloaded script callbacks. Cleanup remains available
 * after invalidation so its window can still release the resources it owns.
 */
public final class ReloadHostUI implements HostUI {
    /**
     * Original adapter, disposed at most once even when its cleanup throws.
     */
    private final HostUI delegate;
    /**
     * Owner generation test; false prevents all ordinary callbacks.
     */
    private final BooleanSupplier generation;
    /**
     * Backing screen captured while the registration is live.
     */
    private final GuiScreen screen;
    /**
     * Scope captured before unload, retained so restoration never depends on a live script callback.
     */
    private final Scope scope;
    /**
     * One-way cleanup guard.
     */
    private boolean disposed;
    /**
     * Takes ownership of a fresh adapter. Failed screen/scope capture also disposes that adapter.
     *
     * @param delegate fresh adapter
     * @param generation live owner predicate
     */
    public ReloadHostUI(HostUI delegate, BooleanSupplier generation) {
        this.delegate = Objects.requireNonNull(delegate);
        this.generation = Objects.requireNonNull(generation);
        try {
            screen = Objects.requireNonNull(delegate.getGuiScreen());
            scope = Objects.requireNonNull(delegate.scope());
        } catch (RuntimeException | Error failure) {
            disposed = true;
            try {
                delegate.dispose();
            } catch (Throwable cleanup) {
                if (cleanup != failure)
                    failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * Checks the captured generation before calling any ordinary adapter callback.
     *
     * @return whether ordinary callbacks still belong to the loaded contribution
     */
    private boolean live() {
        return !disposed && generation.getAsBoolean();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GuiScreen getGuiScreen() {
        return screen;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Scope scope() {
        return scope;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void dispose() {
        if (disposed)
            return;
        disposed = true;
        delegate.dispose();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void update() {
        if (live())
            delegate.update();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onResize(int width, int height) {
        if (live())
            delegate.onResize(width, height);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void draw(Minecraft minecraft, int x, int y, float partial, long now) {
        if (live())
            delegate.draw(minecraft, x, y, partial, now);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onKeyPressed(KeyEvent event) {
        if (live())
            delegate.onKeyPressed(event);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onTextInput(String text) {
        if (live())
            delegate.onTextInput(text);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onMouseClicked(int x, int y, int button) {
        if (live())
            delegate.onMouseClicked(x, y, button);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onMouseReleased(int x, int y, int button) {
        if (live())
            delegate.onMouseReleased(x, y, button);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onMouseDrag(int x, int y, int button, long held) {
        if (live())
            delegate.onMouseDrag(x, y, button, held);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onMouseScroll(int x, int y, int scroll) {
        if (live())
            delegate.onMouseScroll(x, y, scroll);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onHoverUpdate(int x, int y, float partial) {
        if (live())
            delegate.onHoverUpdate(x, y, partial);
    }
}
