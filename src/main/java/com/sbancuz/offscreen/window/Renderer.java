package com.sbancuz.offscreen.window;

import java.nio.ByteBuffer;

import javax.annotation.Nullable;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.config.OffscreenConfig;

import net.minecraft.client.Minecraft;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.sdl.SDLVideo;

/**
 * Draws a hosted GUI into a texture, then copies that texture to its desktop window.
 *
 * <p>
 * There are two OpenGL contexts (independent sets of graphics state). Minecraft's primary context draws the GUI into an
 * offscreen framebuffer, or FBO. The native window's secondary context then reads the shared texture and presents it.
 * Textures can be shared between these contexts; framebuffer objects themselves cannot. That is why
 * {@link #framebuffer} and {@link #presentationFramebuffer} are separate.
 *
 * <p>
 * All methods run on the client thread. The caller must select the correct context: ordinary
 * drawing/allocation/disposal use Minecraft's context; {@link #present} and {@link #disposePresentation()} use the
 * owning native window's context. Pair successful {@link #beginFrame} calls with {@link #endFrame} in a finally block.
 * This object stores one frame's saved state and is not reentrant.
 */
public final class Renderer {
    /** Creates renderer bookkeeping and selects the presentation context on the first present call. */
    public Renderer() {}

    /**
     * Creates a renderer for a shared desktop presentation context.
     *
     * @param presentationContext native presentation context
     * @param presentationCapabilities bindings for that context
     */
    Renderer(long presentationContext, GLCapabilities presentationCapabilities) {
        this.presentationContext = presentationContext;
        this.presentationCapabilities = presentationCapabilities;
    }

    /** Optional independent source image for addon foreground/background effects. */
    private com.sbancuz.offscreen.api.client.FrameImage callbackFrame;
    /** Optional matrix/tint shader resources. */
    private FrameEffects effects;
    /** Borrowed shader program; glPushAttrib alone does not restore it. */
    private int savedProgram;
    /** Native context that owns the current drawing frame. */
    private long frameContextHandle;
    /** Bindings for the current frame context. */
    private GLCapabilities frameContext;
    /** Thread that entered the current drawing frame. */
    private volatile Thread frameThread;
    /**
     * Copies a complete frame into independently owned GPU storage.
     *
     * @return owned image that must be closed on the client render thread
     */
    public com.sbancuz.offscreen.api.client.FrameImage snapshot() {
        if (framebuffer == 0)
            throw new IllegalStateException("No frame is ready");
        var image = new com.sbancuz.offscreen.api.client.FrameImage();
        try {
            image.copyFrom(framebuffer, bufferWidth, bufferHeight);
            return image;
        } catch (Throwable failure) {
            image.close();
            throw failure;
        }
    }

    /**
     * Returns last final frame texture, borrowed only while this renderer is alive.
     *
     * @return last final frame texture, borrowed only while this renderer is alive
     */
    public int texture() {
        return colorTexture;
    }

    /**
     * Copies the current image before a callback samples it while drawing into this same target.
     *
     * @return safe independent source texture
     */
    public int callbackTexture() {
        if (framebuffer == 0)
            return 0;
        if (callbackFrame == null)
            callbackFrame = new com.sbancuz.offscreen.api.client.FrameImage();
        callbackFrame.copyFrom(framebuffer, bufferWidth, bufferHeight);
        return callbackFrame.texture();
    }

    /**
     * Returns previous callback snapshot, or zero before any source was requested.
     *
     * @return previous callback snapshot, or zero before any source was requested
     */
    public int previousCallbackTexture() {
        return callbackFrame == null ? 0 : callbackFrame.texture();
    }

    /**
     * Applies optional effects without requiring a shader/font integration mod.
     *
     * @param motion exact native animation binding
     * @param caption custom-caption fraction
     */
    void effects(WindowMotion motion, float caption) {
        if (motion == null || motion.red == 255 && motion.green == 255 && motion.blue == 255)
            return;
        if (effects == null)
            effects = new FrameEffects();
        effects.apply(framebuffer, bufferWidth, bufferHeight, (float) motion.red / 255, (float) motion.green / 255,
                (float) motion.blue / 255, caption);
    }

    /** Monotonic frame budget currently selected by the window's focus state; 0 FPS is unlimited. */
    private final FrameLimiter frameLimiter = new FrameLimiter(OffscreenConfig.focusedFps);

    /** Primary-context drawing FBO; zero means no target has been allocated. */
    private int framebuffer;
    /** Secondary-context read FBO that attaches the shared color texture for copying. */
    private int presentationFramebuffer;
    /** Shared native context used to present the window. */
    private long presentationContext;
    /** Bindings for the desktop presentation context. */
    private GLCapabilities presentationCapabilities;
    /** Most recent glGetError result after presentation. */
    private int lastPresentationError;
    /** Saves Minecraft's Java-side state cache, separate from the driver's actual GL state. */
    private final GlStateSnapshot stateSnapshot = new GlStateSnapshot();
    /** Shared texture containing the finished GUI image. */
    private int colorTexture;
    /** Primary drawing target's combined depth/stencil storage. */
    private int depthStencilBuffer;

    /** Allocated drawable width in pixels; -1 means the allocation is absent. */
    private int bufferWidth = -1;
    /** Allocated drawable height in pixels; -1 means the allocation is absent. */
    private int bufferHeight = -1;

    /**
     * Returns the allocated image width, which may lag a pending native resize.
     *
     * @return allocated pixel width, or -1 without storage
     */
    public int imageWidth() {
        return bufferWidth;
    }

    /**
     * Returns the allocated image height, which may lag a pending native resize.
     *
     * @return allocated pixel height, or -1 without storage
     */
    public int imageHeight() {
        return bufferHeight;
    }

    /** Primary draw-FBO binding borrowed at the beginning of a frame. */
    private int savedFbo;
    /** Primary read-FBO binding, which may differ from the draw binding. */
    private int savedReadFbo;
    /** Previous primary-context RGBA clear color. */
    private final float[] savedClear = new float[4];
    /** Reused native buffer for reading the four color-write-mask flags. */
    private final ByteBuffer maskScratch = ByteBuffer.allocateDirect(4);

    /** Previous permission to write the red channel. */
    private boolean savedMaskR = true;
    /** Previous permission to write the green channel. */
    private boolean savedMaskG = true;
    /** Previous permission to write the blue channel. */
    private boolean savedMaskB = true;
    /** Previous permission to write the alpha channel. */
    private boolean savedMaskA = true;

    /** Requested background clear-color red component. */
    private float clearR = 0.08f;
    /** Requested background clear-color green component. */
    private float clearG = 0.09f;
    /** Requested background clear-color blue component. */
    private float clearB = 0.11f;
    /** Requested background clear-color alpha component. */
    private float clearA = 1f;

    /** Optional custom background drawing performed after clearing the target. */
    private @Nullable Runnable background;

    /**
     * Claims the next frame slot using a monotonic nanosecond clock. A capped frame advances the deadline; an unlimited
     * rate permits every call. Actual drawing speed also depends on Minecraft's render loop and hardware.
     *
     * @return true when the caller should draw now, false when rate-limited
     */
    public boolean isTimeToRender() {
        return frameLimiter.isTimeToRender(System.nanoTime());
    }

    /**
     * Selects the focused or background frame budget from configuration. A rate change resets the deadline so the next
     * frame need not wait.
     *
     * @param focused whether the owning native window has input focus
     */
    public void setFocused(boolean focused) {
        setFrameRateLimit(focused ? OffscreenConfig.focusedFps : OffscreenConfig.unfocusedFps);
    }

    /**
     * Applies a frame limit to the next render attempt.
     *
     * @param fps positive frame cap, or zero for unlimited
     */
    void setFrameRateLimit(int fps) {
        frameLimiter.setFps(fps);
    }

    /**
     * Stores the next frame's clear color; no OpenGL calls occur here.
     *
     * @param r red, normally in the range 0 to 1
     * @param g green, normally in the range 0 to 1
     * @param b blue, normally in the range 0 to 1
     * @param a alpha, normally in the range 0 to 1
     */
    public void setClearColor(final float r, final float g, final float b, final float a) {
        clearR = r;
        clearG = g;
        clearB = b;
        clearA = a;
    }

    /**
     * Unpacks four color bytes and normalizes them to floating-point components.
     *
     * @param argb packed {@code 0xAARRGGBB} clear color
     * @see #setClearColor(float, float, float, float)
     */
    public void setClearColor(final int argb) {
        setClearColor(((argb >> 16) & 0xFF) / 255f, ((argb >> 8) & 0xFF) / 255f, (argb & 0xFF) / 255f,
                ((argb >>> 24) & 0xFF) / 255f);
    }

    /**
     * Replaces the optional drawing callback behind the GUI. It runs after clearing but before the standard GUI
     * projection is installed; custom rendering must establish any projection/state it needs.
     *
     * @param background callback, or null to draw only the clear color
     */
    public void setBackground(final @Nullable Runnable background) {
        this.background = background;
    }

    /**
     * Borrows primary-context state and prepares the allocated target for GUI drawing. Call {@link #ensureCorrectSize}
     * with the drawable dimensions first, and proceed only if it returns true. Keep Minecraft's context current. A
     * background-callback failure restores the borrowed state before propagating; after a normal return, the caller
     * must invoke {@link #endFrame}.
     *
     * @param width target width in drawable pixels
     * @param height target height in drawable pixels
     * @param guiWidth width in Minecraft's scaled GUI units
     * @param guiHeight height in Minecraft's scaled GUI units
     */
    public void beginFrame(final int width, final int height, final int guiWidth, final int guiHeight) {
        // Save Minecraft's cached beliefs as well as the driver's legacy state.
        // Restoring GL alone would leave the cache describing the detached GUI.
        if (frameThread != null)
            throw new IllegalStateException("A frame is already active");

        long contextHandle = SDLVideo.SDL_GL_GetCurrentContext();
        if (contextHandle == 0L)
            throw new IllegalStateException("A frame requires a current SDL OpenGL context");

        GLCapabilities context = GL.getCapabilities();
        stateSnapshot.capture();
        frameContextHandle = contextHandle;
        frameContext = context;
        frameThread = Thread.currentThread();
        savedProgram = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_CURRENT_PROGRAM);
        org.lwjgl.opengl.GL20.glUseProgram(0);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        savedFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        savedReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, savedClear);
        maskScratch.clear();
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, maskScratch);
        savedMaskR = maskScratch.get(0) != 0;
        savedMaskG = maskScratch.get(1) != 0;
        savedMaskB = maskScratch.get(2) != 0;
        savedMaskA = maskScratch.get(3) != 0;

        // Clearing must reach every pixel/channel, regardless of the main game's
        // current clipping rectangle, depth mask, or stencil mask.
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glViewport(0, 0, width, height);
        GL11.glClearColor(clearR, clearG, clearB, clearA);
        net.minecraft.client.renderer.GlStateManager.colorMask(true, true, true, true);
        net.minecraft.client.renderer.GlStateManager.depthMask(true);
        GL11.glStencilMask(-1);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);

        if (background != null) {
            try {
                background.run();
            } catch (RuntimeException | Error failure) {
                try {
                    endFrame(Minecraft.getMinecraft());
                } catch (RuntimeException | Error cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                throw failure;
            }
        }

        // Preserve the background alpha while widgets draw their ordinary RGB colors.
        net.minecraft.client.renderer.GlStateManager.colorMask(true, true, true, false);

        net.minecraft.client.renderer.GlStateManager.disableBlend();
        net.minecraft.client.renderer.GlStateManager.disableLighting();
        net.minecraft.client.renderer.GlStateManager.disableDepth();
        net.minecraft.client.renderer.GlStateManager.enableTexture2D();
        net.minecraft.client.renderer.GlStateManager.color(1f, 1f, 1f, 1f);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        // Top-left becomes (0,0), with Y increasing downward as Minecraft GUIs expect.
        GL11.glOrtho(0, guiWidth, guiHeight, 0, 1000D, 3000D);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();

        GL11.glTranslatef(0f, 0f, -2000f);
    }

    /**
     * Restores clear-only content opacity after a framework has drawn. Some UI libraries enable alpha writes
     * internally, so the initial color mask alone cannot protect the window's configured transparency. RGB pixels are
     * untouched, and a custom background retains control of its own per-pixel alpha.
     *
     * @param contentHeight framebuffer pixels below the optional caption
     * @param opaque whether to write fully opaque alpha regardless of the background
     */
    void finishContent(int contentHeight, boolean opaque) {
        if (framebuffer == 0 || (!opaque && (background != null || clearA >= 1)))
            return;
        int previous = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_SCISSOR_BIT);
        try {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL11.glColorMask(false, false, false, true);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(0, 0, bufferWidth, Math.clamp(contentHeight, 0, bufferHeight));
            GL11.glClearColor(0, 0, 0, opaque ? 1 : clearA);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previous);
            GL11.glPopAttrib();
        }
    }

    /**
     * Returns primary-context graphics state after one successful frame entry. The explicit snapshot also repairs
     * Minecraft's cached state so its next draw does not skip a necessary driver call based on stale cached values.
     *
     * @param mc client whose display dimensions describe the outer viewport
     */
    public void endFrame(final Minecraft mc) {
        if (Thread.currentThread() != frameThread || SDLVideo.SDL_GL_GetCurrentContext() != frameContextHandle
                || GL.getCapabilities() != frameContext)
            throw new IllegalStateException("A frame must end on its owning thread and GL context");

        try {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, savedFbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, savedReadFbo);
            GL11.glViewport(0, 0, mc.displayWidth, mc.displayHeight);
            net.minecraft.client.renderer.GlStateManager.colorMask(savedMaskR, savedMaskG, savedMaskB, savedMaskA);
            GL11.glClearColor(savedClear[0], savedClear[1], savedClear[2], savedClear[3]);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            org.lwjgl.opengl.GL20.glUseProgram(savedProgram);
            stateSnapshot.restore();
        } finally {
            frameContextHandle = 0L;
            frameContext = null;
            frameThread = null;
        }
    }

    /**
     * Copies the shared image onto the native window's default framebuffer. The owning secondary context must already
     * be current. This does not swap the native window buffers; the caller does that after this method returns. A GL
     * error is logged and produces a conspicuous magenta fallback frame.
     *
     * @param pixelWidth current destination drawable width; clamped to at least one
     * @param pixelHeight current destination drawable height; clamped to at least one
     */
    public void present(int pixelWidth, int pixelHeight) {
        requirePresentationContext();
        // FBO names are context-local. Only attach the shared texture to an FBO
        // created here; never bind the primary context's drawing FBO in this context.
        if (presentationFramebuffer == 0)
            presentationFramebuffer = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, presentationFramebuffer);
        GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D,
                colorTexture, 0);
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, 0);
        final int dw = Math.max(pixelWidth, 1);
        final int dh = Math.max(pixelHeight, 1);
        GL11.glViewport(0, 0, dw, dh);
        GL32C.glBlitFramebuffer(0, 0, bufferWidth, bufferHeight, 0, 0, dw, dh, GL11.GL_COLOR_BUFFER_BIT,
                GL11.GL_LINEAR);
        int err = GL11.glGetError();
        lastPresentationError = err;
        if (err != GL11.GL_NO_ERROR) {
            Offscreen.LOG.warn("[Offscreen] present blit GL error 0x{} fbo={} src={}x{} dst={}x{}",
                    Integer.toHexString(err), framebuffer, bufferWidth, bufferHeight, dw, dh);
            GL11.glClearColor(1f, 0f, 1f, 1f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        }
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, 0);
        GL11.glFlush();
    }

    /**
     * Returns the last presentation's driver status.
     *
     * @return last OpenGL error code, or zero for GL_NO_ERROR
     */
    int lastPresentationError() {
        return lastPresentationError;
    }

    /**
     * Reads one pixel from the primary target for runtime assertions. Readback can stall the GPU and is not intended
     * for the normal frame loop. The previous read-FBO binding is restored even if readback fails.
     *
     * @param x valid framebuffer pixel X
     * @param y valid framebuffer pixel Y, measured from OpenGL's bottom edge
     * @return packed RGB value; alpha is discarded
     */
    int readPixel(int x, int y) {
        int saved = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        ByteBuffer pixel = ByteBuffer.allocateDirect(4);
        try {
            GL11.glReadPixels(x, y, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
            return (pixel.get(0) & 255) << 16 | (pixel.get(1) & 255) << 8 | (pixel.get(2) & 255);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, saved);
        }
    }

    /**
     * Returns a borrowed primary-context FBO name; callers must not delete it.
     *
     * @return drawing framebuffer ID, or zero before allocation/after disposal
     */
    public int fbo() {
        return framebuffer;
    }

    /**
     * Reuses or reallocates the primary-context color/depth/stencil render target. Old storage is discarded on resize.
     * The current draw/read framebuffer, renderbuffer, and 2D texture bindings are restored after allocation attempts.
     *
     * @param width requested positive drawable width in pixels
     * @param height requested positive drawable height in pixels
     * @return true for a complete matching target; false for invalid dimensions or an incomplete framebuffer
     */
    public boolean ensureCorrectSize(int width, int height) {
        if (width <= 0 || height <= 0)
            return false;
        if (bufferWidth == width && bufferHeight == height && framebuffer != 0)
            return true;
        resetGLContext();

        bufferWidth = width;
        bufferHeight = height;

        final int drawFboToRestore = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        final int readFboToRestore = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        final int renderbufferToRestore = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        final int textureToRestore = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            colorTexture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, colorTexture);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_SRGB8_ALPHA8, width, height, 0, GL12.GL_BGRA,
                    GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);

            framebuffer = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D,
                    colorTexture, 0);
            depthStencilBuffer = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depthStencilBuffer);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, width, height);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER,
                    depthStencilBuffer);

            // Allocation alone is not enough: all attachments must form a usable target.
            final int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                Offscreen.LOG.error("[Offscreen] offscreen framebuffer incomplete: {}", status);
                resetGLContext();
                return false;
            }
            return true;
        } finally {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFboToRestore);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFboToRestore);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbufferToRestore);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureToRestore);
        }
    }

    /**
     * Deletes primary-context drawing resources. Repeated calls are harmless. Secondary-context presentation resources
     * require {@link #disposePresentation()}.
     */
    public void dispose() {
        try {
            if (callbackFrame != null) {
                callbackFrame.close();
                callbackFrame = null;
            }
        } finally {
            try {
                if (effects != null) {
                    effects.close();
                    effects = null;
                }
            } finally {
                resetGLContext();
            }
        }
    }

    /**
     * Deletes the presentation FBO while its owning secondary context is current. Call before destroying that native
     * context; repeated calls are harmless.
     */
    public void disposePresentation() {
        if (presentationFramebuffer != 0) {
            requirePresentationContext();
            GL30C.glDeleteFramebuffers(presentationFramebuffer);
            presentationFramebuffer = 0;
        }
    }

    /** Checks that the expected desktop context is current before presentation. */
    private void requirePresentationContext() {
        long current = SDLVideo.SDL_GL_GetCurrentContext();
        if (presentationContext == 0L && current != 0L) {
            presentationCapabilities = GL.getCapabilities();
            presentationContext = current;
            return;
        }
        if (current == 0L || current != presentationContext || GL.getCapabilities() != presentationCapabilities)
            throw new IllegalStateException("Presentation requires its owning SDL OpenGL context");
    }

    /**
     * Deletes owned drawing objects and marks their size unknown in the primary context. The historical name refers to
     * renderer resources, not destruction of the GL context.
     */
    private void resetGLContext() {
        if (framebuffer != 0) {
            GL30.glDeleteFramebuffers(framebuffer);
            framebuffer = 0;
        }
        if (colorTexture != 0) {
            GL11.glDeleteTextures(colorTexture);
            colorTexture = 0;
        }
        if (depthStencilBuffer != 0) {
            GL30.glDeleteRenderbuffers(depthStencilBuffer);
            depthStencilBuffer = 0;
        }
        bufferWidth = -1;
        bufferHeight = -1;
    }
}
