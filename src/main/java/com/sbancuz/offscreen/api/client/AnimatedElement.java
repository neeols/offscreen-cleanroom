package com.sbancuz.offscreen.api.client;

import java.util.*;
import java.util.function.*;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.animation.*;
import com.sbancuz.offscreen.window.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;

import org.lwjgl.opengl.*;

/**
 * Independent render/input layer for any authored element: text, icon, button, tab, panel or a complete subtree. Each
 * instance owns its timeline and optional GPU image. Draw local content through render(), and route input through
 * localPoint()/contains(); these invert the same scale/rotation used for drawing. This adapter does not intercept
 * another mod's private painting/input methods automatically.
 */
public final class AnimatedElement implements AnimationTarget, AutoCloseable {
    /** Mutable values belong only to this live element. */
    private final double[] values = new double[Channel.values().length];
    /** Owner-thread timeline player. */
    private final Animator animator = new Animator(this);
    /** Element-local framebuffer. */
    private final FrameImage image = new FrameImage();
    /** Optional RGB tint shader. */
    private FrameEffects effects;
    /** Optional original-coordinate clipping rectangle. */
    private MotionBounds clip;
    /** One-way lifetime guard. */
    private boolean closed;
    /** Retained callback/native failure. */
    private Throwable failure;
    /**
     * Creates a local layer without allocating GPU resources.
     *
     * @param x parent-relative x
     * @param y parent-relative y
     * @param width positive GUI width
     * @param height positive GUI height
     */
    public AnimatedElement(double x, double y, double width, double height) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)
                || width <= 0 || height <= 0)
            throw new IllegalArgumentException("Element geometry must be finite and nonempty");
        values[Channel.X.ordinal()] = x;
        values[Channel.Y.ordinal()] = y;
        values[Channel.WIDTH.ordinal()] = width;
        values[Channel.HEIGHT.ordinal()] = height;
        values[Channel.OPACITY.ordinal()] = values[Channel.SCALE_X.ordinal()] = values[Channel.SCALE_Y.ordinal()] = 1;
        values[Channel.RED.ordinal()] = values[Channel.GREEN.ordinal()] = values[Channel.BLUE.ordinal()] = 255;
    }

    /**
     * Returns independent per-element animation owner.
     *
     * @return independent per-element animation owner
     */
    public Animator animations() {
        check();
        return animator;
    }

    /**
     * Returns true while this exact layer is usable.
     *
     * @return true while this exact layer is usable
     */
    @Override
    public boolean alive() {
        return !closed;
    }

    /**
     * Reads a named animation property.
     *
     * @param channel property
     * @return current numeric value
     */
    @Override
    public double read(Channel channel) {
        check();
        return values[channel.ordinal()];
    }

    /**
     * Writes a finite value to a named animation property.
     *
     * @param channel property
     * @param value finite value
     */
    @Override
    public void write(Channel channel, double value) {
        check();
        if (!Double.isFinite(value))
            throw new IllegalArgumentException("Element value is non-finite");
        values[channel.ordinal()] = switch (channel) {
            case WIDTH, HEIGHT -> Math.max(1, value);
            case OPACITY, EFFECT_PROGRESS -> Math.max(0, Math.min(1, value));
            case RED, GREEN, BLUE -> Math.max(0, Math.min(255, value));
            default -> value;
        };
    }

    /**
     * Sets the parent-coordinate clipping boundary.
     *
     * @param clip optional parent-coordinate clip; null removes it
     */
    public void clip(MotionBounds clip) {
        check();
        this.clip = clip;
    }

    /**
     * Returns retained callback/native failure, or null.
     *
     * @return retained callback/native failure, or null
     */
    public Throwable failure() {
        return failure;
    }

    /**
     * Returns current untransformed destination rectangle.
     *
     * @return current untransformed destination rectangle
     */
    public MotionBounds bounds() {
        check();
        return new MotionBounds(read(Channel.X), read(Channel.Y), read(Channel.WIDTH), read(Channel.HEIGHT));
    }

    /**
     * Maps a parent pointer position into the transformed element.
     *
     * @param x parent pointer x
     * @param y parent pointer y
     * @return local pointer obtained by inverse rotation and scale
     */
    public Point localPoint(double x, double y) {
        check();
        double w = read(Channel.WIDTH), h = read(Channel.HEIGHT), sx = read(Channel.SCALE_X),
                sy = read(Channel.SCALE_Y);
        if (sx == 0 || sy == 0)
            return new Point(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
        double px = x - read(Channel.X) - w / 2, py = y - read(Channel.Y) - h / 2,
                angle = Math.toRadians(-read(Channel.ROTATION)), rx = px * Math.cos(angle) - py * Math.sin(angle),
                ry = px * Math.sin(angle) + py * Math.cos(angle);
        return new Point(rx / sx + w / 2, ry / sy + h / 2);
    }

    /**
     * Performs inverse-transformed, clipped hit testing.
     *
     * @param x parent pointer x
     * @param y parent pointer y
     * @return whether the visible transformed element contains the point
     */
    public boolean contains(double x, double y) {
        if (closed || read(Channel.OPACITY) <= 0)
            return false;
        if (clip != null
                && (x < clip.x() || y < clip.y() || x >= clip.x() + clip.width() || y >= clip.y() + clip.height()))
            return false;
        Point p = localPoint(x, y);
        return p.x >= 0 && p.y >= 0 && p.x < read(Channel.WIDTH) && p.y < read(Channel.HEIGHT);
    }

    /**
     * Draws a local subtree into an owned layer, then applies its independent transforms and effects.
     *
     * @param pointerX parent-space pointer x
     * @param pointerY parent-space pointer y
     * @param partialTicks interpolation
     * @param paint borrowed local drawing callback
     * @return true on success; failure closes only this layer and is retained by failure()
     */
    public boolean render(double pointerX, double pointerY, float partialTicks, Consumer<Context> paint) {
        if (closed)
            return false;
        animator.update();
        if (closed)
            return false;
        Context context = new Context(pointerX, pointerY, partialTicks);
        try (RenderGuard outer = new RenderGuard()) {
            double w = read(Channel.WIDTH), h = read(Channel.HEIGHT);
            int[] viewport = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            Minecraft mc = Minecraft.getMinecraft();
            int guiW = mc.currentScreen == null ? new ScaledResolution(mc).getScaledWidth() : mc.currentScreen.width,
                    guiH = mc.currentScreen == null
                            ? new ScaledResolution(mc).getScaledHeight()
                            : mc.currentScreen.height;
            image.size(Math.max(1, (int) Math.ceil(w * viewport[2] / Math.max(1, guiW))),
                    Math.max(1, (int) Math.ceil(h * viewport[3] / Math.max(1, guiH))));
            try (RenderGuard local = new RenderGuard()) {
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, image.framebuffer());
                GL11.glViewport(0, 0, image.width(), image.height());
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GlStateManager.colorMask(true, true, true, true);
                GL11.glClearColor(0, 0, 0, 0);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                GL20.glUseProgram(0);
                GlStateManager.disableDepth();
                GlStateManager.enableBlend();
                GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                        GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glLoadIdentity();
                GL11.glOrtho(0, w, h, 0, 1000, 3000);
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glLoadIdentity();
                GL11.glTranslated(0, 0, -2000);
                paint.accept(context);
                if (read(Channel.RED) != 255 || read(Channel.GREEN) != 255 || read(Channel.BLUE) != 255) {
                    if (effects == null)
                        effects = new FrameEffects();
                    effects.apply(image.framebuffer(), image.width(), image.height(), (float) read(Channel.RED) / 255,
                            (float) read(Channel.GREEN) / 255, (float) read(Channel.BLUE) / 255, 0);
                }
            }
            if (clip != null) {
                boolean inherited = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
                int[] parent = new int[4];
                GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, parent);
                int left = viewport[0] + (int) (clip.x() * viewport[2] / Math.max(1, guiW));
                int bottom = viewport[1] + viewport[3]
                        - (int) ((clip.y() + clip.height()) * viewport[3] / Math.max(1, guiH));
                int right = left + Math.max(0, (int) (clip.width() * viewport[2] / Math.max(1, guiW)));
                int top = bottom + Math.max(0, (int) (clip.height() * viewport[3] / Math.max(1, guiH)));
                if (inherited) {
                    left = Math.max(left, parent[0]);
                    bottom = Math.max(bottom, parent[1]);
                    right = Math.min(right, parent[0] + parent[2]);
                    top = Math.min(top, parent[1] + parent[3]);
                }
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
                GL11.glScissor(left, bottom, Math.max(0, right - left), Math.max(0, top - bottom));
            }
            GlStateManager.translate(read(Channel.X) + w / 2, read(Channel.Y) + h / 2, 0);
            GlStateManager.rotate((float) read(Channel.ROTATION), 0, 0, 1);
            GlStateManager.scale(read(Channel.SCALE_X), read(Channel.SCALE_Y), 1);
            image.draw(-w / 2, -h / 2, w, h, 1, 1, 1, (float) read(Channel.OPACITY));
            return true;
        } catch (Throwable error) {
            failure = error;
            Offscreen.LOG.error("[Offscreen] animated element failed", error);
            close();
            return false;
        } finally {
            context.active = false;
        }
    }

    /** Rejects access to disposed elements. */
    private void check() {
        if (closed)
            throw new IllegalStateException("Animated element disposed");
    }

    /** Cancels tracks and deletes only this layer's resources; every cleanup is attempted. */
    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        try {
            animator.close();
        } finally {
            try {
                image.close();
            } finally {
                if (effects != null) {
                    effects.close();
                    effects = null;
                }
            }
        }
    }
    /**
     * Stores detached local pointer coordinates.
     *
     * @param x local x
     * @param y local y
     */
    public record Point(double x, double y) {
    }

    /** Borrowed element-local drawing/input metadata. */
    public final class Context {
        /** Parent pointer sample. */
        private final double x, y;
        /** Interpolation sample. */
        private final float partial;
        /** Borrow guard. */
        private boolean active = true;
        /**
         * Retains metadata for one borrowed callback.
         *
         * @param x parent x
         * @param y parent y
         * @param partial interpolation
         */
        private Context(double x, double y, float partial) {
            this.x = x;
            this.y = y;
            this.partial = partial;
        }

        /** Rejects stale callbacks. */
        private void checkContext() {
            check();
            if (!active)
                throw new IllegalStateException("Element draw context expired");
        }

        /**
         * Returns local pointer x.
         *
         * @return local pointer x
         */
        public double mouseX() {
            checkContext();
            return localPoint(x, y).x;
        }

        /**
         * Returns local pointer y.
         *
         * @return local pointer y
         */
        public double mouseY() {
            checkContext();
            return localPoint(x, y).y;
        }

        /**
         * Returns current local width.
         *
         * @return current local width
         */
        public double width() {
            checkContext();
            return read(Channel.WIDTH);
        }

        /**
         * Returns current local height.
         *
         * @return current local height
         */
        public double height() {
            checkContext();
            return read(Channel.HEIGHT);
        }

        /**
         * Returns whether the parent pointer is inside this transformed/clipped element.
         *
         * @return whether the parent pointer is inside this transformed/clipped element
         */
        public boolean hovered() {
            checkContext();
            return contains(x, y);
        }

        /**
         * Returns interpolation fraction.
         *
         * @return interpolation fraction
         */
        public float partialTicks() {
            checkContext();
            return partial;
        }
    }
}
