package com.sbancuz.offscreen.window;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.function.IntSupplier;

import javax.annotation.Nullable;

import com.cleanroommc.lwjgly.LWJGLY;
import com.cleanroommc.lwjgly.rt.Scancodes;
import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.api.WindowChrome;
import com.sbancuz.offscreen.api.WindowStatus;
import com.sbancuz.offscreen.core.Driver;
import com.sbancuz.offscreen.core.SessionRegistry;
import com.sbancuz.offscreen.mixins.early.MinecraftAccessor;
import com.sbancuz.offscreen.window.input.FrameEvent;
import com.sbancuz.offscreen.window.input.InputRouter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiInventory;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLKeycode;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_CommonEvent;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.MemoryUtil;

import lombok.Getter;
import lombok.Setter;
import lombok.SneakyThrows;

/**
 * Owns one resizable SDL desktop window and its hosted Minecraft screen stack.
 *
 * <p>
 * The native handle, shared graphics context, input queue, and GUI adapters all belong to this object. Creation and
 * lifecycle operations run on Minecraft's main client thread. The synchronized capture/drain methods protect the event
 * buffers; they do not make arbitrary window operations safe from other threads.
 *
 * <p>
 * Three sizes coexist: SDL logical coordinates describe desktop input/window size; drawable pixels describe the actual
 * framebuffer on a high-density display; GUI units describe Minecraft's scaled widgets. Keep conversions explicit when
 * adding input or rendering features. Drawing happens in Minecraft's context, presentation in this window's context,
 * and the outer rendering entry point restores Minecraft.
 *
 *
 * @see com.sbancuz.offscreen.api.OffscreenAPI
 */
public final class Window {

    /**
     * Initial native width in SDL window coordinates.
     */
    public static final int DEFAULT_WIDTH = 1280;
    /**
     * Initial native height in SDL window coordinates.
     */
    public static final int DEFAULT_HEIGHT = 800;
    /**
     * Native event storage slots; one slot distinguishes an empty ring from a full ring.
     */
    private static final int RING_CAPACITY = 256;

    /**
     * SDL process-local window identifier, retained after closure for registry cleanup.
     *
     *
     * @return SDL process-local window identifier, retained after closure for registry cleanup.
     */
    @Getter
    private volatile int id;
    /**
     * Owned native SDL window pointer, zero after destruction.
     */
    private long sdlPtr;
    /**
     * Owned secondary GL context sharing textures with Minecraft's primary context.
     */
    private long sharedContext;
    /**
     * LWJGL function bindings for the secondary context, installed when it becomes current.
     */
    private GLCapabilities capabilities;
    /** Presentation sync owned by this window. */
    private final PresentationFence presentationFence = new PresentationFence();
    /**
     * Pending OS/program close request handled by the next update or render pass.
     */
    private volatile boolean closeRequested;
    /**
     * Reentry guard set before any teardown callbacks run.
     */
    private boolean destroying;
    /**
     * Native destruction waits until all borrowed input/GL scopes have been restored.
     */
    private boolean callbacksActive;
    /** Prevents a disposal callback from replacing the stack while its previous owner is being removed. */
    private boolean changingStack;
    /**
     * Whether this instance owns a successful SDL video-subsystem reference.
     */
    private boolean videoReference;
    /**
     * Physical key-held state indexed by SDL scancode, independent of queued events.
     */
    private final boolean[] heldKeys = new boolean[512];
    /**
     * Mouse-held state indexed by SDL's positive button numbers.
     */
    private final boolean[] heldButtons = new boolean[9];
    /**
     * Latest drained pointer X in SDL logical window coordinates.
     */
    private float pointerX;
    /**
     * Latest drained pointer Y from the top in SDL logical coordinates.
     */
    private float pointerY;
    /**
     * Native logical width used to scale input into GUI/drawable coordinates.
     */
    private int logicalWidth = DEFAULT_WIDTH;
    /**
     * Native logical height used to scale input into GUI/drawable coordinates.
     */
    private int logicalHeight = DEFAULT_HEIGHT;

    /**
     * Requested window title, also used by public title lookup.
     *
     *
     * @return requested window title, also used by public title lookup.
     */
    @Getter
    private String title;

    /**
     * Owns rendering storage and the two context-specific framebuffer objects.
     */
    private final Renderer renderer;
    /**
     * Owned root/child screens, with the current visible screen on top.
     */
    private final HostedStack screenStack = new HostedStack();

    /**
     * Latest drawable width in physical framebuffer pixels.
     *
     *
     * @return latest drawable width in physical framebuffer pixels.
     */
    @Getter
    private int pixelWidth = DEFAULT_WIDTH;
    /**
     * Latest drawable height in physical framebuffer pixels.
     *
     *
     * @return latest drawable height in physical framebuffer pixels.
     */
    @Getter
    private int pixelHeight = DEFAULT_HEIGHT;

    /**
     * Scaled Minecraft GUI width, initialized during the first render pass.
     */
    private int guiWidth = 0;
    /**
     * Scaled Minecraft GUI height, initialized during the first render pass.
     */
    private int guiHeight = 0;

    /**
     * Owned native copies of pending SDL events; freed exactly once at teardown.
     */
    private final SDL_Event.Buffer ring = SDL_Event.calloc(RING_CAPACITY);
    /**
     * Next queued event to consume.
     */
    private int ringHead;
    /**
     * Next free slot to write; reaching the head drops the oldest queued event.
     */
    private int ringTail;

    /**
     * Focus state maintained by the input router from native focus events.
     *
     * <p>
     * Assigning this flag changes the recorded state used by {@link #isFocused()}. It does not ask the operating system
     * to focus or raise the desktop window.
     *
     *
     * @param focusState new recorded focus state
     */
    @Setter
    boolean focusState;

    /**
     * Reused per-frame input aggregate; adapters consume fields in place.
     */
    private final FrameEvent frameEvent = new FrameEvent();
    /**
     * Decoded text copied immediately because SDL owns the event's text memory.
     */
    private final StringBuilder pendingText = new StringBuilder();

    /**
     * Values retained through navigation and expired after this window's adapters are disposed.
     */
    private final com.sbancuz.offscreen.api.WindowState state = new com.sbancuz.offscreen.api.WindowState();

    /**
     * Returns this window's independent named values.
     *
     * @return state valid until native teardown completes
     */
    public com.sbancuz.offscreen.api.WindowState getState() {
        return state;
    }

    /** Exact owned custom caption-renderer registration, or null for Minecraft's current font. */
    private CaptionSlot captionSlot;
    /** Independently formatted control labels: minimize, middle and close. */
    private final String[] captionLabels = {"_", "[]", "X"};

    /**
     * Installs any formatted-font bridge, without requiring a particular font mod. Replacing a renderer disposes its
     * old registration; stale handles cannot remove the replacement.
     *
     * @param renderer owned bridge; do not let its cleanup destroy a borrowed global font
     * @return identity-owned cleanup/error receipt
     */
    public com.sbancuz.offscreen.api.client.CaptionHandle captionRenderer(
            com.sbancuz.offscreen.api.client.CaptionRenderer renderer) {
        java.util.Objects.requireNonNull(renderer);
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        CaptionSlot old = captionSlot;
        CaptionSlot next = new CaptionSlot(renderer);
        captionSlot = next;
        if (old != null)
            old.close();
        return next;
    }

    /**
     * Returns current caption font bridge, defaulting to Minecraft's dynamically current renderer.
     *
     * @return current caption font bridge, defaulting to Minecraft's dynamically current renderer
     */
    public com.sbancuz.offscreen.api.client.CaptionRenderer captionRenderer() {
        return captionSlot == null ? com.sbancuz.offscreen.api.client.CaptionRenderer.vanilla() : captionSlot.renderer;
    }

    /**
     * Sets complete, possibly formatted labels. Custom renderers receive these strings unmodified.
     *
     * @param minimize Minimize label
     * @param middle Maximize/Fullscreen label
     * @param close Close label
     */
    public void captionLabels(String minimize, String middle, String close) {
        captionLabels[0] = java.util.Objects.requireNonNull(minimize);
        captionLabels[1] = java.util.Objects.requireNonNull(middle);
        captionLabels[2] = java.util.Objects.requireNonNull(close);
    }

    /**
     * Reads one complete control label.
     *
     * @param index zero/minimize, one/middle, two/close
     * @return complete control label
     */
    String captionLabel(int index) {
        return captionLabels[index];
    }

    /**
     * Removes only the failing provider and falls back to vanilla captions.
     *
     * @param renderer exact failed provider
     * @param failure retained exception
     */
    void captionFailure(com.sbancuz.offscreen.api.client.CaptionRenderer renderer, Throwable failure) {
        if (captionSlot != null && captionSlot.renderer == renderer) {
            captionSlot.failure = failure;
            captionSlot.close();
        }
        Offscreen.LOG.error("[Offscreen] caption renderer failed; using Minecraft font", failure);
    }
    /** Owns one provider identity, including deferred cleanup after a borrowed render callback. */
    private final class CaptionSlot implements com.sbancuz.offscreen.api.client.CaptionHandle {
        /** Provider owned by this slot. */
        private final com.sbancuz.offscreen.api.client.CaptionRenderer renderer;
        /** One-way cleanup guard. */
        private boolean closed;
        /** Retained failure. */
        private Throwable failure;
        /**
         * Owns one exact caption provider registration.
         *
         * @param renderer owned bridge
         */
        private CaptionSlot(com.sbancuz.offscreen.api.client.CaptionRenderer renderer) {
            this.renderer = renderer;
        }

        /**
         * Returns cleanup state.
         *
         * @return cleanup state
         */
        @Override
        public boolean closed() {
            return closed;
        }

        /**
         * Returns retained failure.
         *
         * @return retained failure
         */
        @Override
        public Throwable failure() {
            return failure;
        }

        /** Removes this exact provider and releases its resources after any active drawing callback. */
        @Override
        public void close() {
            if (closed)
                return;
            closed = true;
            if (captionSlot == this)
                captionSlot = null;
            Runnable release = () -> {
                try {
                    renderer.close();
                } catch (Throwable error) {
                    if (failure == null)
                        failure = error;
                    else if (failure != error)
                        failure.addSuppressed(error);
                    Offscreen.LOG.error("[Offscreen] caption renderer cleanup failed", error);
                }
            };
            if (callbacksActive)
                Driver.INSTANCE.defer(release);
            else
                release.run();
        }
    }

    /** Optional formatted caption title; native taskbar/window title can remain plain. */
    private String formattedCaption;
    /**
     * Sets a formatted caption independently of the native taskbar title.
     *
     * @param text full formatted caption, or null to follow the ordinary native title
     */
    public void captionTitle(@Nullable String text) {
        formattedCaption = text;
    }

    /**
     * Returns complete custom-caption string without changing the native OS title.
     *
     * @return complete custom-caption string without changing the native OS title
     */
    public String captionTitle() {
        return formattedCaption == null ? title : formattedCaption;
    }

    /**
     * Ties an explicitly owned client resource to this native lifetime.
     *
     * @param resource exact owned resource
     * @param <T> cleanup type
     * @return same resource
     */
    public <T extends AutoCloseable> T ownVisual(T resource) {
        java.util.Objects.requireNonNull(resource);
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        visualResources.add(resource);
        return resource;
    }

    /**
     * Forgets an already released resource by its exact identity.
     *
     * @param resource exact already released identity to forget
     */
    public void releaseVisual(AutoCloseable resource) {
        for (int i = visualResources.size() - 1; i >= 0; i--)
            if (visualResources.get(i) == resource) {
                visualResources.remove(i);
                return;
            }
    }

    /** Client resources explicitly tied to this native owner, including individually animated render elements. */
    private final java.util.List<AutoCloseable> visualResources = new java.util.ArrayList<>();
    /**
     * Creates an individually animated element/layer that is disposed with this window.
     *
     * @param x parent x
     * @param y parent y
     * @param width GUI width
     * @param height GUI height
     * @return independent layer; render it from its owning screen callback
     */
    public com.sbancuz.offscreen.api.client.AnimatedElement element(double x, double y, double width, double height) {
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        var element = new com.sbancuz.offscreen.api.client.AnimatedElement(x, y, width, height);
        visualResources.add(element);
        return element;
    }

    /** Lazy per-window animation binding; ordinary windows allocate no timeline state. */
    private WindowMotion motion;
    /** Separate closing player survives cancellation of ordinary action tracks. */
    private com.sbancuz.offscreen.api.animation.Animator exitPlayer;
    /** Explicit user opacity, multiplied by animation opacity rather than overwritten. */
    private float baseOpacity = 1;
    /** Lazy owned render-attachment registry. */
    private com.sbancuz.offscreen.api.client.RenderAttachments attachments;
    /**
     * Reads current native desktop geometry; coordinates may be negative on secondary monitors.
     *
     * @return detached logical-coordinate bounds
     */
    public com.sbancuz.offscreen.api.animation.MotionBounds desktopBounds() {
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        SDLVideo.SDL_GetWindowPosition(sdlPtr, wPtr, hPtr);
        int x = wPtr.get(0), y = hPtr.get(0);
        SDLVideo.SDL_GetWindowSize(sdlPtr, wPtr, hPtr);
        return new com.sbancuz.offscreen.api.animation.MotionBounds(x, y, Math.max(1, wPtr.get(0)),
                Math.max(1, hPtr.get(0)));
    }

    /**
     * Moves this native window in desktop coordinates.
     *
     * @param x global desktop x
     * @param y global desktop y
     * @return true if native positioning succeeded
     */
    public boolean position(int x, int y) {
        return isOpen() && SDLVideo.SDL_SetWindowPosition(sdlPtr, x, y);
    }

    /**
     * Returns usable area of the current monitor, in the same coordinates used by position.
     *
     * @return usable area of the current monitor, in the same coordinates used by position
     */
    public com.sbancuz.offscreen.api.animation.MotionBounds displayBounds() {
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        try (var area = org.lwjgl.sdl.SDL_Rect.calloc()) {
            int display = SDLVideo.SDL_GetDisplayForWindow(sdlPtr);
            if (!SDLVideo.SDL_GetDisplayUsableBounds(display, area))
                throw new IllegalStateException(sdlError());
            return new com.sbancuz.offscreen.api.animation.MotionBounds(area.x(), area.y(), area.w(), area.h());
        }
    }

    /**
     * Returns exact per-window track owner; retained receipts cannot affect another window.
     *
     * @return exact per-window track owner; retained receipts cannot affect another window
     */
    public com.sbancuz.offscreen.api.animation.Animator animations() {
        if (!isOpen() || isClosing())
            throw new IllegalStateException("Window is closed or exiting");
        if (motion == null)
            motion = new WindowMotion(this);
        return motion.animator;
    }

    /**
     * Configures a finite visual exit. Server/session teardown still happens immediately on close.
     *
     * @param timeline reusable exit plan, or null to preserve immediate closure
     */
    public void exitAnimation(@Nullable com.sbancuz.offscreen.api.animation.Timeline timeline) {
        if (timeline == null) {
            if (motion != null)
                motion.exit = null;
            return;
        }
        animations();
        motion.exit = timeline;
    }

    /**
     * Reads a current animation property, including addon effect progress during the frozen visual exit. Opacity here
     * is the animation multiplier; {@link #getOpacity()} reads the effective native opacity. Read on the client thread.
     *
     * @param channel named property
     * @return current value while this native owner remains open
     * @throws IllegalStateException after native closure
     */
    public double animationValue(com.sbancuz.offscreen.api.animation.Channel channel) {
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        if (motion == null)
            motion = new WindowMotion(this);
        return motion.read(java.util.Objects.requireNonNull(channel));
    }

    /**
     * Returns true while a frozen visual is exiting; input/readiness are disabled.
     *
     * @return true while a frozen visual is exiting; input/readiness are disabled
     */
    public boolean isClosing() {
        return motion != null && motion.closing;
    }

    /**
     * Returns true after a complete framebuffer has been allocated.
     *
     * @return true after a complete framebuffer has been allocated
     */
    public boolean hasFrame() {
        return renderer.fbo() != 0;
    }

    /**
     * Returns an owned independent snapshot, never a live server GUI.
     *
     * @return an owned independent snapshot, never a live server GUI
     */
    public com.sbancuz.offscreen.api.client.FrameImage snapshot() {
        if (callbacksActive && inputSnapshot != null) {
            var captured = inputSnapshot;
            inputSnapshot = null;
            return captured;
        }
        return renderer.snapshot();
    }

    /**
     * Returns per-window shader/world/HUD attachment registry.
     *
     * @return per-window shader/world/HUD attachment registry
     */
    public com.sbancuz.offscreen.api.client.RenderAttachments renderAttachments() {
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        if (attachments == null)
            attachments = new com.sbancuz.offscreen.api.client.RenderAttachments(this);
        return attachments;
    }

    /**
     * Renders addon-owned world/HUD contributions with expiring contexts and restored GL state.
     *
     * @param stage external render stage
     * @param partialTicks interpolation
     */
    public void renderExternal(com.sbancuz.offscreen.api.client.RenderAttachments.Stage stage, float partialTicks) {
        if (attachments == null || !isOpen())
            return;
        callbacksActive = true;
        try {
            attachments.render(stage, renderer.texture(), renderer.imageWidth(), renderer.imageHeight(), partialTicks);
        } finally {
            callbacksActive = false;
            if (closeRequested)
                destroy();
        }
    }

    /**
     * Runs the exit player operation using the documented inputs.
     *
     * @param player exact finite closing player
     */
    void exitPlayer(com.sbancuz.offscreen.api.animation.Animator player) {
        exitPlayer = player;
    }

    /**
     * Runs the animation opacity operation using the documented inputs.
     *
     * @param opacity animation-only multiplier
     * @return true if the effective opacity was accepted
     */
    boolean animationOpacity(float opacity) {
        return isOpen() && SDLVideo.SDL_SetWindowOpacity(sdlPtr, baseOpacity * opacity);
    }

    /** Requests configured visual closure, or immediately tears down when no visual exit is configured. */
    public void requestClose() {
        if (!isOpen() || isClosing())
            return;
        if (motion != null) {
            try {
                if (motion.beginExit())
                    return;
            } catch (Throwable failure) {
                Offscreen.LOG.error("[Offscreen] exit animation failed", failure);
            }
        }
        destroy();
    }

    /**
     * Shows a previously hidden native owner; useful after configuring an entrance at time zero.
     *
     * @return native success
     */
    public boolean show() {
        return isOpen() && SDLVideo.SDL_ShowWindow(sdlPtr);
    }

    /** Optional custom caption; null retains the native operating-system title bar. */
    private CustomTitleBar chrome;
    /** Per-pixel alpha is a native creation capability and cannot be retrofitted safely. */
    private final boolean transparentFramebuffer;
    /** Full framebuffer GUI height, before reserving any custom-caption region. */
    private int fullGuiHeight;

    /**
     * Creates and registers a native window without installing a root GUI. If SDL cannot show the window, construction
     * continues and logs a warning. Minecraft's SDL bridge and primary GL context must already be initialized. Partial
     * native creation is cleaned up on failure, and context-sharing setup is reset before returning to Minecraft's
     * context.
     *
     *
     * @param title non-null initial title bar text
     * @throws IllegalStateException if SDL video, window, or shared-context creation fails
     */
    public Window(final String title) {
        this(title, null);
    }

    /**
     * Creates a window with optional custom chrome and per-pixel alpha capability. Native Windows chrome remains the
     * default when appearance is null.
     *
     * @param title native title
     * @param appearance optional custom caption, with its own opacity and controls
     * @throws IllegalStateException if the native platform cannot create/configure the window
     */
    public Window(final String title, @Nullable WindowChrome appearance) {
        this(title, appearance, true, true);
    }

    /**
     * Creates an owner before the first visible desktop frame, so entrances can start at opacity zero.
     *
     * @param title native title
     * @param chrome optional custom chrome
     * @param focusable whether this visual accepts native focus
     * @return hidden owner; call show after setup, or destroy on failure
     */
    public static Window hidden(String title, @Nullable WindowChrome chrome, boolean focusable) {
        return new Window(title, chrome, focusable, false);
    }

    /**
     * Creates a hidden window with a native title bar.
     *
     * @param title native title
     * @param transparent whether the content can use per-pixel transparency
     * @return hidden window; call {@link #show()} after setup or {@link #destroy()} on failure
     */
    public static Window hidden(String title, boolean transparent) {
        return new Window(title, null, true, false, transparent);
    }

    /**
     * Creates native window resources with explicit presentation options.
     *
     * @param title native title
     * @param appearance optional caption
     * @param focusable native focus permission
     * @param shown initially show the window
     */
    private Window(final String title, @Nullable WindowChrome appearance, boolean focusable, boolean shown) {
        this(title, appearance, focusable, shown, appearance != null);
    }

    /**
     * Creates a window and its shared OpenGL context.
     *
     * @param title native title
     * @param appearance optional custom caption
     * @param focusable whether the window accepts focus
     * @param shown whether to show the window immediately
     * @param transparent whether the client area uses per-pixel alpha
     */
    private Window(String title, @Nullable WindowChrome appearance, boolean focusable, boolean shown,
            boolean transparent) {
        this.transparentFramebuffer = transparent;
        this.title = title;

        if (!SDLInit.SDL_Init(SDLInit.SDL_INIT_VIDEO)) {
            freeRing();
            throw new IllegalStateException("SDL initialization failed: " + sdlError());
        }

        videoReference = true;
        int previousAlphaSize = 0;
        try {
            // The new context must share Minecraft's texture namespace, not another
            // detached window accidentally left current by an earlier operation.
            restoreMcContext();
            if (transparentFramebuffer) {
                if (SDLVideo.SDL_GL_GetAttribute(SDLVideo.SDL_GL_ALPHA_SIZE, wPtr))
                    previousAlphaSize = wPtr.get(0);
                if (!SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_ALPHA_SIZE, 8))
                    throw new IllegalStateException(sdlError());
            }
            SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_SHARE_WITH_CURRENT_CONTEXT, 1);
            sdlPtr = SDLVideo.SDL_CreateWindow(title, DEFAULT_WIDTH, DEFAULT_HEIGHT,
                    SDLVideo.SDL_WINDOW_OPENGL | SDLVideo.SDL_WINDOW_RESIZABLE | SDLVideo.SDL_WINDOW_HIDDEN
                            | SDLVideo.SDL_WINDOW_HIGH_PIXEL_DENSITY
                            | (transparentFramebuffer ? SDLVideo.SDL_WINDOW_TRANSPARENT : 0)
                            | (focusable ? 0 : SDLVideo.SDL_WINDOW_NOT_FOCUSABLE));
            if (sdlPtr == 0L)
                throw new IllegalStateException(sdlError());
            sharedContext = SDLVideo.SDL_GL_CreateContext(sdlPtr);
            if (sharedContext == 0L)
                throw new IllegalStateException(sdlError());
            if (!SDLVideo.SDL_GL_MakeCurrent(sdlPtr, sharedContext))
                throw new IllegalStateException(sdlError());
            com.sbancuz.offscreen.compat.DemonicaContexts.secondaryCurrent();
            // LWJGL stores function bindings per current context on this thread.
            capabilities = GL.createCapabilities();
            renderer = new Renderer(sharedContext, capabilities);
            SDLVideo.SDL_GL_SetSwapInterval(0);
            id = SDLVideo.SDL_GetWindowID(sdlPtr);
        } catch (RuntimeException | Error failure) {
            if (sharedContext != 0)
                SDLVideo.SDL_GL_DestroyContext(sharedContext);
            if (sdlPtr != 0)
                SDLVideo.SDL_DestroyWindow(sdlPtr);
            sdlPtr = 0;
            sharedContext = 0;
            freeRing();
            releaseVideoReference();
            throw failure;
        } finally {
            SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_SHARE_WITH_CURRENT_CONTEXT, 0);
            if (transparentFramebuffer)
                SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_ALPHA_SIZE, previousAlphaSize);
            restoreMcContext();
        }

        probeDrawableSize();
        if (appearance != null) {
            try {
                setChrome(appearance);
            } catch (RuntimeException | Error failure) {
                destroy();
                throw failure;
            }
        }

        if (shown && !SDLVideo.SDL_ShowWindow(sdlPtr)) {
            Offscreen.LOG.warn("[Offscreen] SDL_ShowWindow failed: {}", sdlError());
        }
        restoreMcContext();

        if (!SDLKeyboard.SDL_StartTextInput(sdlPtr)) {
            Offscreen.LOG.warn("[Offscreen] SDL_StartTextInput failed: {}", sdlError());
        }

        Driver.INSTANCE.trackWindow(this);
        focusState = (SDLVideo.SDL_GetWindowFlags(sdlPtr) & SDLVideo.SDL_WINDOW_INPUT_FOCUS) != 0;
    }

    /**
     * Combines native lifetime with the input router's last observed focus state.
     *
     *
     * @return true only for an open window currently recorded as focused
     */
    public boolean isFocused() {
        return isOpen() && focusState;
    }

    /** Last explicit synchronized phase, retained after the session is released. */
    private WindowStatus.State presentationState;
    /** Last failure, retained after native closure until an explicit new attempt. */
    private WindowStatus.FailureReason presentationFailure;
    /** Localized text associated with the explicit phase. */
    private String presentationMessage = "";

    /**
     * Records synchronized presentation state on the client thread.
     *
     * @param state new phase
     * @param reason failure cause, or null for a fresh attempt
     * @param message localized user-facing explanation
     */
    public void setPresentationStatus(WindowStatus.State state, @Nullable WindowStatus.FailureReason reason,
            String message) {
        presentationState = state;
        presentationFailure = reason;
        presentationMessage = message;
    }

    /**
     * Returns a detached presentation snapshot. Query on the client thread.
     *
     * @return native liveness, layout readiness and retained failure information
     */
    public WindowStatus getStatus() {
        var state = presentationState;
        if (!isOpen())
            state = WindowStatus.State.CLOSED;
        else if (isClosing())
            state = WindowStatus.State.CLOSING;
        else if (state != WindowStatus.State.FAILED && state != WindowStatus.State.WAITING_FOR_SERVER) {
            var session = SessionRegistry.INSTANCE.get(this);
            boolean ready = !screenStack.isEmpty() && screenStack.top().isInitialized()
                    && (session == null || session.isBindingReady());
            state = ready ? WindowStatus.State.READY : WindowStatus.State.INITIALIZING;
        }
        return new WindowStatus(state, presentationFailure, presentationMessage);
    }

    /**
     * Checks whether the native handle is available and teardown has not begun. A queued close request may still be
     * waiting for a client update.
     *
     *
     * @return true while the window can participate in normal lifecycle work
     */
    public boolean isOpen() {
        return sdlPtr != 0L && !destroying;
    }

    /**
     * Releases input, GUI adapters, graphics objects, native context/window, and event storage. Reentrant or repeated
     * calls return immediately. GUI and presentation cleanup failures are logged while later cleanup stages are still
     * attempted. Prefer the public API's close method for immediate synchronized-session release.
     *
     * <p>
     * Primary resources are deleted with Minecraft current. The presentation FBO is deleted with this window current,
     * before destroying that context. Returning to Minecraft precedes deleting the secondary context so the client can
     * continue.
     */
    public void destroy() {
        if (!isOpen())
            return;
        if (callbacksActive) {
            closeRequested = true;
            return;
        }
        // Set guards before callbacks: disposing an adapter may recursively request close.
        destroying = true;
        closeRequested = true;
        Driver.INSTANCE.removeWindow(this);
        clearResizeScales();
        try {
            restoreMcContext();
            try {
                presentationFence.release(GL32C::glDeleteSync);
            } catch (Throwable failure) {
                Offscreen.LOG.error("[Offscreen] presentation fence disposal failed", failure);
            }
            if (inputSnapshot != null) {
                releaseOwned(inputSnapshot);
                inputSnapshot = null;
            }
            var releasing = java.util.List.copyOf(visualResources);
            visualResources.clear();
            for (int i = releasing.size() - 1; i >= 0; i--)
                try {
                    releasing.get(i).close();
                } catch (Throwable failure) {
                    Offscreen.LOG.error("[Offscreen] owned visual cleanup failed", failure);
                }
            if (exitPlayer != null) {
                releaseOwned(exitPlayer);
                exitPlayer = null;
            }
            if (motion != null) {
                releaseOwned(motion);
                motion = null;
            }
            if (attachments != null) {
                releaseOwned(attachments);
                attachments = null;
            }
            if (chrome != null) {
                try {
                    chrome.close();
                } catch (Throwable failure) {
                    Offscreen.LOG.error("[Offscreen] custom caption cleanup failed", failure);
                } finally {
                    chrome = null;
                }
            }
            iconImage = null;
            if (captionSlot != null)
                releaseOwned(captionSlot);
            try {
                disposeStack();
                screenStack.clear();
            } finally {
                renderer.dispose();
            }
        } catch (Throwable failure) {
            Offscreen.LOG.error("[Offscreen] GUI/resource disposal failed", failure);
        } finally {
            state.close();
            try {
                SDLKeyboard.SDL_StopTextInput(sdlPtr);
                if (SDLVideo.SDL_GL_MakeCurrent(sdlPtr, sharedContext)) {
                    com.sbancuz.offscreen.compat.DemonicaContexts.secondaryCurrent();
                    GL.setCapabilities(capabilities);
                    renderer.disposePresentation();
                }
            } catch (Throwable failure) {
                Offscreen.LOG.error("[Offscreen] presentation resource disposal failed", failure);
            } finally {
                try {
                    presentationFence.restoreAndRelease(Window::restoreMcContext, GL32C::glDeleteSync);
                } finally {
                    SDLVideo.SDL_GL_DestroyContext(sharedContext);
                    sharedContext = 0;
                    SDLVideo.SDL_DestroyWindow(sdlPtr);
                    sdlPtr = 0L;
                    try {
                        freeRing();
                    } finally {
                        releaseVideoReference();
                    }
                }
            }
        }
    }

    /**
     * Releases one owned contribution without preventing later teardown stages.
     *
     * @param resource exact owned resource
     */
    private static void releaseOwned(AutoCloseable resource) {
        try {
            resource.close();
        } catch (Throwable failure) {
            Offscreen.LOG.error("[Offscreen] owned resource cleanup failed", failure);
        }
    }

    /**
     * Balances this window's successful SDL video initialization at most once.
     */
    private void releaseVideoReference() {
        if (!videoReference)
            return;
        videoReference = false;
        SDLInit.SDL_QuitSubSystem(SDLInit.SDL_INIT_VIDEO);
    }

    /**
     * Reads SDL's current error message for the calling thread.
     *
     *
     * @return SDL error description, possibly empty
     */
    public static String sdlError() {
        return SDLError.SDL_GetError();
    }

    /**
     * Restores Minecraft's primary context through its LWJGLY bridge and clears optional shader-context tagging. Bridge
     * failures propagate through Lombok's unchecked rethrow rather than being hidden from the caller.
     */
    @SneakyThrows
    static void restoreMcContext() {
        LWJGLY.windowBridge().makeCurrent();
        com.sbancuz.offscreen.compat.DemonicaContexts.primaryCurrent();
    }

    /**
     * Services closure or draws one rate-limited frame, then restores Minecraft's context. Called by the driver at
     * render-tick end. Closed windows and frames before their presentation deadline do no rendering work.
     */
    public void tryRenderFrame() {
        if (motion != null && !isClosing())
            motion.animator.update();
        if (exitPlayer != null)
            exitPlayer.update();
        if (!isOpen())
            return;
        if (closeRequested) {
            destroy();
            return;
        }
        if (frameRateLimit == null)
            renderer.setFocused(focusState);
        else
            renderer.setFrameRateLimit(Math.max(0, frameRateLimit.getAsInt()));
        if (!renderer.isTimeToRender())
            return;

        presentationFence.runFrame(this::renderFrame, Window::restoreMcContext, GL32C::glDeleteSync);
    }

    /** Optional live FPS cap for this window. */
    private @Nullable IntSupplier frameRateLimit;

    /**
     * Overrides this window's focused and background FPS limits. Offscreen reads the supplier on the client thread
     * before each frame so the value can follow a live setting. Minecraft's render loop and hardware still determine
     * how often the window can draw.
     *
     * @param limit supplies a positive FPS cap or zero for unlimited; null restores the Offscreen config
     */
    public void setFrameRateLimit(@Nullable IntSupplier limit) {
        frameRateLimit = limit;
    }

    /** Zero follows Minecraft; positive values pin GUI units to an integer number of drawable pixels. */
    private int fixedGuiScale;
    /** Exact drawable-pixel scale used for this frame, including automatic Minecraft scaling. */
    private int frameGuiScale = 1;

    /**
     * Pins text and GUI geometry to a stable integer pixel scale across resizes. Call on the client thread. Zero
     * restores Minecraft's automatic/configured scaling. A scale of one keeps each bitmap-font pixel one drawable pixel
     * wide; this does not scale a captured image or change the desktop window size.
     *
     * @param scale zero to follow Minecraft, or a fixed scale from one through sixteen
     * @throws IllegalArgumentException if outside the supported range
     */
    public void guiScale(int scale) {
        if (scale < 0 || scale > 16)
            throw new IllegalArgumentException("GUI scale must be between 0 and 16");
        fixedGuiScale = scale;
    }

    /**
     * Returns the current fixed scale, including a step selected by the native resize border.
     *
     * @return zero for Minecraft scaling, or the fixed scale in drawable pixels per GUI unit
     */
    public int guiScale() {
        return fixedGuiScale;
    }

    /** Last presented pixels retained only across an input-bearing frame, before its draw target is cleared. */
    private com.sbancuz.offscreen.api.client.FrameImage inputSnapshot;

    /**
     * Computes GUI scaling, draws under borrowed input/screen state, and presents. The caller owns the final
     * primary-context restoration, including on failure.
     */
    private void renderFrame() {
        probeDrawableSize();

        final Minecraft mc = Minecraft.getMinecraft();

        // ScaledResolution reads global display dimensions. Borrow them briefly to
        // calculate this window's widget units, then restore before doing other work.
        final int oldWidth = mc.displayWidth;
        final int oldHeight = mc.displayHeight;
        final ScaledResolution resolution;
        try {
            mc.displayWidth = pixelWidth;
            mc.displayHeight = pixelHeight;
            resolution = new ScaledResolution(mc);
        } finally {
            mc.displayWidth = oldWidth;
            mc.displayHeight = oldHeight;
        }
        frameGuiScale = fixedGuiScale == 0 ? resolution.getScaleFactor() : fixedGuiScale;
        guiWidth = fixedGuiScale == 0 ? resolution.getScaledWidth() : (pixelWidth + fixedGuiScale - 1) / fixedGuiScale;
        fullGuiHeight = fixedGuiScale == 0
                ? resolution.getScaledHeight()
                : (pixelHeight + fixedGuiScale - 1) / fixedGuiScale;
        if (chrome != null)
            chrome.geometry(guiWidth, fullGuiHeight, logicalWidth, logicalHeight);
        int captionHeight = chrome == null ? 0 : chrome.height();
        guiHeight = Math.max(1, fullGuiHeight - captionHeight);
        int contentPixels = Math.max(1, Math.round(pixelHeight * (guiHeight / (float) fullGuiHeight)));

        if (!renderer.ensureCorrectSize(pixelWidth, pixelHeight))
            return;
        if (screenStack.isEmpty())
            return;

        drainFrameEvent();
        if (chrome != null)
            chrome.input(frameEvent);

        if (frameEvent.closeRequested) {
            com.sbancuz.offscreen.api.OffscreenAPI.close(this);
            return;
        }

        if (hasFrame() && (frameEvent.pressButton >= 0 || frameEvent.keyCount > 0))
            inputSnapshot = renderer.snapshot();
        renderer.beginFrame(pixelWidth, pixelHeight, guiWidth, fullGuiHeight);
        setGuiViewport(contentPixels);
        callbacksActive = true;
        try {
            final long now = System.currentTimeMillis();
            final float partialTicks = ((MinecraftAccessor) mc).getTimer().renderPartialTicks;

            if (attachments != null
                    && attachments.has(com.sbancuz.offscreen.api.client.RenderAttachments.Stage.BACKGROUND))
                attachments.render(com.sbancuz.offscreen.api.client.RenderAttachments.Stage.BACKGROUND,
                        renderer.previousCallbackTexture(), pixelWidth, pixelHeight, partialTicks);
            if (isClosing()) {
                setGuiViewport(pixelHeight);
                motion.frozen.drawReplace(0, 0, guiWidth, fullGuiHeight);
            } else {
                InputRouter.runScoped(this, () -> screenStack.runScoped(frameEvent, pixelWidth, contentPixels, s -> {
                    if (s.needsResize(guiWidth, guiHeight)) {
                        s.resize(guiWidth, guiHeight);
                    }
                    if (!closeRequested && !screenStack.isEmpty() && screenStack.top() == s)
                        s.dispatchInput(frameEvent, partialTicks);
                    if (!closeRequested && !screenStack.isEmpty() && screenStack.top() == s)
                        s.draw(mc, frameEvent.mouseX, frameEvent.mouseY, partialTicks, now);
                }));
                renderer.finishContent(contentPixels, opaqueContent);
                if (chrome != null) {
                    setGuiViewport(pixelHeight);
                    org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
                    net.minecraft.client.renderer.GlStateManager.disableDepth();
                    chrome.draw(mc, frameEvent.mouseX, frameEvent.mouseY);
                }
            }
            if (attachments != null
                    && attachments.has(com.sbancuz.offscreen.api.client.RenderAttachments.Stage.FOREGROUND))
                attachments.render(com.sbancuz.offscreen.api.client.RenderAttachments.Stage.FOREGROUND,
                        renderer.callbackTexture(), pixelWidth, pixelHeight, partialTicks);
            renderer.effects(motion, captionHeight / (float) fullGuiHeight);
            if (attachments != null
                    && attachments.has(com.sbancuz.offscreen.api.client.RenderAttachments.Stage.BACKGROUND))
                renderer.callbackTexture();

        } finally {
            try {
                renderer.endFrame(mc);
            } finally {
                callbacksActive = false;
                if (inputSnapshot != null) {
                    inputSnapshot.close();
                    inputSnapshot = null;
                }
                if (closeRequested)
                    destroy();
            }
        }
        if (!isOpen())
            return;

        if (renderer.fbo() != 0) {
            // Sharing a texture does not guarantee the other context sees completed
            // drawing. Flush a fence here, then wait for it in the presenting context.
            long fence = presentationFence.create(() -> GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0));
            org.lwjgl.opengl.GL11.glFlush();
            if (!SDLVideo.SDL_GL_MakeCurrent(sdlPtr, sharedContext)) {
                Offscreen.LOG.error("[Offscreen] present MakeCurrent failed");
                return;
            }

            com.sbancuz.offscreen.compat.DemonicaContexts.secondaryCurrent();
            GL.setCapabilities(capabilities);
            GL32C.glWaitSync(fence, 0, GL32C.GL_TIMEOUT_IGNORED);
            renderer.present(pixelWidth, pixelHeight);

            if (!SDLVideo.SDL_GL_SwapWindow(sdlPtr)) {
                Offscreen.LOG.warn("[Offscreen] SDL_GL_SwapWindow failed");
            }
        }
    }

    /**
     * Copies an SDL event belonging to this window before the native callback returns. Held-state arrays update
     * immediately; most events wait in a bounded ring for the next frame. Overflow drops the oldest ring entry. Text is
     * decoded into owned Java storage immediately instead of retaining SDL's temporary pointer.
     *
     *
     * @param eventPtr valid SDL_Event address during this call; never retained
     */
    public synchronized void capture(final long eventPtr) {
        if (!isOpen() || closeRequested || isClosing())
            return;
        final int type = SDL_CommonEvent.ntype(eventPtr);
        if (type == SDLEvents.SDL_EVENT_WINDOW_CLOSE_REQUESTED) {
            Driver.INSTANCE.defer(() -> com.sbancuz.offscreen.api.OffscreenAPI.close(this));
            return;
        }
        if (type == SDLEvents.SDL_EVENT_KEY_DOWN || type == SDLEvents.SDL_EVENT_KEY_UP) {
            var key = SDL_Event.create(eventPtr).key();
            if (key.scancode() >= 0 && key.scancode() < heldKeys.length)
                heldKeys[key.scancode()] = key.down();
        }
        if (type == SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN || type == SDLEvents.SDL_EVENT_MOUSE_BUTTON_UP) {
            var button = SDL_Event.create(eventPtr).button();
            setButton(button.button(), button.down());
        }
        // memCopy would copy only the text pointer, not the memory it points to.
        // Decode while SDL still guarantees that memory belongs to this event.
        if (SDL_CommonEvent.ntype(eventPtr) == SDLEvents.SDL_EVENT_TEXT_INPUT) {
            pendingText.append(SDL_Event.create(eventPtr).text().textString());
            return;
        }
        MemoryUtil.memCopy(eventPtr, ring.address(ringTail), SDL_Event.SIZEOF);
        ringTail = (ringTail + 1) % RING_CAPACITY;
        if (ringTail == ringHead) {
            ringHead = (ringHead + 1) % RING_CAPACITY;
        }
    }

    /**
     * Releases native event storage after capture has been disabled by lifecycle guards. Only call once: the native
     * buffer is not reallocated and free is not idempotent.
     */
    private synchronized void freeRing() {
        ringHead = 0;
        ringTail = 0;
        ring.free();
    }

    /**
     * Converts pending native events to the reusable GUI input aggregate. Pointer positions use logical-window-to-GUI
     * scaling, wheel movement accumulates, and the aggregate retains only the latest press/release of each kind. Key
     * transitions fill a bounded array; decoded Unicode arrives through pendingText. Called after current GUI
     * dimensions have been computed.
     */
    private synchronized void drainFrameEvent() {
        frameEvent.keyCount = 0;
        frameEvent.text.setLength(0);
        frameEvent.text.append(pendingText);
        pendingText.setLength(0);
        final float scaleX = fixedGuiScale == 0
                ? (float) guiWidth / logicalWidth
                : (float) pixelWidth / (fixedGuiScale * logicalWidth);
        final float scaleY = fixedGuiScale == 0
                ? (float) fullGuiHeight / logicalHeight
                : (float) pixelHeight / (fixedGuiScale * logicalHeight);
        frameEvent.mouseX = pointerX < 0 ? -1 : Math.round(pointerX * scaleX);
        frameEvent.mouseY = pointerY < 0 ? -1 : Math.round(pointerY * scaleY);
        frameEvent.pressButton = -1;
        frameEvent.releaseButton = -1;
        frameEvent.pressX = frameEvent.pressY = frameEvent.releaseX = frameEvent.releaseY = Integer.MIN_VALUE;
        frameEvent.wheelDelta = 0;
        while (ringHead != ringTail) {
            final long evAddr = ring.address(ringHead);
            ringHead = (ringHead + 1) % RING_CAPACITY;
            final var event = SDL_Event.create(evAddr);

            switch (SDL_CommonEvent.ntype(evAddr)) {
                case SDLEvents.SDL_EVENT_MOUSE_MOTION -> {
                    final var motion = event.motion();
                    pointerX = motion.x();
                    pointerY = motion.y();
                    frameEvent.mouseX = Math.round(motion.x() * scaleX);
                    frameEvent.mouseY = Math.round(motion.y() * scaleY);
                }
                case SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN -> {
                    pointerX = event.button().x();
                    pointerY = event.button().y();
                    frameEvent.mouseX = Math.round(event.button().x() * scaleX);
                    frameEvent.mouseY = Math.round(event.button().y() * scaleY);
                    frameEvent.pressButton = InputRouter.sdlToGuiButton(event.button().button());
                    frameEvent.pressX = frameEvent.mouseX;
                    frameEvent.pressY = frameEvent.mouseY;
                }
                case SDLEvents.SDL_EVENT_MOUSE_BUTTON_UP -> {
                    pointerX = event.button().x();
                    pointerY = event.button().y();
                    frameEvent.mouseX = Math.round(event.button().x() * scaleX);
                    frameEvent.mouseY = Math.round(event.button().y() * scaleY);
                    frameEvent.releaseButton = InputRouter.sdlToGuiButton(event.button().button());
                    frameEvent.releaseX = frameEvent.mouseX;
                    frameEvent.releaseY = frameEvent.mouseY;
                }
                case SDLEvents.SDL_EVENT_MOUSE_WHEEL -> {
                    frameEvent.wheelDelta += event.wheel().y();
                }
                case SDLEvents.SDL_EVENT_WINDOW_CLOSE_REQUESTED -> frameEvent.closeRequested = true;
                case SDLEvents.SDL_EVENT_KEY_DOWN, SDLEvents.SDL_EVENT_KEY_UP -> {
                    final var key = event.key();
                    if (key.repeat() && !key.down())
                        break;
                    final int sdlKeyCode = key.key();
                    final int sdlScanCode = key.scancode();
                    final int lwjglKey = Scancodes.toLwjgl(sdlScanCode);
                    // Text comes from SDL_TEXT_INPUT, not guessed keyboard layout.
                    // Only legacy Ctrl shortcuts need an ASCII control character here.
                    char c = Character.MIN_VALUE;
                    if ((key.mod() & SDLKeycode.SDL_KMOD_CTRL) != 0 && sdlKeyCode >= 32 && sdlKeyCode <= 126) {
                        c = (char) (sdlKeyCode & 0x1f);
                    }
                    if (frameEvent.keyCount < frameEvent.keys.length) {
                        frameEvent.keys[frameEvent.keyCount++].set(lwjglKey, c, key.down()).setSdl(sdlKeyCode,
                                sdlScanCode, key.mod());
                    }
                }
                case SDLEvents.SDL_EVENT_TEXT_INPUT -> {
                    final String text = event.text().textString();
                    if (text != null)
                        frameEvent.text.append(text);
                }
                default -> {
                }
            }
        }
    }

    /**
     * Sets a content/caption projection within the existing borrowed frame state.
     *
     * @param heightPixels viewport height from the framebuffer's bottom edge
     */
    private void setGuiViewport(int heightPixels) {
        org.lwjgl.opengl.GL11.glViewport(0, 0, pixelWidth, heightPixels);
        org.lwjgl.opengl.GL11.glMatrixMode(org.lwjgl.opengl.GL11.GL_PROJECTION);
        org.lwjgl.opengl.GL11.glLoadIdentity();
        // Rounded widget bounds must not stretch the projection differently on each axis.
        // Odd drawable dimensions otherwise reject whole-pixel fonts and distort bitmap glyphs.
        org.lwjgl.opengl.GL11.glOrtho(0, pixelWidth / (double) frameGuiScale, heightPixels / (double) frameGuiScale, 0,
                1000D, 3000D);
        org.lwjgl.opengl.GL11.glMatrixMode(org.lwjgl.opengl.GL11.GL_MODELVIEW);
        org.lwjgl.opengl.GL11.glLoadIdentity();
        org.lwjgl.opengl.GL11.glTranslatef(0, 0, -2000);
    }

    /**
     * Reused native output cell for SDL width queries; stores one native-order integer.
     */
    private final IntBuffer wPtr = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer();
    /**
     * Reused native output cell for SDL height queries.
     */
    private final IntBuffer hPtr = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer();

    /**
     * Refreshes drawable and logical sizes, clamping stored values away from zero. A failed pixel-size query leaves the
     * old sizes in place. Successful queries finish by restoring Minecraft's context.
     */
    private void probeDrawableSize() {
        if (!SDLVideo.SDL_GetWindowSizeInPixels(sdlPtr, wPtr, hPtr)) {
            return;
        }
        pixelWidth = Math.max(1, wPtr.get(0));
        pixelHeight = Math.max(1, hPtr.get(0));
        SDLVideo.SDL_GetWindowSize(sdlPtr, wPtr, hPtr);
        logicalWidth = Math.max(1, wPtr.get(0));
        logicalHeight = Math.max(1, hPtr.get(0));
        restoreMcContext();
    }

    /**
     * Disposes the current navigation stack and installs a new root adapter. Direct player-inventory screens are
     * rejected by destroying this window.
     *
     *
     * @param ui non-null adapter to own as the new root
     */
    public void setUI(HostUI ui) {
        java.util.Objects.requireNonNull(ui, "ui");
        if (!isOpen() || changingStack) {
            try {
                ui.dispose();
            } finally {
                throw new IllegalStateException("Window cannot accept a root during disposal");
            }
        }
        changingStack = true;
        boolean attached = false;
        try {
            if (ui.getGuiScreen() instanceof GuiInventory) {
                Offscreen.LOG.error("[Offscreen] Inventories are not supported in a separate window");
                destroy();
                return;
            }
            HostedScreen<?> entry = new HostedScreen<>(ui);
            disposeStack();
            if (!isOpen() || closeRequested)
                return;
            screenStack.push(entry);
            presentationState = null;
            presentationFailure = null;
            presentationMessage = "";
            attached = true;
        } finally {
            changingStack = false;
            if (!attached) {
                try {
                    ui.dispose();
                } catch (Throwable failure) {
                    Offscreen.LOG.error("[Offscreen] unused adapter cleanup failed", failure);
                }
            }
        }
    }

    /**
     * Adds a child adapter above the existing screen without disposing the parent.
     *
     *
     * @param ui non-null adapter whose lifetime transfers to this window
     */
    public void push(HostUI ui) {
        screenStack.push(new HostedScreen<>(ui));
    }

    /**
     * Disposes the top child and requests layout for the revealed parent.
     *
     *
     * @return true when a child was removed; false when empty or at the pinned root
     */
    public boolean pop() {
        if (screenStack.size() <= 1)
            return false;
        final HostedScreen<?> popped = screenStack.pop();
        try {
            popped.dispose();
        } finally {
            if (!screenStack.isEmpty())
                screenStack.top().requestResize();
        }
        return true;
    }

    /**
     * Borrows the currently visible adapter without transferring ownership.
     *
     *
     * @return top adapter, or null for an empty stack
     */
    public HostUI getCurrentUI() {
        if (screenStack.isEmpty())
            return null;
        return screenStack.top().screen();
    }

    /**
     * Counts the root and all retained child adapters.
     *
     *
     * @return number of entries in this window's navigation stack
     */
    public int getScreenDepth() {
        return screenStack.size();
    }

    /**
     * Requests a logical SDL size, queries actual dimensions, and marks the GUI for layout. Use while the native window
     * is open. SDL/platform constraints can affect the result.
     *
     *
     * @param width requested positive width in SDL window coordinates
     * @param height requested positive height in SDL window coordinates
     */
    public void resize(int width, int height) {
        SDLVideo.SDL_SetWindowSize(sdlPtr, width, height);
        refreshSize();
    }

    /** Reads drawable dimensions and requests GUI layout for the next frame. */
    private void refreshSize() {
        probeDrawableSize();
        if (!screenStack.isEmpty()) {
            screenStack.top().requestResize();
        }
        restoreMcContext();
    }

    /**
     * Sets the GUI scale and fits the client area to a GUI's dimensions. Call on the client thread.
     *
     * @param width content width in GUI units
     * @param height content height in GUI units
     * @param scale fixed drawable pixels per GUI unit, from 1 to 16
     * @throws IllegalArgumentException for invalid dimensions or scale
     */
    public void fitGui(int width, int height, int scale) {
        new ResizeSteps(width, height, new int[]{scale});
        guiScale(scale);
        var desktop = desktopBounds();
        if (pixelWidth != width * scale || pixelHeight != height * scale)
            resize((int) Math.ceil((double) width * scale * desktop.width() / pixelWidth),
                    (int) Math.ceil((double) height * scale * desktop.height() / pixelHeight));
        keepOnDisplay();
    }

    /** Moves the fitted window within the monitor’s usable area. */
    private void keepOnDisplay() {
        var window = desktopBounds();
        var display = displayBounds();
        int x = (int) Math.clamp(window.x(), display.x(),
                display.x() + Math.max(0, display.width() - window.width() - 12));
        int y = (int) Math.clamp(window.y(), display.y(),
                display.y() + Math.max(0, display.height() - window.height() - 40));
        if (x != window.x() || y != window.y())
            position(x, y);
    }

    /** Native border policy while GUI steps are enabled. */
    private WindowsResize steppedResize;
    /** Resize flag to restore when fixed steps are cleared. */
    private boolean resizableBeforeSteps;

    /**
     * Fits the GUI to the allowed scale nearest its current scale, then snaps native border drags between the supplied
     * scales. Call on the client thread. Each step uses exactly width × scale by height × scale drawable pixels. Use
     * scales that fit the intended display. Call again after changing the GUI's dimensions.
     *
     * @param width content width in GUI units
     * @param height content height in GUI units
     * @param scales one or more integers from 1 to 16, in any order
     * @return true on success, false if closed or if the native border does not support steps
     * @throws IllegalArgumentException for invalid dimensions or scales
     * @see #clearResizeScales()
     */
    public boolean setResizeScales(int width, int height, int... scales) {
        var steps = new ResizeSteps(width, height, scales);
        if (!isOpen() || chrome != null || org.lwjgl.system.Platform.get() != org.lwjgl.system.Platform.WINDOWS)
            return false;
        boolean installing = steppedResize == null;
        try {
            if (installing) {
                resizableBeforeSteps = isResizable();
                if (!setResizable(true))
                    return false;
                steppedResize = WindowsResize.install(this, sdlPtr);
            }
            int scale = steps.nearest(fixedGuiScale == 0 ? frameGuiScale : fixedGuiScale);
            if (steppedResize != null && steppedResize.configure(steps, scale)) {
                guiScale(scale);
                refreshSize();
                keepOnDisplay();
                return true;
            }
        } catch (RuntimeException | LinkageError failure) {
            Offscreen.LOG.warn("Could not enable stepped window resizing", failure);
        }
        if (installing) {
            clearResizeScales();
            setResizable(resizableBeforeSteps);
        }
        return false;
    }

    /** Clears native resize steps and restores the original resize controls. The current GUI scale and size remain. */
    public void clearResizeScales() {
        if (steppedResize == null)
            return;
        steppedResize.close();
        steppedResize = null;
        setResizable(resizableBeforeSteps);
    }

    /**
     * Enables/disables native edge resizing, with or without custom chrome.
     *
     * @param value allow user drag resizing; explicit programmatic resize remains available
     * @return true on native success, false if closed or unsupported
     */
    public boolean setResizable(boolean value) {
        if (!isOpen() || !SDLVideo.SDL_SetWindowResizable(sdlPtr, value))
            return false;
        if (chrome != null)
            chrome.options(chrome.options().resizable(value));
        if (steppedResize != null && value)
            steppedResize.maximizeButton(false);
        return true;
    }

    /**
     * Returns current native edge-resizing flag, false after closure.
     *
     * @return current native edge-resizing flag, false after closure
     */
    public boolean isResizable() {
        return isOpen() && (SDLVideo.SDL_GetWindowFlags(sdlPtr) & SDLVideo.SDL_WINDOW_RESIZABLE) != 0;
    }

    /**
     * Changes opacity of the entire native window, including the title bar and content. A zero-opacity window is still
     * open and interactive; this does not close or hide it.
     *
     * @param value finite opacity from zero (invisible) to one (opaque)
     * @return true on native success, false if closed or unsupported
     * @throws IllegalArgumentException for non-finite or out-of-range opacity
     */
    public boolean setOpacity(float value) {
        if (!Float.isFinite(value) || value < 0 || value > 1)
            throw new IllegalArgumentException("Window opacity must be finite and between 0 and 1");
        boolean accepted = isOpen()
                && SDLVideo.SDL_SetWindowOpacity(sdlPtr, value * (motion == null ? 1 : (float) motion.opacity));
        if (accepted)
            baseOpacity = value;
        return accepted;
    }

    /**
     * Returns native whole-window opacity, or zero after closure.
     *
     * @return native whole-window opacity, or zero after closure
     */
    public float getOpacity() {
        return isOpen() ? SDLVideo.SDL_GetWindowOpacity(sdlPtr) : 0;
    }

    /**
     * Enters/leaves true desktop fullscreen, distinct from maximizing.
     *
     * @param value desired fullscreen mode
     * @return true on native success, false if closed or unsupported
     */
    public boolean setFullscreen(boolean value) {
        return isOpen() && SDLVideo.SDL_SetWindowFullscreen(sdlPtr, value);
    }

    /**
     * Returns true while this live native window is fullscreen.
     *
     * @return true while this live native window is fullscreen
     */
    public boolean isFullscreen() {
        return isOpen() && (SDLVideo.SDL_GetWindowFlags(sdlPtr) & SDLVideo.SDL_WINDOW_FULLSCREEN) != 0;
    }

    /**
     * Returns custom caption configuration, or null for the native operating-system title bar.
     *
     * @return custom caption configuration, or null for the native operating-system title bar
     */
    public @Nullable WindowChrome getChrome() {
        return chrome == null ? null : chrome.options();
    }

    /**
     * Installs custom chrome or returns to the native title bar. Use the appearance constructor when independent
     * caption transparency is needed: per-pixel alpha is a creation capability. Title-bar button visibility does not
     * disable OS shortcuts or programmatic closure.
     *
     * @param appearance custom caption, or null to restore the native title bar
     * @throws IllegalStateException if closed, unsupported, or transparency was not enabled at creation
     */
    public void setChrome(@Nullable WindowChrome appearance) {
        if (!isOpen())
            throw new IllegalStateException("Window is closed");
        if (appearance != null && !transparentFramebuffer
                && (appearance.opacity() < 1 || (appearance.background() >>> 24) < 255))
            throw new IllegalStateException(
                    "Create this window with custom chrome to enable independent title-bar transparency");
        if (appearance == null) {
            if (!SDLVideo.SDL_SetWindowBordered(sdlPtr, true))
                throw new IllegalStateException(sdlError());
            if (chrome != null) {
                chrome.close();
                chrome = null;
            }
        } else {
            clearResizeScales();
            CustomTitleBar next = chrome == null ? new CustomTitleBar(this, sdlPtr, appearance) : chrome;
            try {
                if (!SDLVideo.SDL_SetWindowBordered(sdlPtr, false)
                        || !SDLVideo.SDL_SetWindowResizable(sdlPtr, appearance.resizable()))
                    throw new IllegalStateException(sdlError());
                next.options(appearance);
                chrome = next;
            } catch (RuntimeException | Error failure) {
                if (next != chrome) {
                    next.close();
                    SDLVideo.SDL_SetWindowBordered(sdlPtr, true);
                }
                throw failure;
            }
        }
        if (!screenStack.isEmpty())
            screenStack.top().requestResize();
    }

    /** Private pixel copy used only when a custom caption also needs to draw the native icon. */
    private java.awt.image.BufferedImage iconImage;
    /**
     * Borrows the immutable-in-practice icon copy owned by this window.
     *
     * @return copied icon, or null before a successful icon assignment
     */
    java.awt.image.BufferedImage iconImage() {
        return iconImage;
    }

    /**
     * Copies an image into this native window's icon. The caller retains the Java image. Alpha is preserved; SDL copies
     * the pixels before temporary native memory is freed. Call on the client thread. No GL context or screen state
     * changes.
     *
     * @param image non-null image, from 1 to 1024 pixels on each axis
     * @return true if SDL accepted the icon, false for a closed window or unsupported platform
     * @throws IllegalArgumentException if the image dimensions exceed the icon limit
     */
    public boolean setIcon(java.awt.image.BufferedImage image) {
        java.util.Objects.requireNonNull(image, "image");
        int width = image.getWidth(), height = image.getHeight();
        if (width < 1 || height < 1 || width > 1024 || height > 1024)
            throw new IllegalArgumentException("Window icons must be between 1 and 1024 pixels per axis");
        if (!isOpen())
            return false;
        var surface = org.lwjgl.sdl.SDLSurface.SDL_CreateSurface(width, height,
                org.lwjgl.sdl.SDLPixels.SDL_PIXELFORMAT_RGBA32);
        if (surface == null)
            throw new IllegalStateException("Could not allocate icon surface: " + sdlError());
        try {
            var pixels = surface.pixels();
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++) {
                    int argb = image.getRGB(x, y), offset = y * surface.pitch() + x * 4;
                    pixels.put(offset, (byte) (argb >>> 16));
                    pixels.put(offset + 1, (byte) (argb >>> 8));
                    pixels.put(offset + 2, (byte) argb);
                    pixels.put(offset + 3, (byte) (argb >>> 24));
                }
            boolean accepted = SDLVideo.SDL_SetWindowIcon(sdlPtr, surface);
            if (accepted) {
                var copy = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                copy.setRGB(0, 0, width, height, image.getRGB(0, 0, width, height, null, 0, width), 0, width);
                iconImage = copy;
            }
            return accepted;
        } finally {
            org.lwjgl.sdl.SDLSurface.SDL_DestroySurface(surface);
        }
    }

    /**
     * Stores and requests a new native title, then restores Minecraft's context.
     *
     *
     * @param title non-null title bar text
     */
    public void setTitle(String title) {
        this.title = title;
        SDLVideo.SDL_SetWindowTitle(sdlPtr, title);
        restoreMcContext();
    }

    /**
     * Chooses the color used before the next hosted frame is drawn.
     *
     *
     * @param r red component, normally 0 to 1
     * @param g green component, normally 0 to 1
     * @param b blue component, normally 0 to 1
     * @param a alpha component, normally 0 to 1
     */
    public void setClearColor(final float r, final float g, final float b, final float a) {
        renderer.setClearColor(r, g, b, a);
    }

    /**
     * Chooses a clear color from packed bytes.
     *
     * @param argb packed {@code 0xAARRGGBB} color
     * @see #setClearColor(float, float, float, float)
     */
    public void setClearColor(final int argb) {
        renderer.setClearColor(argb);
    }

    /**
     * Installs custom background drawing before the hosted screen's standard projection.
     *
     *
     * @param background client-thread callback, or null to remove it
     * @see Renderer#setBackground(Runnable)
     */
    public void setBackground(final @Nullable Runnable background) {
        renderer.setBackground(background);
    }

    /** Whether the renderer writes fully opaque content alpha. */
    private boolean opaqueContent;

    /**
     * Controls whether the finished GUI content is fully opaque, even if its widgets write translucent pixels. Call on
     * the client thread when switching between opaque and translucent themes. The native caption and whole-window
     * opacity keep their own settings.
     *
     * @param opaque true to make the GUI content opaque, false to use the background's alpha behavior
     */
    public void setOpaqueContent(boolean opaque) {
        opaqueContent = opaque;
    }

    /**
     * Services closure or updates the visible screen under borrowed input/framework state. Uses the most recent frame
     * aggregate; fresh native event conversion occurs in rendering. Called once per client tick, independently of the
     * presentation frame limit.
     */
    public void update() {
        if (motion != null && !isClosing())
            motion.animator.update();
        if (exitPlayer != null)
            exitPlayer.update();
        if (isClosing())
            return;
        if (!isOpen())
            return;
        if (closeRequested) {
            destroy();
            return;
        }
        if (screenStack.isEmpty())
            return;
        callbacksActive = true;
        try {
            InputRouter.runScoped(this,
                    () -> screenStack.runScoped(frameEvent, pixelWidth, pixelHeight, HostedScreen::update));
        } finally {
            callbacksActive = false;
            if (closeRequested)
                destroy();
        }
    }

    /**
     * Reads a pixel from the primary framebuffer; may stall the GPU.
     *
     *
     * @param x framebuffer pixel X
     * @param y framebuffer pixel Y from the bottom
     * @return packed RGB pixel value
     */
    int readPixel(int x, int y) {
        return renderer.readPixel(x, y);
    }

    /**
     * Returns the last presentation status without consuming another GL error.
     *
     *
     * @return last presentation's glGetError result
     */
    int lastPresentationError() {
        return renderer.lastPresentationError();
    }

    /**
     * Checks captured physical key state by SDL scancode, not LWJGL key code.
     *
     *
     * @param scancode SDL physical-key index
     * @return held state, or false for an out-of-range index
     */
    public boolean keyDown(int scancode) {
        return scancode >= 0 && scancode < heldKeys.length && heldKeys[scancode];
    }

    /**
     * Checks captured mouse state using SDL's positive button numbering.
     *
     *
     * @param button SDL button number, not Minecraft's zero-based GUI button
     * @return held state, or false for an unsupported index
     */
    public boolean mouseButtonDown(int button) {
        return button > 0 && button < heldButtons.length && heldButtons[button];
    }

    /**
     * Updates supported SDL button slots, ignoring invalid native indices.
     *
     *
     * @param button positive SDL button number
     * @param down true for press, false for release
     */
    private void setButton(int button, boolean down) {
        if (button > 0 && button < heldButtons.length)
            heldButtons[button] = down;
    }

    /**
     * Converts the last drained logical pointer X to drawable pixels.
     *
     *
     * @return X in physical framebuffer pixels
     */
    public float inputX() {
        return pointerX * pixelWidth / logicalWidth;
    }

    /**
     * Converts the last drained logical pointer Y to drawable pixels.
     *
     *
     * @return Y in physical framebuffer pixels from the top
     */
    public float inputY() {
        return pointerY * pixelHeight / logicalHeight;
    }

    /**
     * Returns the scaled widget-space width from the most recent render setup.
     *
     *
     * @return GUI width, or zero before the first render setup
     */
    public int getGuiWidth() {
        return guiWidth;
    }

    /**
     * Returns the scaled widget-space height from the most recent render setup.
     *
     *
     * @return GUI height, or zero before the first render setup
     */
    public int getGuiHeight() {
        return guiHeight;
    }

    /**
     * Releases remembered held keys/buttons when input ownership changes. Does not discard queued event records,
     * pending text, or the pointer position.
     */
    public void clearInputState() {
        java.util.Arrays.fill(heldKeys, false);
        java.util.Arrays.fill(heldButtons, false);
    }

    /**
     * Disposes every hosted adapter top-down, removing each entry before its callback. Logs individual failures and
     * continues so one broken adapter cannot strand the rest of the stack. The owning lifecycle operation guards
     * against reentry.
     */
    private void disposeStack() {
        while (!screenStack.isEmpty()) {
            try {
                screenStack.pop().dispose();
            } catch (Throwable failure) {
                Offscreen.LOG.error("[Offscreen] hosted UI disposal failed", failure);
            }
        }
    }
}
