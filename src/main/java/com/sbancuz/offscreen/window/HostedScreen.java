package com.sbancuz.offscreen.window;

import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.scope.Scope;
import com.sbancuz.offscreen.window.input.FrameEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * Owns one adapter's layout and disposal bookkeeping inside a window's screen stack.
 *
 * <p>
 * The adapter knows the GUI framework; this entry remembers whether it has been initialized at the current size and
 * prevents disposing it twice. The stack owns scope entry/restoration around actions. This wrapper does not enter those
 * scopes by itself. Use on the Minecraft client thread.
 *
 * @param <T> concrete adapter retained by this entry
 */
public final class HostedScreen<T extends HostUI> {

    /** Screen currently drawing without vanilla's main-window background; null outside drawing. */
    private static GuiScreen bgSuppressed;

    /**
     * Lets the background mixin recognize the currently hosted draw by identity.
     *
     * @param screen non-null screen being asked to draw a background
     * @return true when that exact screen is inside this wrapper's draw callback
     */
    public static boolean isSuppressingBgFor(final GuiScreen screen) {
        return screen == bgSuppressed;
    }

    /** Adapter owned by this entry, including its disposal responsibility. */
    private final T screen;
    /** Borrowed client singleton used when initializing screen dimensions. */
    private final Minecraft mc;

    /** Last initialized scaled GUI width, or -1 before initialization. */
    private int width = -1;
    /** Last initialized scaled GUI height, or -1 before initialization. */
    private int height = -1;
    /** Forces initialization again even if the numeric dimensions are unchanged. */
    private boolean resizeRequested = false;
    /** One-way guard set before invoking potentially reentrant disposal callbacks. */
    private boolean disposed;
    /** True only after a complete successful layout. */
    private boolean initialized;

    /**
     * Retains an adapter without drawing or initializing its GUI yet.
     *
     * @param screen non-null adapter whose ownership transfers to this entry
     */
    public HostedScreen(T screen) {
        this.screen = screen;
        this.mc = Minecraft.getMinecraft();
    }

    /**
     * Borrows the adapter without transferring disposal ownership.
     *
     * @return retained adapter
     */
    public T screen() {
        return screen;
    }

    /**
     * Retrieves the adapter's reusable state-borrowing scope.
     *
     * @return scope to enter before actions and restore afterward
     */
    public Scope scope() {
        return screen.scope();
    }

    /**
     * Retrieves the backing screen used for identity checks and Minecraft initialization.
     *
     * @return adapter's non-null Minecraft screen
     */
    public GuiScreen getGuiScreen() {
        return screen.getGuiScreen();
    }

    /**
     * Initializes Minecraft screen size/world, then notifies the adapter of layout changes. This can call the screen's
     * initGui, so use only on first layout or a requested resize.
     *
     * @param guiWidth new width in scaled GUI units
     * @param guiHeight new height in scaled GUI units
     */
    public void resize(final int guiWidth, final int guiHeight) {
        initialized = false;
        this.width = guiWidth;
        this.height = guiHeight;
        this.resizeRequested = false;

        screen.getGuiScreen().setWorldAndResolution(mc, guiWidth, guiHeight);
        screen.onResize(width, height);
        initialized = true;
    }

    /**
     * Disposes the owned adapter at most once, even if its callback throws or recurses. Callback failures propagate to
     * the stack/window responsible for cleanup.
     */
    public void dispose() {
        if (disposed)
            return;
        disposed = true;
        screen.dispose();
    }

    /**
     * Tests whether screen initialization is missing or stale.
     *
     * @param width desired scaled GUI width
     * @param height desired scaled GUI height
     * @return true for changed dimensions or an explicit relayout request
     */
    public boolean needsResize(final int width, final int height) {
        return resizeRequested || this.width != width || this.height != height || screen.getGuiScreen().width != width
                || screen.getGuiScreen().height != height;
    }

    /**
     * Delegates drawing while suppressing this screen's ordinary vanilla background. The marker is cleared even on
     * failure. This single global marker is not a general-purpose nested drawing stack; callers draw hosted entries
     * sequentially.
     *
     * @param mc current Minecraft client
     * @param mouseX pointer X in GUI units
     * @param mouseY pointer Y in GUI units from the top
     * @param partialTicks fractional tick for animation
     * @param now current frame timestamp in milliseconds
     */
    public void draw(Minecraft mc, int mouseX, int mouseY, float partialTicks, long now) {
        bgSuppressed = screen.getGuiScreen();
        try {
            screen.draw(mc, mouseX, mouseY, partialTicks, now);
        } finally {
            bgSuppressed = null;
        }
    }

    /**
     * Reports successful layout without treating a failed initialization as ready.
     *
     * @return true after layout succeeds and before disposal
     */
    public boolean isInitialized() {
        return initialized && !disposed;
    }

    /** Marks the screen for initialization on its next hosted frame. */
    public void requestResize() {
        resizeRequested = true;
    }

    /** Delegates one client-tick update within the caller's already-entered scopes. */
    public void update() {
        screen.update();
    }

    /**
     * Gives the adapter this frame's consumable input within the caller's scopes.
     *
     * @param event borrowed mutable buffer; handlers may clear consumed fields
     * @param partialTicks fractional tick for input-related animation
     */
    public void dispatchInput(FrameEvent event, float partialTicks) {
        screen.onInput(event, partialTicks);
    }
}
