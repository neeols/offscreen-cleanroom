package com.sbancuz.offscreen.api;

import java.util.Collection;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import com.sbancuz.offscreen.core.Driver;
import com.sbancuz.offscreen.core.SessionRegistry;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.Minecraft;

/**
 * The entry point for opening and controlling independent desktop GUI windows.
 *
 * <p>
 * Think of a window as a small extra screen next to Minecraft. A {@link HostUI} teaches that window how to draw a
 * particular GUI and deliver input to it. {@link UIRegistry} chooses that adapter when you supply a screen object.
 *
 * <p>
 * Call this API on Minecraft's main client thread. These methods do not queue work from background threads, and
 * creating a window needs an initialized SDL video backend and Minecraft OpenGL context. A concurrent registry does not
 * make native window operations safe on arbitrary threads.
 *
 * <p>
 * Use {@link #open(Supplier)} for local screens. A GUI whose buttons or slots communicate with the server must use its
 * synchronized factory, such as {@link com.sbancuz.offscreen.integration.mui2.OffscreenSimpleFactory}. Creating another
 * visual window does not create another server container.
 *
 * <p>
 * Here, {@code MyClientScreen} stands for a screen class supplied by your addon. The
 * <a href="doc-files/start.html">first-window walkthrough</a> includes a complete {@code GuiScreen} example and its
 * imports.
 *
 * <pre tabindex="0" role="region" aria-label="Open and configure a window">{@code
 * Window window = OffscreenAPI.open(() -> new MyClientScreen());
 * if (OffscreenAPI.isOpen(window)) {
 *     OffscreenAPI.setTitle(window, "My addon");
 *     OffscreenAPI.resize(window, 960, 640);
 * }
 * }</pre>
 *
 * <p>
 * Keep the window reference in your client code. In a later client action, close it when it is no longer needed:
 *
 * <pre tabindex="0" role="region" aria-label="Close a window">{@code
 * OffscreenAPI.close(window);
 * }</pre>
 */
public final class OffscreenAPI {

    /** Prevents instances; all operations are available directly on the class. */
    private OffscreenAPI() {}

    /**
     * Creates a screen and opens it through the nearest registered adapter.
     *
     * <p>
     * The supplier runs immediately and exactly once. An unsupported or absent screen returns before allocating a
     * native window. The initial title is the screen's {@code toString()}; use {@link #setTitle(Window, String)} to
     * replace it. Directly hosting {@code GuiInventory} is rejected by the window, so check {@link #isOpen(Window)}
     * before treating the returned object as usable. Supplier and adapter-factory exceptions propagate to the caller;
     * they are not converted to null results.
     *
     * @param screenFactory non-null supplier of a fresh client-only screen
     * @return the created window, or null if the supplier or adapter returned null
     * @throws NullPointerException if screenFactory is null
     * @throws IllegalStateException if native window/context creation fails
     */
    public static @Nullable Window open(Supplier<?> screenFactory) {
        final Object screen = screenFactory.get();
        if (screen == null)
            return null;
        final HostUI ui = UIRegistry.resolve(screen);
        if (ui == null)
            return null;
        // Resolve first: a screen we cannot host should not leave an empty OS window.
        return attach(screen.toString(), ui);
    }

    /**
     * Opens a local screen using an explicitly supplied adapter factory.
     *
     * <p>
     * This bypasses registry lookup, which is useful for one special screen. Supplier/factory exceptions propagate to
     * the caller. The same client-thread, native-context and inventory restrictions as {@link #open(Supplier)} apply.
     *
     * @param <H> adapter type produced by the factory
     * @param screenFactory non-null screen supplier, invoked immediately once
     * @param factory adapter factory, required when the supplier returns a screen
     * @return the window, or null if either creation step returns null
     * @throws NullPointerException if a required supplier or factory is null
     * @throws IllegalStateException if native window/context creation fails
     */
    public static <H extends HostUI> @Nullable Window open(Supplier<?> screenFactory, HostUIFactory<H> factory) {
        final Object screen = screenFactory.get();
        if (screen == null)
            return null;
        final HostUI ui = factory.create(screen);
        if (ui == null)
            return null;
        return attach(screen.toString(), ui);
    }

    /**
     * Transfers the created adapter to a native owner. Failed native allocation must also release it.
     *
     * @param title initial native title
     * @param ui freshly constructed adapter
     * @return native window, possibly already closed by normal screen restrictions
     */
    private static Window attach(String title, HostUI ui) {
        return attach(title, ui, null);
    }

    /**
     * Transfers an adapter into an optionally customized native window with cleanup on failure.
     *
     * @param title native title
     * @param ui new owned adapter
     * @param chrome custom caption, or null for the native title bar
     * @return native owner
     */
    private static Window attach(String title, HostUI ui, @Nullable WindowChrome chrome) {
        Window window;
        try {
            window = new Window(title, chrome);
        } catch (RuntimeException | Error failure) {
            try {
                ui.dispose();
            } catch (Throwable cleanup) {
                if (cleanup != failure)
                    failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        try {
            window.setUI(ui);
            return window;
        } catch (RuntimeException | Error failure) {
            close(window);
            throw failure;
        }
    }

    /**
     * Releases a window and, if present, its server-bound session.
     *
     * <p>
     * The session gets the first chance to release its framework/network binding. It untracks itself before closing the
     * native window, preventing recursive disposal. Calling this again after closure is harmless.
     *
     * @param window window to close; null does nothing
     */
    public static void close(@Nullable Window window) {
        if (window == null)
            return;
        final Session session = SessionRegistry.INSTANCE.get(window);
        if (session != null)
            session.dispose();
        else
            window.requestClose();
    }

    /**
     * Releases a session and its native window without running a visual exit. Use on the client thread for reload,
     * world teardown or failed initialization. Closure requested inside a borrowed render callback completes when that
     * callback returns; its resources remain valid until then.
     *
     * @param window exact owner, or null
     */
    public static void closeImmediately(@Nullable Window window) {
        if (window == null)
            return;
        window.exitAnimation(null);
        try {
            close(window);
        } finally {
            window.destroy();
        }
    }

    /**
     * Destroys every window currently tracked by the client driver. Registered sessions observe their closed windows
     * during maintenance. Use {@link #close(Window)} when a specific session should be released immediately.
     */
    public static void closeAll() {
        Driver.INSTANCE.closeAll();
    }

    /**
     * Destroys tracked windows accepted by a filter, leaving other windows alone. The filter executes on the caller's
     * thread; its exceptions propagate.
     *
     * <p>
     * Like {@link #closeAll()}, this destroys windows directly. Use {@link #close(Window)} to release a window's
     * registered session before starting window cleanup.
     *
     * @param predicate selection rule; null closes nothing
     */
    public static void closeAll(@Nullable Predicate<Window> predicate) {
        if (predicate == null)
            return;
        Driver.INSTANCE.closeAll(predicate);
    }

    /**
     * Returns a read-only view of the driver's tracked windows. This is a live view, not a snapshot; contents change as
     * windows open or close.
     *
     * @return unmodifiable collection with unspecified iteration order
     */
    public static Collection<Window> getWindows() {
        return Driver.INSTANCE.getWindows();
    }

    /**
     * Counts currently tracked native windows.
     *
     * @return number of windows, including any awaiting a requested close
     */
    public static int getWindowCount() {
        return Driver.INSTANCE.getWindowCount();
    }

    /**
     * Looks up a window by its SDL window identifier. Identifiers describe this running process; do not save them as
     * persistent IDs.
     *
     * @param id native window ID
     * @return tracked window, or null if it is not registered
     */
    public static @Nullable Window getWindow(int id) {
        return Driver.INSTANCE.getWindow(id);
    }

    /**
     * Opens a local screen after configuring entrance/exit timelines, before the first visible frame.
     *
     * @param screenFactory fresh screen supplier
     * @param chrome optional custom caption
     * @param entrance finite entrance, or null
     * @param exit finite frozen exit, or null
     * @return exact native owner, or null for an absent/unsupported screen
     */
    public static @Nullable Window openAnimated(Supplier<?> screenFactory, @Nullable WindowChrome chrome,
            @Nullable com.sbancuz.offscreen.api.animation.Timeline entrance,
            @Nullable com.sbancuz.offscreen.api.animation.Timeline exit) {
        Object screen = screenFactory.get();
        if (screen == null)
            return null;
        HostUI ui = UIRegistry.resolve(screen);
        if (ui == null)
            return null;
        Window window = null;
        try {
            window = Window.hidden(screen.toString(), chrome, true);
            window.setUI(ui);
            if (exit != null)
                window.exitAnimation(exit);
            if (entrance != null)
                window.animations().play("entrance", entrance);
            window.show();
            return window;
        } catch (RuntimeException | Error failure) {
            if (window != null)
                window.destroy();
            else
                ui.dispose();
            throw failure;
        }
    }

    /**
     * Opens a local screen with opt-in custom chrome and independent caption alpha.
     *
     * @param screenFactory supplier of a fresh client-only screen
     * @param chrome immutable custom caption options
     * @return native owner, or null for an absent/unsupported screen
     */
    public static @Nullable Window openCustom(Supplier<?> screenFactory, WindowChrome chrome) {
        Object screen = screenFactory.get();
        if (screen == null)
            return null;
        HostUI ui = UIRegistry.resolve(screen);
        if (ui == null)
            return null;
        return attach(screen.toString(), ui, java.util.Objects.requireNonNull(chrome));
    }

    /**
     * Configures an existing caption; null restores the native operating-system bar.
     *
     * @param window native owner; null does nothing
     * @param chrome custom caption, or null for native chrome
     */
    public static void setChrome(@Nullable Window window, @Nullable WindowChrome chrome) {
        if (window != null)
            window.setChrome(chrome);
    }

    /**
     * Changes native edge-resizing permission without preventing programmatic resize.
     *
     * @param window native owner, or null
     * @param value allow dragging native edges
     * @return true if the live platform accepted the change
     */
    public static boolean setResizable(@Nullable Window window, boolean value) {
        return window != null && window.setResizable(value);
    }

    /**
     * Sets whole-window opacity; caption opacity is configured separately through WindowChrome.
     *
     * @param window native owner, or null
     * @param value finite zero-to-one opacity; zero is invisible but still open
     * @return true if the live platform accepted the change
     */
    public static boolean setOpacity(@Nullable Window window, float value) {
        return window != null && window.setOpacity(value);
    }

    /**
     * Sets a per-window desktop icon from the current client resource packs. Example:
     * {@code new ResourceLocation("my_addon", "textures/gui/window_icon.png")}. The PNG lives at
     * {@code assets/my_addon/textures/gui/window_icon.png}; use a square image such as 32 or 64 pixels with
     * transparency. Navigation and synchronized retries keep the icon because they reuse the same native window. Native
     * title-bar/taskbar presentation and application grouping remain controlled by the operating system.
     *
     * @param window native owner; null or closed returns false without reading the resource
     * @param resource client resource location, never a filesystem path
     * @return true if SDL accepted the image, false if unavailable or unsupported
     * @throws java.io.IOException if the resource is absent or is not a readable image
     * @throws IllegalArgumentException for an image larger than 1024 pixels on either axis
     */
    public static boolean setIcon(@Nullable Window window, net.minecraft.util.ResourceLocation resource)
            throws java.io.IOException {
        if (!isOpen(window))
            return false;
        try (var input = Minecraft.getMinecraft().getResourceManager().getResource(resource).getInputStream()) {
            var image = javax.imageio.ImageIO.read(input);
            if (image == null)
                throw new java.io.IOException("Unreadable window icon: " + resource);
            return window.setIcon(image);
        }
    }

    /**
     * Distinguishes native existence from successful screen initialization.
     *
     * @param window window to inspect; null reports CLOSED without a failure
     * @return immutable client-thread snapshot, including any retained failure
     */
    public static WindowStatus getStatus(@Nullable Window window) {
        return window == null ? new WindowStatus(WindowStatus.State.CLOSED, null, "") : window.getStatus();
    }

    /**
     * Checks successful layout and, for synchronized windows, the live server binding.
     *
     * @param window window to inspect, or null
     * @return false for loading, failed, uninitialized or closed windows
     */
    public static boolean isReady(@Nullable Window window) {
        return getStatus(window).state() == WindowStatus.State.READY;
    }

    /**
     * Checks whether a window still has a native handle and is not being destroyed. An OS close request can remain
     * pending until the next update/render pass. For a synchronized window, this can return true before its
     * server-provided panel arrives.
     *
     * @param window candidate window; null is treated as closed
     * @return true while the native window is open
     */
    public static boolean isOpen(@Nullable Window window) {
        return window != null && window.isOpen();
    }

    /**
     * Places an adapted child screen above the current screen in a window. The parent remains underneath and is shown
     * again when the child is popped.
     *
     * <p>
     * Use a fresh adapter and backing screen for each stack entry. Popping an entry disposes its adapter, so sharing
     * that adapter with another entry or window would leave the other owner using a disposed object. Once pushed, let
     * the window dispose it. If window is null, nothing is pushed and ownership stays with the caller.
     *
     * @param window open destination window; null does nothing
     * @param ui child adapter whose disposal is now owned by the window; null does nothing
     */
    public static void push(@Nullable Window window, @Nullable HostUI ui) {
        if (window == null || ui == null)
            return;
        window.push(ui);
    }

    /**
     * Creates and adapts a child screen before placing it on the window's stack. Missing screens or adapters leave the
     * existing stack unchanged. Supplier and adapter-factory exceptions propagate to the caller.
     *
     * @param window open destination window; null skips supplier execution
     * @param screenFactory immediate supplier of a fresh child screen; null does nothing
     */
    public static void push(@Nullable Window window, @Nullable Supplier<?> screenFactory) {
        if (window == null || screenFactory == null)
            return;
        final Object screen = screenFactory.get();
        if (screen == null)
            return;
        final HostUI ui = UIRegistry.resolve(screen);
        if (ui == null)
            return;
        window.push(ui);
    }

    /**
     * Closes the top child screen and returns to its parent. The root cannot be popped: close its whole window instead.
     *
     * @param window destination window; null does nothing
     * @return true if a child was removed; false if the window is null or has no child to remove
     */
    public static boolean pop(@Nullable Window window) {
        if (window == null)
            return false;
        return window.pop();
    }

    /**
     * Reads the adapter at the top of a window's navigation stack. This borrows the adapter; callers must not
     * independently dispose it or push it into another stack entry. Navigation can dispose the adapter while a caller
     * still holds this reference.
     *
     * @param window window to inspect, possibly null
     * @return current adapter, or null for no window or an empty stack
     */
    public static @Nullable HostUI getCurrentUI(@Nullable Window window) {
        if (window == null)
            return null;
        return window.getCurrentUI();
    }

    /**
     * Counts the root and all child screens retained by a window.
     *
     * @param window window to inspect, possibly null
     * @return stack size, or zero for null
     */
    public static int getScreenDepth(@Nullable Window window) {
        if (window == null)
            return 0;
        return window.getScreenDepth();
    }

    /**
     * Requests a native window size and schedules the current GUI for layout again. SDL window coordinates differ from
     * drawable pixels on high-density displays; Minecraft's GUI coordinates also depend on its GUI scale.
     *
     * @param window open window to resize; null does nothing
     * @param width requested positive width in SDL window coordinates
     * @param height requested positive height in SDL window coordinates
     */
    public static void resize(@Nullable Window window, int width, int height) {
        if (window == null)
            return;
        window.resize(width, height);
    }

    /**
     * Changes the native title bar and the title used by title searches.
     *
     * @param window open window; null does nothing
     * @param title new title; null leaves the title unchanged
     */
    public static void setTitle(@Nullable Window window, @Nullable String title) {
        if (window == null || title == null)
            return;
        window.setTitle(title);
    }

    /**
     * Sets the color used to clear the rendering surface before drawing the GUI. This is not a promise of
     * operating-system window transparency.
     *
     * <p>
     * The hosted screen draws over this color. A screen that paints an opaque background can cover it completely.
     *
     * @param window destination window; null does nothing
     * @param r red component, normally 0 to 1
     * @param g green component, normally 0 to 1
     * @param b blue component, normally 0 to 1
     * @param a alpha component, normally 0 to 1
     */
    public static void setClearColor(@Nullable Window window, float r, float g, float b, float a) {
        if (window == null)
            return;
        window.setClearColor(r, g, b, a);
    }

    /**
     * Sets the clear color using four packed bytes in {@code 0xAARRGGBB} order. For example, {@code 0xFFFF0000} is red
     * with full alpha: FF alpha, FF red, 00 green, and 00 blue.
     *
     * @param window destination window; null does nothing
     * @param argb alpha, red, green, and blue, each occupying eight bits
     * @see #setClearColor(Window, float, float, float, float)
     */
    public static void setClearColor(@Nullable Window window, int argb) {
        if (window == null)
            return;
        window.setClearColor(argb);
    }

    /**
     * Installs a drawing callback behind the hosted GUI. The callback runs during window rendering on the client
     * thread; keep it short and do not move its OpenGL work to a background thread.
     *
     * <p>
     * It runs after the surface is cleared and before the normal GUI projection is installed. Set up the projection and
     * drawing state the callback needs. The hosted screen draws afterward and can cover the result with its own opaque
     * background.
     *
     * @param window destination window; null does nothing
     * @param background drawing callback, or null to remove the custom background
     */
    public static void setBackground(@Nullable Window window, @Nullable Runnable background) {
        if (window == null)
            return;
        window.setBackground(background);
    }

    /**
     * Finds a tracked window whose title exactly matches the supplied string. Titles need not be unique, so duplicate
     * matches have unspecified order.
     *
     * @param title case-sensitive title; null matches nothing
     * @return first matching window encountered, or null
     */
    public static @Nullable Window findByTitle(@Nullable String title) {
        if (title == null)
            return null;
        for (Window w : Driver.INSTANCE.getWindows()) {
            if (w.getTitle().equals(title)) {
                return w;
            }
        }
        return null;
    }

    /**
     * Finds a tracked window by applying a custom rule to each title. The rule runs on the caller's thread and its
     * exceptions propagate.
     *
     * @param predicate title-matching rule; null matches nothing
     * @return first matching window encountered in unspecified order, or null
     */
    public static @Nullable Window findByTitle(@Nullable Predicate<String> predicate) {
        if (predicate == null)
            return null;
        for (Window w : Driver.INSTANCE.getWindows()) {
            if (predicate.test(w.getTitle())) {
                return w;
            }
        }
        return null;
    }
}
