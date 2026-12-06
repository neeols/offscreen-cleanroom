package com.sbancuz.offscreen.api.client;

import java.util.*;
import java.util.function.Consumer;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.window.RenderGuard;
import com.sbancuz.offscreen.window.Window;

/**
 * Registers drawing callbacks for a window, the game world or the HUD. WORLD callbacks inherit Minecraft's camera
 * matrices. Callbacks run on the client thread; their resources are released with the owning window or registration.
 */
public final class RenderAttachments implements AutoCloseable {
    /** Rendering stage; no server-side rendering callbacks exist. */
    public enum Stage {
        /** Before hosted content, after clearing. */
        BACKGROUND,
        /** After content/caption, before window postprocessing. */
        FOREGROUND,
        /** World rendering with the current camera projection. */
        WORLD,
        /** HUD rendering with the current GUI projection. */
        HUD
    }
    /** Exact native owner. */
    private final Window window;
    /** Identity-owned registrations in order. */
    private final List<Receipt> entries = new ArrayList<>();
    /** Disposal guard. */
    private boolean closed;
    /**
     * Creates a rendering registry owned by one window.
     *
     * @param window exact native owner
     */
    public RenderAttachments(Window window) {
        this.window = Objects.requireNonNull(window);
    }

    /**
     * Registers a client rendering contribution. Closing an older receipt never removes a newer one.
     *
     * @param stage render stage
     * @param draw borrowed callback
     * @param cleanup owned cleanup, never a borrowed global renderer
     * @return idempotent identity receipt
     */
    public Receipt add(Stage stage, Consumer<Context> draw, Runnable cleanup) {
        if (closed || !window.isOpen())
            throw new IllegalStateException("Window is disposed");
        Receipt receipt = new Receipt(Objects.requireNonNull(stage), Objects.requireNonNull(draw),
                Objects.requireNonNull(cleanup));
        entries.add(receipt);
        return receipt;
    }

    /**
     * Checks whether a stage has live rendering contributions.
     *
     * @param stage stage to inspect
     * @return true while that stage has active registrations
     */
    public boolean has(Stage stage) {
        return entries.stream().anyMatch(e -> !e.closed && e.stage == stage);
    }

    /**
     * Runs a stage under isolated GL/cache guards. Failure unregisters only the faulty contribution.
     *
     * @param stage stage
     * @param texture safe source texture, zero if no frame is available
     * @param width source pixel width
     * @param height source pixel height
     * @param partialTicks render interpolation
     */
    public void render(Stage stage, int texture, int width, int height, float partialTicks) {
        if (closed)
            return;
        for (Receipt receipt : List.copyOf(entries)) {
            if (receipt.closed || receipt.stage != stage)
                continue;
            Context context = new Context(stage, texture, width, height, partialTicks);
            try (RenderGuard guard = new RenderGuard()) {
                receipt.draw.accept(context);
            } catch (Throwable failure) {
                receipt.failure = failure;
                Offscreen.LOG.error("[Offscreen] render attachment failed", failure);
                receipt.close();
            } finally {
                context.active = false;
            }
        }
    }

    /** Releases every remaining registration despite individual cleanup exceptions. */
    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        for (Receipt receipt : List.copyOf(entries))
            receipt.close();
    }
    /** Identity-owned registration; retained failures remain observable after teardown. */
    public final class Receipt implements AutoCloseable {
        /** Callback stage. */
        private final Stage stage;
        /** Borrowed draw callback. */
        private final Consumer<Context> draw;
        /** Owned cleanup. */
        private final Runnable cleanup;
        /** Disposal guard. */
        private boolean closed;
        /** Retained failure. */
        private Throwable failure;
        /**
         * Owns one exact rendering callback registration.
         *
         * @param stage stage
         * @param draw callback
         * @param cleanup resource release
         */
        private Receipt(Stage stage, Consumer<Context> draw, Runnable cleanup) {
            this.stage = stage;
            this.draw = draw;
            this.cleanup = cleanup;
        }

        /**
         * Returns true after unregistering.
         *
         * @return true after unregistering
         */
        public boolean closed() {
            return closed;
        }

        /**
         * Returns retained callback/cleanup failure, or null.
         *
         * @return retained callback/cleanup failure, or null
         */
        public Throwable failure() {
            return failure;
        }

        /** Unregisters this exact callback and attempts its cleanup once. */
        @Override
        public void close() {
            if (closed)
                return;
            closed = true;
            entries.remove(this);
            try {
                cleanup.run();
            } catch (Throwable error) {
                if (failure == null)
                    failure = error;
                else if (failure != error)
                    failure.addSuppressed(error);
                Offscreen.LOG.error("[Offscreen] render attachment cleanup failed", error);
            }
        }
    }

    /** Borrowed rendering metadata. Keeping this object does not keep its texture or GL state valid. */
    public final class Context {
        /** Stage and source metadata captured for this invocation. */
        private final Stage stage;
        /** Safe source texture. */
        private final int texture;
        /** Source pixel dimensions. */
        private final int width, height;
        /** Interpolation value. */
        private final float partialTicks;
        /** Borrow guard. */
        private boolean active = true;
        /**
         * Retains metadata for one borrowed callback.
         *
         * @param stage callback stage
         * @param texture source id
         * @param width pixel width
         * @param height pixel height
         * @param partialTicks interpolation
         */
        private Context(Stage stage, int texture, int width, int height, float partialTicks) {
            this.stage = stage;
            this.texture = texture;
            this.width = width;
            this.height = height;
            this.partialTicks = partialTicks;
        }

        /** Rejects borrowed access after normal or exceptional return. */
        private void check() {
            if (!active || closed || !window.isOpen())
                throw new IllegalStateException("Render context expired");
        }

        /**
         * Returns callback stage.
         *
         * @return callback stage
         */
        public Stage stage() {
            check();
            return stage;
        }

        /**
         * Returns independent source texture, or zero before the first complete frame; never delete it.
         *
         * @return independent source texture, or zero before the first complete frame; never delete it
         */
        public int texture() {
            check();
            return texture;
        }

        /**
         * Returns source pixel width.
         *
         * @return source pixel width
         */
        public int width() {
            check();
            return width;
        }

        /**
         * Returns source pixel height.
         *
         * @return source pixel height
         */
        public int height() {
            check();
            return height;
        }

        /**
         * Returns current interpolation fraction.
         *
         * @return current interpolation fraction
         */
        public float partialTicks() {
            check();
            return partialTicks;
        }

        /**
         * Returns read-only detached desktop geometry.
         *
         * @return read-only detached desktop geometry
         */
        public com.sbancuz.offscreen.api.animation.MotionBounds bounds() {
            check();
            return window.desktopBounds();
        }

        /**
         * Returns detached readiness/failure snapshot.
         *
         * @return detached readiness/failure snapshot
         */
        public com.sbancuz.offscreen.api.WindowStatus status() {
            check();
            return window.getStatus();
        }
    }
}
