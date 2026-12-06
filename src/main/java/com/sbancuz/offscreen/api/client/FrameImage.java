package com.sbancuz.offscreen.api.client;

import com.sbancuz.offscreen.window.RenderGuard;

import net.minecraft.client.renderer.GlStateManager;

import org.lwjgl.opengl.*;

/** Independent GPU copy of a rendered frame. Closing it releases its texture and framebuffer. */
public final class FrameImage implements AutoCloseable {
    /** Primary-context framebuffer and shared texture. */
    private int framebuffer, texture;
    /** Pixel storage dimensions. */
    private int width, height;
    /** One-way lifetime guard. */
    private boolean closed;
    /** Reused upload storage; workers never access this client-owned buffer. */
    private java.nio.ByteBuffer uploadBytes;
    /** Allocates only bookkeeping; native storage is allocated on first copy/render. */
    public FrameImage() {}

    /**
     * Uploads a CPU image into this owned texture, preserving framebuffer orientation and outside GL state.
     *
     * @param image immutable decoded image
     */
    public void upload(java.awt.image.BufferedImage image) {
        size(image.getWidth(), image.getHeight());
        int capacity = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        if (uploadBytes == null || uploadBytes.capacity() < capacity)
            uploadBytes = org.lwjgl.BufferUtils.createByteBuffer(capacity);
        uploadBytes.clear();
        for (int y = height - 1; y >= 0; y--)
            for (int x = 0; x < width; x++) {
                int pixel = image.getRGB(x, y);
                uploadBytes.put((byte) (pixel >>> 16)).put((byte) (pixel >>> 8)).put((byte) pixel)
                        .put((byte) (pixel >>> 24));
            }
        uploadBytes.flip();
        try (RenderGuard guard = new RenderGuard()) {
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            GlStateManager.bindTexture(texture);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE,
                    uploadBytes);
        }
    }

    /**
     * Creates/resizes storage in Minecraft's GL context, preserving outside state.
     *
     * @param width positive pixel width
     * @param height positive pixel height
     */
    public void size(int width, int height) {
        if (closed)
            throw new IllegalStateException("Frame image disposed");
        if (width <= 0 || height <= 0 || width > GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE)
                || height > GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE))
            throw new IllegalArgumentException("Frame dimensions exceed native texture limits");
        if (this.width == width && this.height == height)
            return;
        try (RenderGuard guard = new RenderGuard()) {
            if (framebuffer != 0)
                GL30.glDeleteFramebuffers(framebuffer);
            if (texture != 0)
                GlStateManager.deleteTexture(texture);
            framebuffer = texture = 0;
            this.width = width;
            this.height = height;
            texture = GL11.glGenTextures();
            GlStateManager.bindTexture(texture);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA,
                    GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            framebuffer = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
            if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Frame image framebuffer incomplete");
        } catch (RuntimeException | Error failure) {
            if (framebuffer != 0)
                GL30.glDeleteFramebuffers(framebuffer);
            if (texture != 0)
                GlStateManager.deleteTexture(texture);
            framebuffer = texture = 0;
            this.width = this.height = 0;
            throw failure;
        }
    }

    /**
     * Copies a source framebuffer into independent storage, avoiding texture feedback during shaders.
     *
     * @param source primary-context framebuffer
     * @param width source pixel width
     * @param height source pixel height
     */
    public void copyFrom(int source, int width, int height) {
        size(width, height);
        try (RenderGuard guard = new RenderGuard()) {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        }
    }

    /**
     * Returns borrowed texture id; never delete it outside this owner.
     *
     * @return borrowed texture id; never delete it outside this owner
     */
    public int texture() {
        if (closed)
            throw new IllegalStateException("Frame image disposed");
        return texture;
    }

    /**
     * Returns pixel width.
     *
     * @return pixel width
     */
    public int width() {
        return width;
    }

    /**
     * Returns pixel height.
     *
     * @return pixel height
     */
    public int height() {
        return height;
    }

    /**
     * Returns primary-context render target for an explicitly scoped layer callback.
     *
     * @return primary-context render target for an explicitly scoped layer callback
     */
    public int framebuffer() {
        if (closed)
            throw new IllegalStateException("Frame image disposed");
        return framebuffer;
    }

    /**
     * Draws the snapshot in the caller's existing GUI projection, with correct framebuffer texture orientation.
     *
     * @param x left
     * @param y top
     * @param width drawn width
     * @param height drawn height
     * @param red red multiplier
     * @param green green multiplier
     * @param blue blue multiplier
     * @param opacity alpha multiplier
     */
    public void draw(double x, double y, double width, double height, float red, float green, float blue,
            float opacity) {
        draw(x, y, width, height, red, green, blue, opacity, true);
    }

    /**
     * Copies snapshot RGBA into the destination without alpha compositing.
     *
     * @param x left
     * @param y top
     * @param width output width
     * @param height output height
     */
    public void drawReplace(double x, double y, double width, double height) {
        draw(x, y, width, height, 1, 1, 1, 1, false);
    }

    /**
     * Draws the image in the caller’s current GUI projection.
     *
     * @param x left
     * @param y top
     * @param width output width
     * @param height output height
     * @param red red multiplier
     * @param green green multiplier
     * @param blue blue multiplier
     * @param opacity opacity
     * @param blend composite rather than replace RGBA
     */
    private void draw(double x, double y, double width, double height, float red, float green, float blue,
            float opacity, boolean blend) {
        if (closed || texture == 0)
            return;
        try (RenderGuard guard = new RenderGuard()) {
            GL20.glUseProgram(0);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            GlStateManager.enableTexture2D();
            GlStateManager.colorMask(true, true, true, true);
            if (blend)
                GlStateManager.enableBlend();
            else
                GlStateManager.disableBlend();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                    GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.bindTexture(texture);
            GlStateManager.color(red, green, blue, opacity);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2d(0, 1);
            GL11.glVertex2d(x, y);
            GL11.glTexCoord2d(0, 0);
            GL11.glVertex2d(x, y + height);
            GL11.glTexCoord2d(1, 0);
            GL11.glVertex2d(x + width, y + height);
            GL11.glTexCoord2d(1, 1);
            GL11.glVertex2d(x + width, y);
            GL11.glEnd();
        }
    }

    /** Deletes only this image's GPU objects in Minecraft's context; repeat closure is harmless. */
    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        uploadBytes = null;
        if (framebuffer != 0) {
            GL30.glDeleteFramebuffers(framebuffer);
            framebuffer = 0;
        }
        if (texture != 0) {
            GlStateManager.deleteTexture(texture);
            texture = 0;
        }
    }
}
