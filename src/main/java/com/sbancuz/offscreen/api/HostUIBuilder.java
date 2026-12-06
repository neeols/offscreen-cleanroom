package com.sbancuz.offscreen.api;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.sbancuz.offscreen.integration.vanilla.VanillaUI;
import com.sbancuz.offscreen.scope.Scope;
import com.sbancuz.offscreen.scope.ScopePipeline;
import com.sbancuz.offscreen.window.input.KeyEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * Connects drawing, input, resizing, and cleanup functions to one vanilla Minecraft screen.
 *
 * <p>
 * Use this when a GuiScreen needs additional behavior while it is displayed in a desktop window. The result is the
 * HostUI adapter that Offscreen calls for that screen. The builder does not open a window or install a separate
 * renderer. Create a new builder and backing screen for each open window, and use them on the client thread.
 */
public final class HostUIBuilder {
    /**
     * Immutable values from one drawing callback; native drawing still belongs to that callback's client thread.
     *
     * @param minecraft current client singleton; drawing remains on its client thread
     * @param mouseX pointer x in scaled GUI units
     * @param mouseY pointer y in scaled GUI units
     * @param partialTicks fraction between client ticks
     * @param now frame timestamp in milliseconds
     * @param width width in the coordinate units of this declaration
     * @param height height in the coordinate units of this declaration
     */
    public record DrawFrame(Minecraft minecraft, int mouseX, int mouseY, float partialTicks, long now, int width,
            int height) {
    }

    /**
     * Pointer callback categories.
     */
    public enum PointerKind {
        /**
         * Pointer button pressed.
         */
        CLICK,
        /**
         * Pointer button released.
         */
        RELEASE,
        /**
         * Pointer moved while a button is held.
         */
        DRAG,
        /**
         * Mouse-wheel movement or a scroll container.
         */
        SCROLL,
        /**
         * Pointer position updated without a click.
         */
        HOVER
    }

    /**
     * Copied pointer values, safe to retain as data.
     *
     * @param kind control or event category
     * @param x horizontal GUI coordinate
     * @param y vertical GUI coordinate
     * @param button native mouse button, or -1 when irrelevant
     * @param scroll signed wheel direction
     * @param heldMillis time since pointer press in milliseconds
     * @param partialTicks fraction between client ticks
     */
    public record PointerEvent(PointerKind kind, int x, int y, int button, int scroll, long heldMillis,
            float partialTicks) {
    }
    /**
     * Fresh backing Minecraft screen.
     */
    private final GuiScreen screen;
    /**
     * Optional replacement drawing callback.
     */
    private Consumer<DrawFrame> draw;
    /**
     * Additional owner cleanup callback.
     */
    private Runnable tick = () -> {}, cleanup = () -> {};
    /**
     * Layout callback receiving scaled dimensions.
     */
    private java.util.function.BiConsumer<Integer, Integer> resize = (width, height) -> {};
    /**
     * Copied physical-key callback.
     */
    private Predicate<KeyEvent> key = value -> false;
    /**
     * Complete Unicode text.
     */
    private Predicate<String> text = value -> false;
    /**
     * Pointer-event callback.
     */
    private Predicate<PointerEvent> pointer = value -> false;
    /**
     * Additional client scope.
     */
    private Scope extra = Scope.NOP;
    /**
     * Prevents mutation after ownership transfer.
     */
    private boolean sealed;

    /**
     * Retains the fresh backing screen until the adapter is built.
     *
     * @param screen fresh backing GUI
     */
    private HostUIBuilder(GuiScreen screen) {
        this.screen = Objects.requireNonNull(screen);
    }

    /**
     * Starts a callback draft for a fresh client screen.
     *
     * @param screen fresh backing GUI
     * @return unpublished callback builder
     */
    public static HostUIBuilder forScreen(GuiScreen screen) {
        return new HostUIBuilder(screen);
    }

    /**
     * Rejects reuse of a builder whose adapter already owns its callbacks.
     */
    private void check() {
        if (sealed)
            throw new IllegalStateException("Adapter builder was already built");
    }

    /**
     * Sets the replacement drawing callback.
     *
     * @param callback replaces vanilla drawing
     * @return this builder
     */
    public HostUIBuilder draw(Consumer<DrawFrame> callback) {
        check();
        draw = Objects.requireNonNull(callback);
        return this;
    }

    /**
     * Sets additional logic run on each client tick.
     *
     * @param callback additional client tick logic; it can run before first layout
     * @return this builder
     */
    public HostUIBuilder tick(Runnable callback) {
        check();
        tick = Objects.requireNonNull(callback);
        return this;
    }

    /**
     * Sets the callback for scaled layout dimensions.
     *
     * @param callback scaled layout dimensions
     * @return this builder
     */
    public HostUIBuilder resize(java.util.function.BiConsumer<Integer, Integer> callback) {
        check();
        resize = Objects.requireNonNull(callback);
        return this;
    }

    /**
     * Sets the callback for copied physical key transitions.
     *
     * @param callback true consumes a copied physical key transition
     * @return this builder
     */
    public HostUIBuilder key(Predicate<KeyEvent> callback) {
        check();
        key = Objects.requireNonNull(callback);
        return this;
    }

    /**
     * Sets the callback for complete decoded Unicode text, before vanilla key handling.
     *
     * @param callback true consumes complete decoded Unicode input
     * @return this builder
     */
    public HostUIBuilder text(Predicate<String> callback) {
        check();
        text = Objects.requireNonNull(callback);
        return this;
    }

    /**
     * Sets the callback for pointer interaction.
     *
     * @param callback true consumes pointer input before vanilla controls
     * @return this builder
     */
    public HostUIBuilder pointer(Predicate<PointerEvent> callback) {
        check();
        pointer = Objects.requireNonNull(callback);
        return this;
    }

    /**
     * Adds a scope around the host’s normal vanilla scope.
     *
     * @param scope retained additional scope, entered after the vanilla screen scope
     * @return this builder
     */
    public HostUIBuilder scope(Scope scope) {
        check();
        extra = Objects.requireNonNull(scope);
        return this;
    }

    /**
     * Releases only resources still owned by this contribution.
     *
     * @param callback additional cleanup, executed even when the backing GUI throws during disposal
     * @return this builder
     */
    public HostUIBuilder dispose(Runnable callback) {
        check();
        cleanup = Objects.requireNonNull(callback);
        return this;
    }

    /**
     * Transfers callbacks to one fresh adapter. Scope restoration remains possible after reentrant disposal.
     *
     * @return adapter owned by the next hosted entry
     */
    public HostUI build() {
        check();
        sealed = true;
        return new Adapter();
    }

    /**
     * Callback adapter preserving vanilla fallback behavior and the host's existing scope handling.
     */
    private final class Adapter extends VanillaUI {
        /**
         * Scope kept available for restoration after disposal.
         */
        private final Scope retained;
        /**
         * One-way callback lifetime guard.
         */
        private boolean disposed;
        /**
         * Captures the screen and retained scope once.
         */
        private Adapter() {
            super(screen);
            retained = ScopePipeline.builder().always(super.scope()).always(extra).build();
        }

        /**
         * Rejects externally retained callbacks after screen disposal.
         */
        private void live() {
            if (disposed)
                throw new IllegalStateException("Adapter is disposed");
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public Scope scope() {
            return retained;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void update() {
            live();
            super.update();
            if (!disposed)
                tick.run();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onResize(int width, int height) {
            live();
            super.onResize(width, height);
            resize.accept(width, height);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void draw(Minecraft minecraft, int x, int y, float partial, long now) {
            live();
            if (draw == null)
                super.draw(minecraft, x, y, partial, now);
            else
                draw.accept(new DrawFrame(minecraft, x, y, partial, now, screen.width, screen.height));
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onKeyPressed(KeyEvent event) {
            live();
            KeyEvent copy = new KeyEvent(event.keyCode(), event.character(), event.pressed(), event.sdlKeyCode(),
                    event.sdlScanCode(), event.sdlMod());
            if (!key.test(copy) && !disposed)
                super.onKeyPressed(event);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onTextInput(String value) {
            live();
            if (!text.test(value) && !disposed)
                super.onTextInput(value);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseClicked(int x, int y, int button) {
            live();
            if (!pointer.test(new PointerEvent(PointerKind.CLICK, x, y, button, 0, 0, 0)) && !disposed)
                super.onMouseClicked(x, y, button);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseReleased(int x, int y, int button) {
            live();
            if (!pointer.test(new PointerEvent(PointerKind.RELEASE, x, y, button, 0, 0, 0)) && !disposed)
                super.onMouseReleased(x, y, button);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseDrag(int x, int y, int button, long held) {
            live();
            if (!pointer.test(new PointerEvent(PointerKind.DRAG, x, y, button, 0, held, 0)) && !disposed)
                super.onMouseDrag(x, y, button, held);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseScroll(int x, int y, int scroll) {
            live();
            if (!pointer.test(new PointerEvent(PointerKind.SCROLL, x, y, -1, scroll, 0, 0)) && !disposed)
                super.onMouseScroll(x, y, scroll);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onHoverUpdate(int x, int y, float partial) {
            live();
            pointer.test(new PointerEvent(PointerKind.HOVER, x, y, -1, 0, 0, partial));
        }

        /**
         * Calls both cleanup paths once, preserving the first exception and any later suppressed failure.
         */
        @Override
        public void dispose() {
            if (disposed)
                return;
            disposed = true;
            Throwable failure = null;
            try {
                super.dispose();
            } catch (Throwable rejected) {
                failure = rejected;
            }
            try {
                cleanup.run();
            } catch (Throwable rejected) {
                if (failure == null)
                    failure = rejected;
                else if (failure != rejected)
                    failure.addSuppressed(rejected);
            }
            if (failure instanceof RuntimeException runtime)
                throw runtime;
            if (failure instanceof Error error)
                throw error;
            if (failure != null)
                throw new IllegalStateException("Adapter cleanup failed", failure);
        }
    }
}
