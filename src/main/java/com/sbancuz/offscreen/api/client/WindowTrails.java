package com.sbancuz.offscreen.api.client;

import java.util.*;

import com.sbancuz.offscreen.api.*;
import com.sbancuz.offscreen.api.animation.*;
import com.sbancuz.offscreen.integration.vanilla.VanillaUI;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.gui.GuiScreen;

/** Visual-only native child snapshots. They never duplicate a server container, inventory or script screen. */
public final class WindowTrails {
    /** Explicit per-owner cap prevents a fast action loop creating unlimited native windows. */
    private static final int MAX_CHILDREN = 32;
    /** Live owned children; weak keys do not extend the source window's lifetime. */
    private static final Map<Window, List<Child>> CHILDREN = new WeakHashMap<>();
    /** Utility class. */
    private WindowTrails() {}

    /**
     * Creates a non-focusable borderless snapshot at the source's current position and fades it out. Call
     * context.flush() before this action if position/tint were just changed in the same sample.
     *
     * @param source current source window
     * @param width logical child width
     * @param height logical child height
     * @param rgb child tint
     * @param seconds finite positive lifetime
     * @return owned child handle; retain it through an animation context or close it yourself
     */
    public static Child spawn(Window source, int width, int height, int rgb, double seconds) {
        if (width <= 0 || height <= 0 || !Double.isFinite(seconds) || seconds <= 0)
            throw new IllegalArgumentException("Trail size/lifetime must be positive and finite");
        List<Child> children = CHILDREN.computeIfAbsent(source, k -> new ArrayList<>());
        if (children.size() >= MAX_CHILDREN)
            throw new IllegalStateException("At most 32 trail windows may belong to one source");
        FrameImage image = source.snapshot();
        Window child = null;
        Child handle = null;
        try {
            var area = source.desktopBounds();
            child = Window.hidden("Window trail", WindowChrome.defaults().titleBar(false).resizable(false), false);
            child.ownVisual(image);
            child.setUI(new VanillaUI(new GuiScreen() {
                @Override
                public void drawScreen(int x, int y, float partial) {
                    image.drawReplace(0, 0, this.width, this.height);
                }
            }));
            child.resize(width, height);
            child.position((int) area.x(), (int) area.y());
            handle = new Child(source, child);
            Child ownedHandle = handle;
            children.add(handle);
            source.ownVisual(handle);
            child.animations()
                    .play("trail",
                            Timeline.sequence(Motions.colorTo(rgb, 0, Easing.LINEAR),
                                    Motions.fadeTo(0, seconds, Easing.SINE.out())))
                    .whenFinished(result -> ownedHandle.close());
            child.tryRenderFrame();
            child.show();
            return handle;
        } catch (RuntimeException | Error failure) {
            if (handle != null)
                handle.close();
            else if (child != null)
                child.destroy();
            else
                image.close();
            throw failure;
        }
    }
    /** Exact visual child identity, with idempotent force cleanup. */
    public static final class Child implements AutoCloseable {
        /** Source used only for ownership removal. */
        private final Window source;
        /** Exact visual-only native owner. */
        private final Window child;
        /** Cleanup guard. */
        private boolean closed;
        /**
         * Retains one visual-only child and its source identity.
         *
         * @param source source identity
         * @param child native child
         */
        private Child(Window source, Window child) {
            this.source = source;
            this.child = child;
        }

        /**
         * Returns visual native handle, possibly already closed.
         *
         * @return visual native handle, possibly already closed
         */
        public Window window() {
            return child;
        }

        /** Immediately closes this exact visual, even if its source timeline was cancelled. */
        @Override
        public void close() {
            if (closed)
                return;
            closed = true;
            try {
                child.destroy();
            } finally {
                source.releaseVisual(this);
                List<Child> children = CHILDREN.get(source);
                if (children != null) {
                    children.remove(this);
                    if (children.isEmpty())
                        CHILDREN.remove(source);
                }
            }
        }
    }
}
