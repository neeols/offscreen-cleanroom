package com.sbancuz.offscreen.window;

import org.lwjgl.opengl.*;
import org.lwjgl.sdl.SDLVideo;

/** Client-thread GL/cache guard for addon drawing, including shader and framebuffer bindings. */
public final class RenderGuard implements AutoCloseable {
    /** Java-side Minecraft cache snapshot. */
    private final GlStateSnapshot cache = new GlStateSnapshot();
    /** Thread that captured the OpenGL state. */
    private final Thread owner = Thread.currentThread();
    /** Native context whose state was saved. */
    private final long contextHandle;
    /** LWJGL bindings for the saved context. */
    private final GLCapabilities context;
    /** Borrowed shader, framebuffer, renderbuffer and matrix-mode identities. */
    private final int program, draw, read, renderbuffer, mode, activeTexture;
    /** Pixel-transfer state is client state and is not covered by glPushAttrib. */
    private final int unpackBuffer, unpackAlignment, unpackRowLength, unpackSkipPixels, unpackSkipRows;
    /** Explicit matrix copies avoid the very small compatibility-profile projection stack. */
    private final java.nio.FloatBuffer projection = org.lwjgl.BufferUtils.createFloatBuffer(16),
            modelview = org.lwjgl.BufferUtils.createFloatBuffer(16);
    /** One-way release guard. */
    private boolean closed;
    /** Captures current state without changing the current GL context or world projection. */
    public RenderGuard() {
        contextHandle = SDLVideo.SDL_GL_GetCurrentContext();
        if (contextHandle == 0L)
            throw new IllegalStateException("RenderGuard requires a current SDL OpenGL context");
        context = GL.getCapabilities();
        program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        renderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        unpackAlignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        unpackRowLength = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        unpackSkipPixels = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        unpackSkipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        cache.capture();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glGetFloatv(GL11.GL_PROJECTION_MATRIX, projection);
        GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX, modelview);
    }

    /**
     * Restores borrowed state even when an addon callback failed; this does not repair unbalanced addon matrix pushes.
     */
    @Override
    public void close() {
        if (closed)
            return;
        if (Thread.currentThread() != owner || SDLVideo.SDL_GL_GetCurrentContext() != contextHandle
                || GL.getCapabilities() != context)
            throw new IllegalStateException("RenderGuard must close on its owning thread and GL context");
        closed = true;
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
        GL20.glUseProgram(program);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadMatrixf(modelview);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadMatrixf(projection);
        GL11.glPopAttrib();
        GL13.glActiveTexture(activeTexture);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, unpackAlignment);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, unpackRowLength);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, unpackSkipPixels);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, unpackSkipRows);
        GL11.glMatrixMode(mode);
        cache.restore();
    }
}
