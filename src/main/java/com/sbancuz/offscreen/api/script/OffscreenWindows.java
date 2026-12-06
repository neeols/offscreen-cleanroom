package com.sbancuz.offscreen.api.script;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared window facade for Java, Kotlin, Scala, Groovy and ZenScript. ZenScript imports it as
 * {@code mods.offscreencleanroom.Windows}.
 *
 * <p>
 * Screen and button declarations contain only ordinary data and script callbacks. Native GUI classes are confined to
 * the nested Client implementation and are reached only on a physical client. Each open creates a fresh GuiScreen;
 * buttons use the shared OffscreenButtons helper. Declare screens during setup and open them from client input
 * callbacks. When using ZenScript, load declarations in client startup scripts and restart after editing them.
 *
 * <p>
 * This facade owns only its own windows and GUI button bindings. It never closes another addon's windows or modifies
 * another addon's button instances. Server-backed inventory containers require a synchronized factory and are not made
 * safe merely by drawing them in a desktop window.
 */

public final class OffscreenWindows {
    /**
     * Samples current JVM heap usage without retaining history or allocating GUI resources.
     *
     * @return used heap in mebibytes; this is a momentary observation, not a memory limit
     */

    public static double usedHeapMiB() {
        Runtime runtime = Runtime.getRuntime();
        return (runtime.totalMemory() - runtime.freeMemory()) / (1024.0 * 1024.0);
    }

    /**
     * Returns the JVM heap ceiling for a stable graph scale.
     *
     * @return maximum heap in mebibytes; unlike current usage, this does not fluctuate with collection
     */

    public static double heapLimitMiB() {
        return Runtime.getRuntime().maxMemory() / (1024.0 * 1024.0);
    }

    /**
     * Startup button declarations read by the client GUI initialization listener.
     */
    private static final List<Binding> BINDINGS = new CopyOnWriteArrayList<>();
    /**
     * Native handles created only through this facade; released independently of other addons.
     */
    private static final List<Window> OWNED = new CopyOnWriteArrayList<>();
    /**
     * Prevents instances of this static script entry point.
     */
    private OffscreenWindows() {}

    /**
     * Validates script double precision before narrowing it to the native float API.
     *
     * @param value requested opacity
     * @return exactly bounded float opacity
     * @throws IllegalArgumentException for non-finite or out-of-range values
     */
    private static float checkedOpacity(double value) {
        if (!Double.isFinite(value) || value < 0 || value > 1)
            throw new IllegalArgumentException("Opacity must be finite and between 0 and 1");
        return (float) value;
    }

    /**
     * Creates opt-in custom caption settings; ordinary opens keep native OS chrome.
     *
     * @return reusable draft whose immutable value is copied into each open
     */

    public static Chrome chrome() {
        return new Chrome();
    }

    /**
     * Measures formatted text using Minecraft's currently installed font renderer.
     *
     * @param text complete formatted text
     * @return visible width in GUI units
     */

    public static int textWidth(String text) {
        requireClient();
        return Client.textWidth(Objects.requireNonNull(text));
    }

    /**
     * Opens a local declaration with custom chrome and independent caption transparency.
     *
     * @param screen local declaration
     * @param chrome custom caption settings
     * @return exact owned native handle
     */

    public static Window openCustom(Screen screen, Chrome chrome) {
        requireClient();
        return Client.open(Objects.requireNonNull(screen), Objects.requireNonNull(chrome).value);
    }

    /**
     * Configures entrance and exit before a fresh local declaration becomes visible.
     *
     * @param screen local declaration
     * @param chrome optional custom caption; null keeps native chrome
     * @param entrance optional finite entrance
     * @param exit optional finite exit
     * @return exact owned native handle
     */

    public static Window openAnimated(Screen screen, Chrome chrome, OffscreenAnimations.Animation entrance,
            OffscreenAnimations.Animation exit) {
        requireClient();
        return Client.open(Objects.requireNonNull(screen), chrome == null ? null : chrome.value,
                entrance == null ? null : entrance.value, exit == null ? null : exit.value);
    }

    /**
     * Starts an animated synchronized open. Waiting feedback is independent of animation completion/readiness.
     *
     * @param factoryName common registered factory name
     * @param chrome optional custom caption
     * @param entrance optional finite entrance
     * @param exit optional finite exit
     * @return owned handle, or null for a competing request/missing player
     */

    public static Window openSynchronizedAnimated(String factoryName, Chrome chrome,
            OffscreenAnimations.Animation entrance, OffscreenAnimations.Animation exit) {
        requireClient();
        if (!net.minecraftforge.fml.common.Loader.isModLoaded("modularui"))
            throw new IllegalStateException("Synchronized windows require ModularUI");
        return Synced.open(Objects.requireNonNull(factoryName), chrome == null ? null : chrome.value,
                entrance == null ? null : entrance.value, exit == null ? null : exit.value);
    }

    /**
     * Opens a synchronized factory with custom chrome from native creation onward.
     *
     * @param factoryName registered name on both sides
     * @param chrome custom caption settings
     * @return owned handle, or null while a competing request is pending
     */

    public static Window openSynchronizedCustom(String factoryName, Chrome chrome) {
        requireClient();
        if (!net.minecraftforge.fml.common.Loader.isModLoaded("modularui"))
            throw new IllegalStateException("Synchronized windows require ModularUI");
        return Synced.open(Objects.requireNonNull(factoryName), Objects.requireNonNull(chrome).value);
    }

    /** Reusable common-side custom-caption draft; each open captures an immutable value. */

    public static final class Chrome {
        /** Current immutable options; later draft changes cannot mutate an already opened window. */
        private com.sbancuz.offscreen.api.WindowChrome value = com.sbancuz.offscreen.api.WindowChrome.defaults();
        /** Creates opaque custom chrome with all three controls. */
        private Chrome() {}

        /**
         * Shows or hides the entire custom caption.
         *
         * @param value show the bar
         * @return this draft
         */

        public Chrome titleBar(boolean value) {
            this.value = this.value.titleBar(value);
            return this;
        }

        /**
         * Sets caption tint and text color.
         *
         * @param argb packed background ARGB, including its independent alpha
         * @param rgb packed text RGB
         * @return this draft
         */

        public Chrome colors(int argb, int rgb) {
            value = value.colors(argb, rgb);
            return this;
        }

        /**
         * Selects any of the eight independent control combinations.
         *
         * @param minimize show Minimize
         * @param middle show Maximize/Fullscreen
         * @param close show Close
         * @return this draft
         */

        public Chrome buttons(boolean minimize, boolean middle, boolean close) {
            value = value.buttons(minimize, middle, close);
            return this;
        }

        /**
         * Sets native edge resizing permission.
         *
         * @param value allow resizing
         * @return this draft
         */

        public Chrome resizable(boolean value) {
            this.value = this.value.resizable(value);
            return this;
        }

        /**
         * Chooses true fullscreen or ordinary maximize for the middle control.
         *
         * @param value use fullscreen
         * @return this draft
         */

        public Chrome fullscreenButton(boolean value) {
            this.value = this.value.fullscreenButton(value);
            return this;
        }

        /**
         * Fades the custom caption independently of the content.
         *
         * @param value finite opacity from zero to one
         * @return this draft
         */

        public Chrome opacity(double value) {
            this.value = this.value.opacity(checkedOpacity(value));
            return this;
        }
    }

    /**
     * Declares a synchronized panel during common startup on both sides.
     *
     * @param name unique factory name
     * @param modId addon owner
     * @param width panel width
     * @param height panel height
     * @return mutable declaration, registered once after configuration
     */

    public static OffscreenPanel panel(String name, String modId, int width, int height) {
        return new OffscreenPanel(name, modId, width, height);
    }

    /**
     * Describes a fresh client-only screen without allocating a native window or loading GUI classes.
     *
     *
     * @param title desktop title
     * @param width positive logical desktop width, not scaled GUI width
     * @param height positive logical desktop height
     * @return mutable declaration to finish before opening or installing its pop-out button
     */

    public static Screen screen(String title, int width, int height) {
        return new Screen(title, width, height);
    }

    /**
     * Adds a pop-out button to any GuiScreen class by its full class name, preserving that screen's existing controls.
     * The declaration takes effect immediately. Coordinates use that GUI's normal scaled units.
     *
     *
     * @param guiClass fully qualified GuiScreen class name; superclass matches are accepted
     * @param text visible button label
     * @param x left edge in GUI units
     * @param y top edge
     * @param width positive button width
     * @param height positive button height
     * @param screen local screen declaration; each click creates a fresh backing GUI and native window
     * @return appearance configuration for the newly declared button
     */

    public static Button buttonOn(String guiClass, String text, int x, int y, int width, int height, Screen screen) {
        Button button = new Button(text, x, y, width, height, null);
        Binding binding = new Binding(Objects.requireNonNull(guiClass), button, Objects.requireNonNull(screen));
        {
            BINDINGS.add(binding);
            if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isClient())
                Client.listen();
        }
        return button;
    }

    /**
     * Opens a declaration immediately on the main client thread; use a client GUI or input callback.
     *
     *
     * @param screen completed local screen declaration
     * @return owned native-window handle
     * @throws IllegalStateException on a server, worker thread or failed native setup
     */

    public static Window open(Screen screen) {
        requireClient();
        return Client.open(Objects.requireNonNull(screen));
    }

    /**
     * Opens an addon-registered ModularUI OffscreenSimpleFactory through its real server handshake. Register the
     * factory on both sides in the addon; scripts can also declare one with {@link #panel}. Repeated requests reuse
     * this facade's pending handle without taking ownership from another addon.
     *
     *
     * @param factoryName exact registered factory name
     * @return owned handle, or null when the normal factory cannot open yet
     */

    public static Window openSynchronized(String factoryName) {
        requireClient();
        if (!net.minecraftforge.fml.common.Loader.isModLoaded("modularui"))
            throw new IllegalStateException("Synchronized windows require ModularUI");
        return Synced.open(Objects.requireNonNull(factoryName));
    }

    /**
     * Lists only this facade's live windows, without exposing another addon's ownership.
     *
     *
     * @return detached array of exact owned handles
     */

    public static Window[] windows() {
        requireClient();
        OWNED.removeIf(window -> !window.isOpen());
        return OWNED.toArray(Window[]::new);
    }

    /**
     * Closes only this facade's windows, leaving all Java/Groovy/addon-owned windows alone.
     */

    public static void closeAll() {
        requireClient();
        for (Window window : List.copyOf(OWNED))
            window.close();
    }

    /**
     * Removes only this facade's declared GUI buttons; existing windows and other mods' controls remain intact.
     */

    public static void clearButtons() {
        BINDINGS.clear();
    }

    /** Enforces the same physical-client/thread boundary for optional visual facades. */
    static void checkClient() {
        requireClient();
    }

    /**
     * Guards client-only operations before the nested implementation's GUI symbols are linked on a server.
     *
     *
     * @throws IllegalStateException when the physical process is a server
     */
    private static void requireClient() {
        if (!net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isClient())
            throw new IllegalStateException("Offscreen ZenScript window operations are client-only");
        Client.requireThread();
    }

    /**
     * An action invoked by a particular opened screen instance, with that instance's exact window handle.
     */

    @FunctionalInterface
    public interface Action {
        /**
         * Runs on Minecraft's client thread after an accepted click.
         *
         *
         * @param window exact window containing the clicked button
         */

        void run(Window window);
    }

    /**
     * Completely custom button painter using native rectangles, text, images and optional built-in layers.
     */

    @FunctionalInterface
    public interface Painter {
        /**
         * Draws synchronously inside the shared helper's graphics-state scope.
         *
         *
         * @param draw transient drawing context; never retain it for a later tick or worker callback
         */

        void paint(Draw draw);
    }

    /**
     * Transient custom-paint context. Coordinates are absolute scaled GUI units, not native desktop pixels. A retained
     * context rejects use once its callback ends. The native helper restores attributes, matrices and the Minecraft GL
     * cache; custom painting must not change GL contexts or framebuffers.
     */

    public static final class Draw {
        /**
         * Opaque native shared draw context; never linked by a common-side declaration.
         */
        private final Object nativeDraw;
        /**
         * True only for the synchronous custom paint invocation.
         */
        private boolean active = true;
        /**
         * Borrows a current draw without transferring ownership.
         *
         *
         * @param nativeDraw native shared helper context
         */
        private Draw(Object nativeDraw) {
            this.nativeDraw = nativeDraw;
        }

        /**
         * Checks lifetime before reaching client-only drawing.
         *
         *
         * @throws IllegalStateException after callback completion or outside the client thread
         */
        private void check() {
            if (!active)
                throw new IllegalStateException("Paint context is no longer active");
            requireClient();
        }

        /**
         * Reads the current button left edge.
         *
         *
         * @return button left edge in GUI units
         */

        public int getX() {
            check();
            return Client.draw(this).x();
        }

        /**
         * Reads the current button top edge.
         *
         *
         * @return button top edge in GUI units
         */

        public int getY() {
            check();
            return Client.draw(this).y();
        }

        /**
         * Reads the current button width.
         *
         *
         * @return current button width
         */

        public int getWidth() {
            check();
            return Client.draw(this).width();
        }

        /**
         * Reads the current button height.
         *
         *
         * @return current button height
         */

        public int getHeight() {
            check();
            return Client.draw(this).height();
        }

        /**
         * Borrows typed values belonging to this exact owner.
         *
         *
         * @return normal, hovered, pressed, disabled or focused
         */

        public String getState() {
            check();
            return Client.draw(this).state().name().toLowerCase(Locale.ROOT);
        }

        /**
         * Reads the current configured label.
         *
         *
         * @return live configured label for a custom painter
         */

        public String getLabel() {
            check();
            return Client.draw(this).label();
        }

        /**
         * Draws the configured shared vanilla or flat background layer.
         */

        public void background() {
            check();
            Client.draw(this).background();
        }

        /**
         * Draws the configured shared image and label layer.
         */

        public void content() {
            check();
            Client.draw(this).content();
        }

        /**
         * Draws an arbitrary solid rectangle, allowing fully custom shapes and state treatments.
         *
         *
         * @param x left edge
         * @param y top edge
         * @param width width
         * @param height height
         * @param argb packed ARGB
         */

        public void rect(int x, int y, int width, int height, int argb) {
            check();
            Client.rect(x, y, width, height, argb);
        }

        /**
         * Draws text with the configured resource-aware font.
         *
         *
         * @param value text
         * @param x left edge
         * @param y top edge
         * @param argb packed ARGB
         * @param shadow native text shadow
         */

        public void text(String value, int x, int y, int argb, boolean shadow) {
            check();
            Client.draw(this).font().drawString(value, x, y, argb, shadow);
        }

        /**
         * Draws a whole resource texture without requiring atlas coordinates.
         *
         *
         * @param texture resource location
         * @param x left edge
         * @param y top edge
         * @param width width
         * @param height height
         */

        public void image(String texture, int x, int y, int width, int height) {
            check();
            Client.image(texture, x, y, width, height, 0, 0, 1, 1, -1);
        }

        /**
         * Draws a tinted atlas region; UV coordinates and source extents are normalized fractions.
         *
         *
         * @param texture resource location
         * @param x left
         * @param y top
         * @param width display width
         * @param height display height
         * @param u source left
         * @param v source top
         * @param uWidth source width
         * @param vHeight source height
         * @param tint packed ARGB
         */

        public void atlas(String texture, int x, int y, int width, int height, double u, double v, double uWidth,
                double vHeight, int tint) {
            check();
            Client.image(texture, x, y, width, height, (float) u, (float) v, (float) uWidth, (float) vHeight, tint);
        }
    }

    /**
     * A screen callback. Returning true consumes key, text or pointer input before vanilla handling.
     */

    @FunctionalInterface
    public interface ScreenHandler {
        /**
         * Handles one event synchronously on the client thread.
         *
         *
         * @param event immutable event values and a drawing context valid only during a draw callback
         * @return true to consume input; ignored for draw, resize, tick and close
         */

        boolean handle(ScreenEvent event);
    }

    /**
     * Screen-wide lifecycle, input and drawing context. Retained values are safe; drawing expires after dispatch.
     */

    public static final class ScreenEvent {
        /**
         * Exact containing window, shared by every stack entry in that window.
         */
        private final Window window;
        /**
         * Returns event window.
         *
         *
         * @return event window
         */

        public Window getWindow() {
            return window;
        }
        /**
         * draw, resize, tick, close, key, text, click, release, drag or scroll.
         */
        private final String kind;
        /**
         * Returns event kind.
         *
         *
         * @return event kind
         */

        public String getKind() {
            return kind;
        }
        /**
         * Current scaled GUI width.
         */
        private final int width;
        /**
         * Returns event width.
         *
         *
         * @return event width
         */

        public int getWidth() {
            return width;
        }
        /**
         * Current scaled GUI height.
         */
        private final int height;
        /**
         * Returns event height.
         *
         *
         * @return event height
         */

        public int getHeight() {
            return height;
        }
        /**
         * Pointer x in scaled GUI units, or zero for non-pointer events.
         */
        private final int x;
        /**
         * Returns event x.
         *
         *
         * @return event x
         */

        public int getX() {
            return x;
        }
        /**
         * Pointer y in scaled GUI units, or zero for non-pointer events.
         */
        private final int y;
        /**
         * Returns event y.
         *
         *
         * @return event y
         */

        public int getY() {
            return y;
        }
        /**
         * Mouse button, key code, or signed scroll step according to kind.
         */
        private final int code;
        /**
         * Returns event code.
         *
         *
         * @return event code
         */

        public int getCode() {
            return code;
        }
        /**
         * Key-down state; false for release and non-key events.
         */
        private final boolean pressed;
        /**
         * Returns event pressed.
         *
         *
         * @return event pressed
         */

        public boolean getPressed() {
            return pressed;
        }
        /**
         * Decoded Unicode input for text events; empty otherwise.
         */
        private final String text;
        /**
         * Returns event text.
         *
         *
         * @return event text
         */

        public String getText() {
            return text;
        }
        /**
         * Drag duration in milliseconds, zero otherwise.
         */
        private final long heldMillis;
        /**
         * Returns event heldMillis.
         *
         *
         * @return event heldMillis
         */

        public long getHeldMillis() {
            return heldMillis;
        }
        /**
         * Frame interpolation fraction for draw events.
         */
        private final float partialTicks;
        /**
         * Returns event partialTicks.
         *
         *
         * @return event partialTicks
         */

        public float getPartialTicks() {
            return partialTicks;
        }
        /**
         * Native SDL key code; zero for events other than physical key transitions.
         */
        private final int nativeKey;
        /**
         * SDL scancode for held-key polling; zero for other events.
         */
        private final int scancode;
        /**
         * SDL modifier bitmask copied from the physical key event.
         */
        private final int modifiers;
        /**
         * Reads the native SDL key code.
         *
         *
         * @return key code, or zero for non-key events
         */

        public int getNativeKey() {
            return nativeKey;
        }

        /**
         * Reads the native scancode, matching Window.keyDown input.
         *
         *
         * @return SDL scancode, or zero for non-key events
         */

        public int getScancode() {
            return scancode;
        }

        /**
         * Reads modifier state at the time of this key transition.
         *
         *
         * @return SDL modifier bitmask, or zero for non-key events
         */

        public int getModifiers() {
            return modifiers;
        }
        /**
         * Opaque client screen used only while drawing.
         */
        private final Object screen;
        /**
         * Ends drawing access even when the script callback throws.
         */
        private boolean active = true;

        /**
         * Captures a single dispatch without retaining mutable native input events.
         *
         *
         * @param window exact owner
         * @param kind event name
         * @param width scaled width
         * @param height scaled height
         * @param x pointer x
         * @param y pointer y
         * @param code key, mouse button or scroll step
         * @param pressed physical key state
         * @param text decoded input
         * @param heldMillis drag duration
         * @param partialTicks interpolation fraction
         * @param screen borrowed drawing target
         * @param nativeKey SDL key code
         * @param scancode SDL scancode
         * @param modifiers SDL modifier bitmask
         */
        private ScreenEvent(Window window, String kind, int width, int height, int x, int y, int code, boolean pressed,
                String text, long heldMillis, float partialTicks, Object screen, int nativeKey, int scancode,
                int modifiers) {
            this.window = window;
            this.kind = kind;
            this.width = width;
            this.height = height;
            this.x = x;
            this.y = y;
            this.code = code;
            this.pressed = pressed;
            this.text = text;
            this.heldMillis = heldMillis;
            this.partialTicks = partialTicks;
            this.screen = screen;
            this.nativeKey = nativeKey;
            this.scancode = scancode;
            this.modifiers = modifiers;
        }

        /**
         * Looks up a widget belonging to the screen which emitted this callback.
         *
         * @param id screen-local stable ID
         * @return live instance; disposal expires it
         */

        public Widget widget(String id) {
            if (!active)
                throw new IllegalStateException("Screen callback expired");
            return new Widget(((com.sbancuz.offscreen.api.widgets.WidgetScreen) screen).widgets().widget(id));
        }

        /**
         * Borrows the emitting window's values for this callback only.
         *
         * @return state context which expires when the callback returns
         */

        public State getState() {
            if (!active)
                throw new IllegalStateException("Screen callback expired");
            var tree = ((com.sbancuz.offscreen.api.widgets.WidgetScreen) screen).widgets();
            return new State(tree.state(), () -> active && tree.isOpen());
        }

        /**
         * Rejects drawing outside this synchronous draw callback.
         */
        private void requireDraw() {
            if (!active || !kind.equals("draw"))
                throw new IllegalStateException("Draw only inside the draw callback");
            requireClient();
        }

        /**
         * Draws a solid rectangle in scaled GUI coordinates.
         *
         *
         * @param x left
         * @param y top
         * @param width rectangle width
         * @param height rectangle height
         * @param argb packed ARGB
         */

        public void rect(int x, int y, int width, int height, int argb) {
            requireDraw();
            Client.rect(x, y, width, height, argb);
        }

        /**
         * Draws dynamic text with Minecraft's current resource font.
         *
         *
         * @param value text
         * @param x left
         * @param y top
         * @param argb packed ARGB
         * @param shadow whether to add a shadow
         */

        public void text(String value, int x, int y, int argb, boolean shadow) {
            requireDraw();
            ((NativeScreen) screen).drawText(value, x, y, argb, shadow);
        }

        /**
         * Draws inside a GUI-space clip, intersected with the caller's existing scissor. Nested calls and callback
         * failures restore the previous graphics state. The callback receives this same borrowed event and must not
         * retain it.
         *
         * @param x viewport left in GUI units
         * @param y viewport top in GUI units
         * @param width viewport width, nonnegative
         * @param height viewport height, nonnegative
         * @param painter synchronous drawing callback; its boolean return is ignored
         */

        public void clipped(int x, int y, int width, int height, ScreenHandler painter) {
            requireDraw();
            if (width < 0 || height < 0)
                throw new IllegalArgumentException("Negative clip size");
            java.util.Objects.requireNonNull(painter);
            int[] viewport = new int[4], previous = new int[4];
            org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_VIEWPORT, viewport);
            org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_SCISSOR_BOX, previous);
            boolean enabled = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
            double sx = viewport[2] / (double) Math.max(1, this.width);
            double sy = viewport[3] / (double) Math.max(1, this.height);
            int left = viewport[0] + (int) Math.floor(x * sx);
            int right = viewport[0] + (int) Math.ceil(((double) x + width) * sx);
            int bottom = viewport[1] + viewport[3] - (int) Math.ceil(((double) y + height) * sy);
            int top = viewport[1] + viewport[3] - (int) Math.floor(y * sy);
            if (enabled) {
                left = Math.max(left, previous[0]);
                bottom = Math.max(bottom, previous[1]);
                right = Math.min(right, previous[0] + previous[2]);
                top = Math.min(top, previous[1] + previous[3]);
            }
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
            org.lwjgl.opengl.GL11.glScissor(left, bottom, Math.max(0, right - left), Math.max(0, top - bottom));
            try {
                painter.handle(this);
            } finally {
                org.lwjgl.opengl.GL11.glScissor(previous[0], previous[1], previous[2], previous[3]);
                if (!enabled)
                    org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
            }
        }

        /**
         * Draws a complete resource texture.
         *
         *
         * @param texture resource identifier
         * @param x left
         * @param y top
         * @param width display width
         * @param height display height
         */

        public void image(String texture, int x, int y, int width, int height) {
            requireDraw();
            Client.image(texture, x, y, width, height, 0, 0, 1, 1, -1);
        }
    }

    /**
     * Mutable local screen declaration; complete layout before opening or binding it to a GUI.
     */

    public static final class Screen {
        /**
         * Typed defaults copied independently into each newly opened window.
         */
        private final com.sbancuz.offscreen.api.WindowState defaults = new com.sbancuz.offscreen.api.WindowState();
        /**
         * Widget prototypes frozen separately for each opened screen.
         */
        private final List<Control> controls = new ArrayList<>();
        /**
         * Reads get defaults.
         *
         * @return initial values for future opens; changing defaults never edits an existing window
         */

        public State getDefaults() {
            return new State(defaults);
        }

        /**
         * Declares an independently editable text field.
         *
         * @param id stable widget ID
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param initial initial text
         * @return authoring control
         */

        public Control textField(String id, int x, int y, int width, int height, String initial) {
            return control(com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind.TEXT_FIELD, id, x, y, width, height)
                    .initial(initial);
        }

        /**
         * Declares a bounded numeric slider.
         *
         * @param id stable ID
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param minimum lower bound
         * @param maximum upper bound
         * @param step increment
         * @param initial initial numeric value
         * @return authoring control
         */

        public Control slider(String id, int x, int y, int width, int height, double minimum, double maximum,
                double step, double initial) {
            Control control = control(com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind.SLIDER, id, x, y, width,
                    height);
            control.builder.range(minimum, maximum, step).initial(initial);
            return control;
        }

        /**
         * Declares a checkbox.
         *
         * @param id stable ID
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param initial initial checked state
         * @return authoring control
         */

        public Control checkbox(String id, int x, int y, int width, int height, boolean initial) {
            return control(com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind.CHECKBOX, id, x, y, width, height)
                    .initial(initial);
        }

        /**
         * Declares a selectable list with detached, unique stable values.
         *
         * @param id stable ID
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param choices values to show
         * @return authoring control
         */

        public Control list(String id, int x, int y, int width, int height, String[] choices) {
            Control control = control(com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind.LIST, id, x, y, width, height);
            control.builder.choices(List.of(choices.clone()));
            return control;
        }

        /**
         * Declares a scroll viewport; move declared controls into it with add.
         *
         * @param id stable ID
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @return authoring container
         */

        public Control scrollPanel(String id, int x, int y, int width, int height) {
            return control(com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind.SCROLL, id, x, y, width, height);
        }

        /**
         * Creates one shared-model prototype.
         *
         * @param kind control category
         * @param id stable ID
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @return registered authoring control
         */
        private Control control(com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind kind, String id, int x, int y,
                int width, int height) {
            Control control = new Control(this,
                    com.sbancuz.offscreen.api.widgets.WidgetSpec.widget(kind, id, x, y, width, height));
            controls.add(control);
            return control;
        }

        /**
         * Reads widget specs.
         *
         * @return detached root widget declarations, validated before native allocation
         */
        private List<com.sbancuz.offscreen.api.widgets.WidgetSpec> widgetSpecs() {
            return controls.stream().map(Control::build).toList();
        }

        /**
         * Callbacks keyed by lifecycle or input kind; configured before opening.
         */
        private final Map<String, ScreenHandler> handlers = new HashMap<>();
        /**
         * Installs or replaces a callback for the complete screen, independently of buttons.
         *
         *
         * @param kind draw, resize, tick, close, key, text, click, release, drag or scroll
         * @param handler synchronous client-thread callback; true consumes input
         * @return this declaration
         */

        public Screen on(String kind, ScreenHandler handler) {
            if (!Set.of("draw", "resize", "tick", "close", "key", "text", "click", "release", "drag", "scroll")
                    .contains(kind))
                throw new IllegalArgumentException("Unknown screen event: " + kind);
            handlers.put(kind, Objects.requireNonNull(handler));
            return this;
        }
        /**
         * Desktop title.
         */
        private final String title;
        /**
         * Requested logical window width.
         */
        private final int width;
        /**
         * Requested logical window height.
         */
        private final int height;
        /**
         * Opaque or translucent native GUI background.
         */
        private int background = 0xFF101724;
        /**
         * Static text/rectangle/image drawing operations in authored order.
         */
        private final List<Element> elements = new ArrayList<>();
        /**
         * Shared button declarations in authored order.
         */
        private final List<Button> buttons = new ArrayList<>();
        /**
         * Creates only data and validates window dimensions.
         *
         *
         * @param title desktop title
         * @param width positive logical width
         * @param height positive logical height
         */
        private Screen(String title, int width, int height) {
            this.title = Objects.requireNonNull(title);
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Window dimensions must be positive");
            this.width = width;
            this.height = height;
        }

        /**
         * Sets the GUI background, independent of every button's appearance.
         *
         *
         * @param argb packed ARGB
         * @return this screen declaration
         */

        public Screen background(int argb) {
            background = argb;
            return this;
        }

        /**
         * Adds native-font text in scaled GUI coordinates.
         *
         *
         * @param value text
         * @param x left
         * @param y top
         * @param argb packed ARGB
         * @return this declaration
         */

        public Screen text(String value, int x, int y, int argb) {
            elements.add(new Element("text", Objects.requireNonNull(value), x, y, 0, 0, argb));
            return this;
        }

        /**
         * Adds a solid rectangle for custom screen artwork or panels.
         *
         *
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param argb packed ARGB
         * @return this declaration
         */

        public Screen rect(int x, int y, int width, int height, int argb) {
            elements.add(new Element("rect", "", x, y, width, height, argb));
            return this;
        }

        /**
         * Adds a complete resource image.
         *
         *
         * @param texture resource location
         * @param x left
         * @param y top
         * @param width displayed width
         * @param height displayed height
         * @return this declaration
         */

        public Screen image(String texture, int x, int y, int width, int height) {
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Image dimensions must be positive");
            new net.minecraft.util.ResourceLocation(texture);
            elements.add(new Element("image", Objects.requireNonNull(texture), x, y, width, height, -1));
            return this;
        }

        /**
         * Adds a shared button whose callback receives the exact opened window instance containing it.
         *
         *
         * @param text label
         * @param x left
         * @param y top
         * @param width positive width
         * @param height positive height
         * @param action main-client-thread click callback
         * @return its live appearance declaration
         */

        public Button button(String text, int x, int y, int width, int height, Action action) {
            Button button = new Button(text, x, y, width, height, Objects.requireNonNull(action));
            buttons.add(button);
            return button;
        }

        /**
         * Opens a new backing screen and desktop window using this completed declaration.
         *
         *
         * @return exact owned native handle
         * @throws IllegalStateException outside the main client thread
         */

        public Window open() {
            return OffscreenWindows.open(this);
        }
    }

    /**
     * Typed named values; live instances expire when their window is disposed.
     */

    public static final class State {
        /**
         * Common scalar store, with no client-only type in this wrapper's signatures.
         */
        private final com.sbancuz.offscreen.api.WindowState value;
        /**
         * Optional borrowed-context guard; default/window handles use their own store lifetime.
         */
        private final java.util.function.BooleanSupplier live;
        /**
         * Retains a scalar store plus the lifetime of the context exposing it.
         *
         * @param value exact owner store
         * @param live context lifetime guard
         */
        private State(com.sbancuz.offscreen.api.WindowState value, java.util.function.BooleanSupplier live) {
            this.value = value;
            this.live = live;
        }

        /**
         * Rejects state retained from an expired callback or disposed screen.
         */
        private void check() {
            if (!live.getAsBoolean() || !value.isOpen())
                throw new IllegalStateException("State context expired");
        }

        /**
         * Wraps one owner’s typed values without copying them to another owner.
         *
         * @param value defaults or instance-owned values
         */
        private State(com.sbancuz.offscreen.api.WindowState value) {
            this(value, value::isOpen);
        }

        /**
         * Declares text or updates its existing typed binding.
         *
         * @param key binding name
         * @return current String value
         */

        public String text(String key) {
            check();
            return value.text(key);
        }

        /**
         * Declares text or updates its existing typed binding.
         *
         * @param key binding name
         * @param next new String value
         */

        public void text(String key, String next) {
            check();
            value.text(key, next);
        }

        /**
         * Declares or updates a boolean binding.
         *
         * @param key binding name
         * @return current boolean value
         */

        public boolean flag(String key) {
            check();
            return value.flag(key);
        }

        /**
         * Declares or updates a boolean binding.
         *
         * @param key binding name
         * @param next new boolean value
         */

        public void flag(String key, boolean next) {
            check();
            value.flag(key, next);
        }

        /**
         * Reads or writes a named integer without changing its declared type.
         *
         * @param key binding name
         * @return current int value
         */

        public int integer(String key) {
            check();
            return value.integer(key);
        }

        /**
         * Reads or writes a named integer without changing its declared type.
         *
         * @param key binding name
         * @param next new int value
         */

        public void integer(String key, int next) {
            check();
            value.integer(key, next);
        }

        /**
         * Reads or writes a named long integer without changing its declared type.
         *
         * @param key binding name
         * @return current long value
         */

        public long longValue(String key) {
            check();
            return value.longValue(key);
        }

        /**
         * Reads or writes a named long integer without changing its declared type.
         *
         * @param key binding name
         * @param next new long value
         */

        public void longValue(String key, long next) {
            check();
            value.longValue(key, next);
        }

        /**
         * Declares a bounded number or updates its existing typed binding.
         *
         * @param key binding name
         * @return current double value
         */

        public double number(String key) {
            check();
            return value.number(key);
        }

        /**
         * Declares a bounded number or updates its existing typed binding.
         *
         * @param key binding name
         * @param next new double value
         */

        public void number(String key, double next) {
            check();
            value.number(key, next);
        }
    }

    /**
     * Synchronous instance-specific widget change callback.
     */

    @FunctionalInterface
    public interface WidgetAction {
        /**
         * Sets the callback for accepted value changes.
         *
         * @param widget exact changed instance; it expires on screen disposal
         */

        void changed(Widget widget);
    }

    /**
     * Text validation runs before changing a bound value.
     */

    @FunctionalInterface
    public interface TextValidator {
        /**
         * Checks this exact owner and its current lifecycle constraints.
         *
         * @param text complete proposed text
         * @return whether accepted
         */

        boolean accepts(String text);
    }

    /**
     * Mutable widget prototype. Building a screen snapshots it without sharing input state.
     */

    public static final class Control {
        /**
         * Exact owner of this contribution.
         */
        private final Screen owner;
        /**
         * Unpublished authoring builder.
         */
        private final com.sbancuz.offscreen.api.widgets.WidgetSpec.Builder builder;
        /**
         * Relative child declarations.
         */
        private final List<Control> children = new ArrayList<>();
        /**
         * Retains authoring options for one reusable widget declaration.
         *
         * @param owner declaring screen
         * @param builder shared authoring builder
         */
        private Control(Screen owner, com.sbancuz.offscreen.api.widgets.WidgetSpec.Builder builder) {
            this.owner = owner;
            this.builder = builder;
        }

        /**
         * Chooses the default value used when this binding is first created.
         *
         * @param value type-correct initial scalar
         * @return this prototype
         */
        private Control initial(Object value) {
            builder.initial(value);
            return this;
        }

        /**
         * Connects this control to a named value in its own window.
         *
         * @param key window-state binding
         * @return this prototype
         */

        public Control bind(String key) {
            builder.bind(key);
            return this;
        }

        /**
         * Sets the visible label or hint.
         *
         * @param value visible label or hint
         * @return this prototype
         */

        public Control label(String value) {
            builder.label(value);
            return this;
        }

        /**
         * Limits editable text by complete Unicode code points.
         *
         * @param value maximum Unicode code-point length
         * @return this prototype
         */

        public Control maxLength(int value) {
            builder.maxLength(value);
            return this;
        }

        /**
         * Sets the acceptance rule checked before text changes.
         *
         * @param validator text acceptance predicate
         * @return this prototype
         */

        public Control validate(TextValidator validator) {
            builder.validate(validator::accepts);
            return this;
        }

        /**
         * Sets the callback for accepted value changes.
         *
         * @param callback live-instance change callback
         * @return this prototype
         */

        public Control changed(WidgetAction callback) {
            builder.changed(widget -> callback.changed(new Widget(widget)));
            return this;
        }

        /**
         * Moves another control into this scroll panel. Child geometry is relative to this panel.
         *
         * @param child same-screen child prototype, not already nested
         * @return this container
         */

        public Control add(Control child) {
            if (child == this || child.owner != owner || !owner.controls.contains(child))
                throw new IllegalArgumentException("Child must be an unparented control from this screen");
            // A descendant cannot adopt an ancestor: only roots can be moved, and check the complete subtree too.
            if (child.contains(this))
                throw new IllegalArgumentException("Widget cycle");
            children.add(child);
            owner.controls.remove(child);
            return this;
        }

        /**
         * Tests whether this declaration contains the given child.
         *
         * @param control possible descendant
         * @return whether present
         */
        private boolean contains(Control control) {
            return this == control || children.stream().anyMatch(child -> child.contains(control));
        }

        /**
         * Freezes the completed authoring draft.
         *
         * @return immutable shared-model declaration
         */
        private com.sbancuz.offscreen.api.widgets.WidgetSpec build() {
            return builder.children(children.stream().map(Control::build).toList()).build();
        }
    }

    /**
     * Exact live widget instance, never a shared declaration.
     */

    public static final class Widget {
        /**
         * Starts an owner-specific animation through the shared timeline engine.
         *
         * @param name element-local identity
         * @param animation reusable plan
         * @return independent element receipt
         */

        public OffscreenAnimations.Handle animate(String name, OffscreenAnimations.Animation animation) {
            return new OffscreenAnimations.Handle(value.animations().play(name, animation.value));
        }
        /**
         * Value of the declared type.
         */
        private final com.sbancuz.offscreen.api.widgets.WidgetTree.Widget value;
        /**
         * Retains the exact live widget belonging to its screen.
         *
         * @param value exact live instance
         */
        private Widget(com.sbancuz.offscreen.api.widgets.WidgetTree.Widget value) {
            this.value = value;
        }

        /**
         * Returns this exact live widget’s stable identifier.
         *
         * @return stable ID
         */

        public String getId() {
            return value.id();
        }

        /**
         * Borrows typed values belonging to this exact owner.
         *
         * @return this widget's window-owned values
         */

        public State getState() {
            return new State(value.state(), value::isOpen);
        }

        /**
         * Tests whether this live widget owns keyboard focus.
         *
         * @return whether focused
         */

        public boolean isFocused() {
            return value.focused();
        }

        /**
         * Returns this widget’s current text.
         *
         * @return current text
         */

        public String getText() {
            return value.text();
        }

        /**
         * Declares text or updates its existing typed binding.
         *
         * @param next new text
         */

        public void text(String next) {
            value.text(next);
        }

        /**
         * Returns this checkbox’s current value.
         *
         * @return current checked
         */

        public boolean isChecked() {
            return value.checked();
        }

        /**
         * Sets this checkbox’s bound value and sends its change callback.
         *
         * @param next new checked
         */

        public void checked(boolean next) {
            value.checked(next);
        }

        /**
         * Returns this slider’s current value.
         *
         * @return current number
         */

        public double getNumber() {
            return value.number();
        }

        /**
         * Declares a bounded number or updates its existing typed binding.
         *
         * @param next new number
         */

        public void number(double next) {
            value.number(next);
        }

        /**
         * Returns this list’s current selected value.
         *
         * @return current selection
         */

        public String getSelection() {
            return value.selection();
        }

        /**
         * Selects an existing list choice and sends its change callback.
         *
         * @param next new selection
         */

        public void selection(String next) {
            value.selection(next);
        }

        /**
         * Reads is enabled.
         *
         * @return current enabled
         */

        public boolean isEnabled() {
            return value.enabled();
        }

        /**
         * Controls whether this instance accepts input.
         *
         * @param next new enabled
         */

        public void enabled(boolean next) {
            value.enabled(next);
        }

        /**
         * Reads is visible.
         *
         * @return current visible
         */

        public boolean isVisible() {
            return value.visible();
        }

        /**
         * Controls whether this instance draws or accepts input.
         *
         * @param next new visible
         */

        public void visible(boolean next) {
            value.visible(next);
        }
    }

    /**
     * Appearance declaration delegated to the same shared builder used by other languages.
     */

    public static final class Button {
        /**
         * Visible text.
         */
        private String label;
        /**
         * Left edge in the containing GUI.
         */
        private final int x;
        /**
         * Top edge.
         */
        private final int y;
        /**
         * Positive native GUI width.
         */
        private final int width;
        /**
         * Positive native GUI height.
         */
        private final int height;
        /**
         * Callback for a declared screen button, or null for a GUI pop-out binding.
         */
        private final Action action;
        /**
         * True selects the native Minecraft widget texture.
         */
        private boolean vanilla = true;
        /**
         * Per-state flat colors and border geometry.
         */
        private final List<Skin> skins = new ArrayList<>();
        /**
         * Optional custom painter replacing the complete appearance.
         */
        private Painter painter;
        /**
         * Native label shadow.
         */
        private boolean shadow = true;
        /**
         * Click sound preference.
         */
        private boolean sound = true;
        /**
         * Label scale.
         */
        private float scale = 1;
        /**
         * Horizontal alignment fraction.
         */
        private float alignX = 0.5f;
        /**
         * Vertical alignment fraction.
         */
        private float alignY = 0.5f;
        /**
         * Label horizontal offset.
         */
        private int offsetX;
        /**
         * Label vertical offset.
         */
        private int offsetY;
        /**
         * Label inset.
         */
        private int padding = 3;
        /**
         * Static activation preference.
         */
        private boolean enabled = true;
        /**
         * Static visibility preference.
         */
        private boolean visible = true;
        /**
         * Tooltip lines copied from the caller.
         */
        private String[] tooltip = new String[0];
        /**
         * Optional texture location.
         */
        private String image;
        /**
         * Relative image left edge.
         */
        private int imageX;
        /**
         * Relative image top edge.
         */
        private int imageY;
        /**
         * Displayed image width.
         */
        private int imageWidth;
        /**
         * Displayed image height.
         */
        private int imageHeight;
        /**
         * Declares a button without allocating a GUI object or native window.
         *
         *
         * @param text label
         * @param x left
         * @param y top
         * @param width positive width
         * @param height positive height
         * @param action local click callback, or null for an installed pop-out button
         */
        private Button(String text, int x, int y, int width, int height, Action action) {
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Button dimensions must be positive");
            label = Objects.requireNonNull(text);
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.action = action;
        }

        /**
         * Uses Minecraft's resource-pack-aware widget appearance.
         *
         *
         * @return this declaration
         */

        public Button vanilla() {
            vanilla = true;
            return this;
        }

        /**
         * Uses configurable flat skins.
         *
         *
         * @return this declaration
         */

        public Button flat() {
            vanilla = false;
            return this;
        }

        /**
         * Sets one interaction state's colors and border width.
         *
         *
         * @param state normal, hovered, pressed, disabled or focused
         * @param fill background ARGB
         * @param border border ARGB
         * @param text label ARGB
         * @param borderWidth nonnegative border width
         * @return this declaration
         */

        public Button skin(String state, int fill, int border, int text, int borderWidth) {
            String key = Objects.requireNonNull(state).toUpperCase(Locale.ROOT);
            if (!List.of("NORMAL", "HOVERED", "PRESSED", "DISABLED", "FOCUSED").contains(key) || borderWidth < 0)
                throw new IllegalArgumentException("Invalid button state or border width");
            skins.add(new Skin(key, fill, border, text, borderWidth));
            vanilla = false;
            return this;
        }

        /**
         * Sets the label.
         *
         *
         * @param text non-null visible text
         * @return this declaration
         */

        public Button text(String text) {
            label = Objects.requireNonNull(text);
            return this;
        }

        /**
         * Chooses native text shadow.
         *
         *
         * @param value enabled shadow
         * @return this declaration
         */

        public Button shadow(boolean value) {
            shadow = value;
            return this;
        }

        /**
         * Chooses click sound.
         *
         *
         * @param value enabled sound
         * @return this declaration
         */

        public Button sound(boolean value) {
            sound = value;
            return this;
        }

        /**
         * Chooses activation policy.
         *
         *
         * @param value whether clicks are accepted
         * @return this declaration
         */

        public Button enabled(boolean value) {
            enabled = value;
            return this;
        }

        /**
         * Chooses visibility.
         *
         *
         * @param value whether the control draws and accepts input
         * @return this declaration
         */

        public Button visible(boolean value) {
            visible = value;
            return this;
        }

        /**
         * Sets positive finite label scale independently of hit-test geometry.
         *
         *
         * @param value scale
         * @return this declaration
         */

        public Button textScale(double value) {
            if (!Double.isFinite(value) || value <= 0 || value > Float.MAX_VALUE)
                throw new IllegalArgumentException("Invalid text scale");
            scale = (float) value;
            return this;
        }

        /**
         * Enlarges bitmap labels in whole-pixel steps independently of button geometry.
         *
         * @param value positive finite enlargement, rounded to at least one
         * @return this declaration
         */
        public Button pixelTextScale(double value) {
            if (!Double.isFinite(value) || value <= 0 || value > Float.MAX_VALUE)
                throw new IllegalArgumentException("Invalid text scale");
            return textScale(Math.max(1, Math.round(value)));
        }

        /**
         * Aligns text within the padded content area.
         *
         *
         * @param x horizontal fraction from zero to one
         * @param y vertical fraction from zero to one
         * @return this declaration
         */

        public Button align(double x, double y) {
            if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0 || x > 1 || y < 0 || y > 1)
                throw new IllegalArgumentException("Invalid alignment");
            alignX = (float) x;
            alignY = (float) y;
            return this;
        }

        /**
         * Adds label displacement.
         *
         *
         * @param x horizontal offset
         * @param y vertical offset
         * @return this declaration
         */

        public Button textOffset(int x, int y) {
            offsetX = x;
            offsetY = y;
            return this;
        }

        /**
         * Sets label inset.
         *
         *
         * @param value nonnegative inset
         * @return this declaration
         */

        public Button padding(int value) {
            if (value < 0)
                throw new IllegalArgumentException("Padding cannot be negative");
            padding = value;
            return this;
        }

        /**
         * Copies tooltip lines.
         *
         *
         * @param lines non-null lines
         * @return this declaration
         */

        public Button tooltip(String[] lines) {
            tooltip = Objects.requireNonNull(lines).clone();
            return this;
        }

        /**
         * Adds an image relative to this button, keeping text and custom painting independent.
         *
         *
         * @param texture resource location
         * @param x relative left
         * @param y relative top
         * @param width positive width
         * @param height positive height
         * @return this declaration
         */

        public Button image(String texture, int x, int y, int width, int height) {
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Image dimensions must be positive");
            new net.minecraft.util.ResourceLocation(texture);
            image = Objects.requireNonNull(texture);
            imageX = x;
            imageY = y;
            imageWidth = width;
            imageHeight = height;
            return this;
        }

        /**
         * Replaces all default drawing; the painter can explicitly reuse background or content layers.
         *
         *
         * @param painter synchronous custom callback
         * @return this declaration
         */

        public Button paint(Painter painter) {
            this.painter = Objects.requireNonNull(painter);
            return this;
        }
    }

    /**
     * Exact native-window handle returned only after successful creation.
     */

    public static final class Window {
        /**
         * Scalar store assigned before the initial screen is installed.
         */
        private State state;
        /**
         * Borrows typed values belonging to this exact owner.
         *
         * @return this exact window's state; retained references expire after native teardown
         */

        public State getState() {
            requireClient();
            if (state == null)
                throw new IllegalStateException("Window is not initialized");
            return state;
        }

        /**
         * Looks up a widget in the current screen instance, not an earlier navigation entry.
         *
         * @param id stable ID
         * @return live widget handle
         */

        public Widget widget(String id) {
            return Client.widget(nativeHandle(), id);
        }
        /**
         * True for a factory-owned root whose server protocol must not be replaced by a local screen.
         */
        private boolean synchronizedScreen;
        /**
         * Opaque client native handle; null until initial setup completes or after closure.
         */
        private Object nativeWindow;
        /** Retains terminal status after this facade explicitly closes its native owner. */
        private Object statusWindow;

        /**
         * Creates an unassigned handle for a freshly constructed local screen.
         */
        private Window() {}

        /**
         * Tests whether this owner still permits access.
         *
         *
         * @return true while this handle's own native window remains open
         */

        public boolean isOpen() {
            requireClient();
            return nativeWindow != null && Client.isOpen(nativeWindow);
        }

        /**
         * Returns checked opaque native handle for optional animation/render facades.
         *
         * @return checked opaque native handle for optional animation/render facades
         */
        Object animationHandle() {
            return nativeHandle();
        }

        /**
         * Reads usable bounds of the window's current monitor; negative coordinates are valid.
         *
         * @return immutable logical desktop geometry
         */

        public OffscreenVisuals.Bounds displayBounds() {
            return new OffscreenVisuals.Bounds(Client.window(nativeHandle()).displayBounds());
        }

        /**
         * Reads a property while the native window remains open, including during a visual exit.
         *
         * @param property typed animation property
         * @return current value
         */

        public double animationValue(OffscreenAnimations.Property property) {
            return Client.window(nativeHandle()).animationValue(Objects.requireNonNull(property).value);
        }

        /**
         * Starts an owner-specific animation through the shared timeline engine.
         *
         * @param name local identity
         * @param animation reusable plan
         * @return observable owner-specific receipt
         */

        public OffscreenAnimations.Handle animate(String name, OffscreenAnimations.Animation animation) {
            return new OffscreenAnimations.Handle(
                    Client.window(nativeHandle()).animations().play(name, animation.value));
        }

        /**
         * Configures the finite frozen-frame exit animation.
         *
         * @param animation finite frozen visual exit; server interaction still ends immediately
         */

        public void exitAnimation(OffscreenAnimations.Animation animation) {
            Client.window(nativeHandle()).exitAnimation(animation.value);
        }

        /**
         * Creates or resolves an individually animated client element.
         *
         * @param x relative x
         * @param y relative y
         * @param width GUI width
         * @param height GUI height
         * @return individually animated owned render element
         */

        public OffscreenVisuals.Element element(double x, double y, double width, double height) {
            return new OffscreenVisuals.Element(Client.window(nativeHandle()).element(x, y, width, height));
        }

        /**
         * Sets a formatted caption independently of the native taskbar title.
         *
         * @param title complete formatted custom caption; native taskbar title stays unchanged
         */

        public void captionTitle(String title) {
            Client.window(nativeHandle()).captionTitle(title);
        }

        /**
         * Sets complete formatted strings for the three caption controls.
         *
         * @param minimize formatted minimize label
         * @param middle formatted middle label
         * @param close formatted close label
         */

        public void captionLabels(String minimize, String middle, String close) {
            Client.window(nativeHandle()).captionLabels(minimize, middle, close);
        }

        /**
         * Registers an arbitrary formatted-font bridge for caption text and controls.
         *
         * @param measure generic formatted-width callback
         * @param draw generic caption/control renderer
         * @param height positive line height
         * @return identity-owned cleanup receipt
         */

        public OffscreenVisuals.Caption captionFont(OffscreenVisuals.CaptionMeasure measure,
                OffscreenVisuals.CaptionDraw draw, int height) {
            return OffscreenVisuals.captionFont(this, measure, draw, height);
        }

        /**
         * Registers client rendering owned by this exact window.
         *
         * @param stage background, foreground, world or hud
         * @param draw addon rendering callback
         * @param cleanup owned resource cleanup
         * @return identity-owned renderer receipt
         */

        public OffscreenVisuals.RenderHandle render(String stage, OffscreenVisuals.RenderAction draw, Action cleanup) {
            return OffscreenVisuals.render(this, stage, draw, cleanup);
        }

        /**
         * Installs custom chrome on this window, capturing the draft's current value. Independent caption alpha
         * requires opening with custom chrome initially.
         *
         * @param chrome custom caption settings
         */

        public void chrome(Chrome chrome) {
            Client.window(nativeHandle()).setChrome(Objects.requireNonNull(chrome).value);
        }

        /** Returns this window to the operating system's native title bar. */

        public void nativeTitleBar() {
            Client.window(nativeHandle()).setChrome(null);
        }

        /**
         * Sets whole-window opacity independently of custom caption opacity.
         *
         * @param value finite zero-to-one opacity; zero is invisible but still open
         * @return true if the platform accepted the value
         */

        public boolean opacity(double value) {
            return Client.window(nativeHandle()).setOpacity(checkedOpacity(value));
        }

        /**
         * Enables/disables native edge resizing in either caption mode.
         *
         * @param value allow resizing
         * @return true if the native platform accepted the setting
         */

        public boolean resizable(boolean value) {
            return Client.window(nativeHandle()).setResizable(value);
        }

        /**
         * Enters/leaves actual desktop fullscreen rather than ordinary maximize.
         *
         * @param value desired fullscreen mode
         * @return true if the platform accepted the setting
         */

        public boolean fullscreen(boolean value) {
            return Client.window(nativeHandle()).setFullscreen(value);
        }

        /**
         * Sets this desktop window's icon from a client PNG resource.
         *
         * @param resource resource name such as my_addon:textures/gui/window_icon.png
         * @return true if SDL accepted the icon; missing/unreadable resources return false and preserve the old icon
         */

        public boolean icon(String resource) {
            return Client.icon(nativeHandle(), resource);
        }

        /**
         * Reports layout and synchronization readiness separately from native existence.
         *
         * @return true only for a ready screen with a healthy binding
         */

        public boolean isReady() {
            requireClient();
            return nativeWindow != null && Client.ready(nativeWindow);
        }

        /**
         * Returns the stable presentation phase, including INITIALIZING for local first layout.
         *
         * @return INITIALIZING, WAITING_FOR_SERVER, READY, FAILED, CLOSING or CLOSED
         */

        public String getStatus() {
            requireClient();
            return Client.status(nativeWindow != null ? nativeWindow : statusWindow).state().name();
        }

        /**
         * Returns a stable failure code retained even after close.
         *
         * @return failure enum name, or an empty string when there was no failure
         */

        public String getFailureReason() {
            requireClient();
            var reason = Client.status(nativeWindow != null ? nativeWindow : statusWindow).failureReason();
            return reason == null ? "" : reason.name();
        }

        /**
         * Returns the localized explanation associated with the last failure or wait.
         *
         * @return user-facing message, or an empty string
         */

        public String getStatusMessage() {
            requireClient();
            return Client.status(nativeWindow != null ? nativeWindow : statusWindow).message();
        }

        /**
         * Returns a usable native handle after enforcing side, thread and lifetime.
         *
         *
         * @return open native window
         */
        private Object nativeHandle() {
            requireClient();
            if (nativeWindow == null || !Client.isOpen(nativeWindow))
                throw new IllegalStateException("Window is closed");
            return nativeWindow;
        }

        /**
         * Changes this window's desktop title.
         *
         *
         * @param title new title
         */

        public void title(String title) {
            Client.window(nativeHandle()).setTitle(Objects.requireNonNull(title));
        }

        /**
         * Keeps fonts and GUI coordinates at a fixed integer drawable-pixel scale during resize. Call on the client
         * thread. One gives native-size bitmap text; two doubles each pixel. Zero restores Minecraft's scaling
         * preference. Existing window ownership is unchanged.
         *
         * @param scale zero through sixteen
         */
        public void guiScale(int scale) {
            Client.window(nativeHandle()).guiScale(scale);
        }

        /**
         * Fits the window and lets its native border snap between the supplied GUI scales on Windows.
         *
         * @param width content width in GUI units
         * @param height content height in GUI units
         * @param scales allowed integer scales from 1 to 16
         * @return true if native resize steps are available
         */
        public boolean setResizeScales(int width, int height, int[] scales) {
            return Client.window(nativeHandle()).setResizeScales(width, height, scales);
        }

        /** Restores ordinary native resizing without changing the current size or scale. */
        public void clearResizeScales() {
            Client.window(nativeHandle()).clearResizeScales();
        }

        /**
         * Requests a new logical desktop size and relayout.
         *
         *
         * @param width positive width
         * @param height positive height
         */

        public void resize(int width, int height) {
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Window dimensions must be positive");
            Client.window(nativeHandle()).resize(width, height);
        }

        /**
         * Sets the framebuffer clear color behind the screen.
         *
         *
         * @param argb packed ARGB
         */

        public void clearColor(int argb) {
            Client.window(nativeHandle()).setClearColor(argb);
        }

        /**
         * Pushes a fresh child while retaining the current screen underneath.
         *
         *
         * @param screen child declaration
         */

        public void push(Screen screen) {
            if (synchronizedScreen)
                throw new IllegalStateException("Use the synchronized factory to change this screen");
            Client.window(nativeHandle())
                    .push(new ScriptUI(new NativeScreen(Objects.requireNonNull(screen), this, screen.widgetSpecs())));
        }

        /**
         * Replaces the whole screen stack with a fresh root.
         *
         *
         * @param screen root declaration
         */

        public void replace(Screen screen) {
            if (synchronizedScreen)
                throw new IllegalStateException("Use the synchronized factory to change this screen");
            Client.window(nativeHandle())
                    .setUI(new ScriptUI(new NativeScreen(Objects.requireNonNull(screen), this, screen.widgetSpecs())));
        }

        /**
         * Returns to the parent and disposes the child; the root is retained.
         *
         *
         * @return true if a child was removed
         */

        public boolean back() {
            return Client.window(nativeHandle()).pop();
        }

        /**
         * Returns root plus retained children.
         *
         *
         * @return root plus retained children
         */

        public int getDepth() {
            return Client.window(nativeHandle()).getScreenDepth();
        }

        /**
         * Returns current scaled GUI width, zero before first layout.
         *
         *
         * @return current scaled GUI width, zero before first layout
         */

        public int getWidth() {
            return Client.window(nativeHandle()).getGuiWidth();
        }

        /**
         * Returns current scaled GUI height, zero before first layout.
         *
         *
         * @return current scaled GUI height, zero before first layout
         */

        public int getHeight() {
            return Client.window(nativeHandle()).getGuiHeight();
        }

        /**
         * Returns whether the native desktop window has focus.
         *
         *
         * @return whether the native desktop window has focus
         */

        public boolean isFocused() {
            return Client.window(nativeHandle()).isFocused();
        }

        /**
         * Reads this window's physical key state.
         *
         *
         * @param scancode SDL scancode, not the legacy code in key callbacks
         * @return true while held
         */

        public boolean keyDown(int scancode) {
            return Client.window(nativeHandle()).keyDown(scancode);
        }

        /**
         * Reads this window's physical mouse state.
         *
         *
         * @param button native SDL button number
         * @return true while held
         */

        public boolean mouseDown(int button) {
            return Client.window(nativeHandle()).mouseButtonDown(button);
        }

        /**
         * Releases this window's session and requests its visual exit. The open property continues to describe native
         * existence during that exit. Repeated calls are harmless.
         */

        public void close() {
            requireClient();
            if (nativeWindow != null) {
                Object closing = nativeWindow;
                statusWindow = closing;
                Client.close(closing);
            }
            if (nativeWindow == null || !Client.isOpen(nativeWindow))
                OWNED.remove(this);
        }

        /** Releases this exact owner immediately, skipping its visual exit for teardown or failed setup. */

        public void closeImmediately() {
            requireClient();
            if (nativeWindow != null) {
                statusWindow = nativeWindow;
                Client.closeImmediately(nativeWindow);
            }
            OWNED.remove(this);
        }
    }

    /**
     * Common-side GUI binding, installed on a matching client screen's next initialization.
     *
     *
     * @param guiClass exact class or superclass name
     * @param button appearance declaration
     * @param screen target local screen
     */
    private record Binding(String guiClass, Button button, Screen screen) {
    }

    /**
     * One authored screen drawing item.
     *
     *
     * @param kind text, rect or image
     * @param value text/resource
     * @param x left
     * @param y top
     * @param width width
     * @param height height
     * @param color ARGB
     */
    private record Element(String kind, String value, int x, int y, int width, int height, int color) {
    }

    /**
     * Client-independent flat skin values.
     *
     *
     * @param state uppercase shared state name
     * @param fill background
     * @param border outline
     * @param text label
     * @param borderWidth thickness
     */
    private record Skin(String state, int fill, int border, int text, int borderWidth) {
    }

    /**
     * Optional ModularUI bridge; common declarations do not resolve its dependency classes.
     */
    private static final class Synced {
        /**
         * Static bridge.
         */
        private Synced() {}

        /**
         * Uses the registered factory and preserves preexisting ownership.
         *
         *
         * @param name exact ModularUI factory name
         * @return owned handle or null for a rejected/pending competing request
         */
        private static Window open(String name) {
            return open(name, null);
        }

        /**
         * Opens a registered factory with optional creation-time custom chrome.
         *
         * @param name exact factory name
         * @param chrome optional immutable caption
         * @return owned handle, or null for a competing request
         */
        private static Window open(String name, com.sbancuz.offscreen.api.WindowChrome chrome) {
            return open(name, chrome, null, null);
        }

        /**
         * Keeps synchronized animation creation behind the optional client integration.
         *
         * @param name factory name
         * @param chrome optional caption
         * @param entrance optional entrance
         * @param exit optional exit
         * @return owned window, or null
         */
        private static Window open(String name, com.sbancuz.offscreen.api.WindowChrome chrome,
                com.sbancuz.offscreen.api.animation.Timeline entrance,
                com.sbancuz.offscreen.api.animation.Timeline exit) {
            var factory = com.cleanroommc.modularui.factory.GuiManager.getFactory(name);
            if (!(factory instanceof com.sbancuz.offscreen.integration.mui2.OffscreenSimpleFactory offscreen))
                throw new IllegalArgumentException("Factory is not an OffscreenSimpleFactory: " + name);
            var existing = new java.util.HashSet<>(com.sbancuz.offscreen.api.OffscreenAPI.getWindows());
            var nativeWindow = offscreen.openAnimated(chrome, entrance, exit);
            if (nativeWindow == null)
                return null;
            for (Window window : OWNED)
                if (window.nativeWindow == nativeWindow)
                    return window;
            if (existing.contains(nativeWindow))
                throw new IllegalStateException("Pending window belongs to another addon");
            Window handle = new Window();
            handle.nativeWindow = nativeWindow;
            handle.synchronizedScreen = true;
            handle.state = new State(nativeWindow.getState());
            OWNED.add(handle);
            nativeWindow.ownVisual(() -> OWNED.remove(handle));
            return handle;
        }
    }

    /**
     * All Minecraft GUI and optional native symbols are confined to this client-only implementation.
     */
    private static final class Client {
        /**
         * Prevents duplicate client event listeners.
         */
        private static boolean listening;
        /**
         * Unwraps a validated native handle inside the client-only bridge.
         *
         *
         * @param handle opaque live window
         * @return actual native window
         */
        private static com.sbancuz.offscreen.window.Window window(Object handle) {
            return (com.sbancuz.offscreen.window.Window) handle;
        }

        /**
         * Reads an exact widget in the current owned screen.
         *
         * @param handle native handle
         * @param id stable widget ID
         * @return live widget
         */
        private static Widget widget(Object handle, String id) {
            var ui = window(handle).getCurrentUI();
            if (ui == null || !(ui.getGuiScreen() instanceof com.sbancuz.offscreen.api.widgets.WidgetScreen screen))
                throw new IllegalStateException("Current screen has no widgets");
            return new Widget(screen.widgets().widget(id));
        }

        /**
         * Static client bridge.
         */
        private Client() {}

        /**
         * Measures text behind the physical-client boundary.
         *
         * @param text complete text
         * @return current font width
         */
        private static int textWidth(String text) {
            requireThread();
            return net.minecraft.client.Minecraft.getMinecraft().fontRenderer.getStringWidth(text);
        }

        /**
         * Rejects native GUI operations outside the main client thread.
         *
         *
         * @throws IllegalStateException outside Minecraft's client thread
         */
        private static void requireThread() {
            if (!net.minecraft.client.Minecraft.getMinecraft().isCallingFromMinecraftThread())
                throw new IllegalStateException("Use a main-client-thread GUI or input callback");
        }

        /**
         * Registers at most one listener, scheduling its registration when startup scripts are loaded elsewhere.
         */
        private static void listen() {
            var mc = net.minecraft.client.Minecraft.getMinecraft();
            Runnable register = () -> {
                if (!listening) {
                    listening = true;
                    net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new Listener());
                }
            };
            if (mc.isCallingFromMinecraftThread())
                register.run();
            else
                mc.addScheduledTask(register);
        }

        /**
         * Opens a new native GUI instance using the shared titled-window helper.
         *
         *
         * @param screen completed declaration
         * @return exact owned handle
         */
        private static Window open(Screen screen) {
            return open(screen, null);
        }

        /**
         * Opens a fresh local declaration with optional creation-time custom chrome.
         *
         * @param screen immutable-at-open declaration
         * @param chrome optional custom caption
         * @return exact owned handle
         */
        private static Window open(Screen screen, com.sbancuz.offscreen.api.WindowChrome chrome) {
            return open(screen, chrome, null, null);
        }

        /**
         * Builds an independent local screen while its native window is still hidden.
         *
         * @param screen local declaration
         * @param chrome optional caption
         * @param entrance optional entrance
         * @param exit optional frozen exit
         * @return owned handle
         */
        private static Window open(Screen screen, com.sbancuz.offscreen.api.WindowChrome chrome,
                com.sbancuz.offscreen.api.animation.Timeline entrance,
                com.sbancuz.offscreen.api.animation.Timeline exit) {
            requireThread();
            var declarations = screen.widgetSpecs();
            try (var validation = new com.sbancuz.offscreen.api.WindowState()) {
                validation.initialize(screen.defaults);
                new com.sbancuz.offscreen.api.widgets.WidgetTree(validation, declarations).close();
            }
            Window handle = new Window();
            try {
                var window = com.sbancuz.offscreen.window.Window.hidden(screen.title, chrome, true);
                handle.nativeWindow = window;
                window.getState().initialize(screen.defaults);
                handle.state = new State(window.getState());
                window.setUI(new ScriptUI(new NativeScreen(screen, handle, declarations)));
                handle.resize(screen.width, screen.height);
                window.exitAnimation(exit);
                if (entrance != null)
                    window.animations().play("entrance", entrance);
                window.show();
            } catch (RuntimeException | Error failure) {
                if (handle.nativeWindow != null)
                    Client.close(handle.nativeWindow);
                throw failure;
            }
            OWNED.add(handle);
            Client.window(handle.nativeWindow).ownVisual(() -> OWNED.remove(handle));
            return handle;
        }

        /**
         * Loads a resource-backed icon behind the optional integration's client boundary.
         *
         * @param window native owner
         * @param resource resource name, not a local file path
         * @return true if the platform accepted the icon
         */
        private static boolean icon(Object window, String resource) {
            try {
                return com.sbancuz.offscreen.api.OffscreenAPI.setIcon((com.sbancuz.offscreen.window.Window) window,
                        new net.minecraft.util.ResourceLocation(resource));
            } catch (java.io.IOException failure) {
                com.sbancuz.offscreen.Offscreen.LOG.warn("[Offscreen] could not read window icon: " + resource,
                        failure);
                return false;
            }
        }

        /**
         * Checks the shared Java readiness contract behind the client-only boundary.
         *
         * @param window native handle
         * @return true only after successful layout
         */
        private static boolean ready(Object window) {
            return com.sbancuz.offscreen.api.OffscreenAPI.isReady((com.sbancuz.offscreen.window.Window) window);
        }

        /**
         * Retrieves a detached status snapshot on the client thread.
         *
         * @param window native handle, or null
         * @return status including retained failure information
         */
        private static com.sbancuz.offscreen.api.WindowStatus status(Object window) {
            return com.sbancuz.offscreen.api.OffscreenAPI.getStatus((com.sbancuz.offscreen.window.Window) window);
        }

        /**
         * Tests whether this owner still permits access.
         *
         *
         * @param window native object
         * @return actual native open state
         */
        private static boolean isOpen(Object window) {
            return com.sbancuz.offscreen.api.OffscreenAPI.isOpen((com.sbancuz.offscreen.window.Window) window);
        }

        /**
         * Releases the exact supplied native window.
         *
         *
         * @param window exact native object
         */
        private static void close(Object window) {
            com.sbancuz.offscreen.api.OffscreenAPI.close((com.sbancuz.offscreen.window.Window) window);
        }

        /**
         * Forces only this facade's exact native owner through normal session teardown.
         *
         * @param window exact native object
         */
        private static void closeImmediately(Object window) {
            com.sbancuz.offscreen.api.OffscreenAPI.closeImmediately((com.sbancuz.offscreen.window.Window) window);
        }

        /**
         * Unwraps the shared native draw context for the current callback.
         *
         *
         * @param draw live Zen wrapper
         * @return actual shared native draw
         */
        private static com.sbancuz.offscreen.api.OffscreenButtons.Draw draw(Draw draw) {
            return (com.sbancuz.offscreen.api.OffscreenButtons.Draw) draw.nativeDraw;
        }

        /**
         * Draws a solid native rectangle in scaled GUI coordinates.
         *
         *
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param color packed ARGB
         */
        private static void rect(int x, int y, int width, int height, int color) {
            net.minecraft.client.gui.Gui.drawRect(x, y, x + width, y + height, color);
        }

        /**
         * Draws a validated image through the shared helper's image layer and state restoration.
         *
         *
         * @param texture resource
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param u source left
         * @param v source top
         * @param uWidth source width
         * @param vHeight source height
         * @param tint ARGB
         */
        private static void image(String texture, int x, int y, int width, int height, float u, float v, float uWidth,
                float vHeight, int tint) {
            var image = new com.sbancuz.offscreen.api.OffscreenButtons.Image(
                    new net.minecraft.util.ResourceLocation(texture), 0, 0, width, height, u, v, uWidth, vHeight, tint);
            com.sbancuz.offscreen.api.OffscreenButtons.button("").image(image)
                    .paint(com.sbancuz.offscreen.api.OffscreenButtons.Draw::content)
                    .draw(x, y, width, height, com.sbancuz.offscreen.api.OffscreenButtons.State.NORMAL);
        }

        /**
         * Constructs the real shared helper control, retaining all declared visual options.
         *
         *
         * @param spec appearance declaration
         * @param id GUI ID
         * @param action connected action
         * @return native shared button
         */
        private static com.sbancuz.offscreen.api.OffscreenButtons.Button build(Button spec, int id, Runnable action) {
            var builder = com.sbancuz.offscreen.api.OffscreenButtons.button(() -> spec.label).action(action)
                    .shadow(spec.shadow).sound(spec.sound).textScale(spec.scale).align(spec.alignX, spec.alignY)
                    .textOffset(spec.offsetX, spec.offsetY).padding(spec.padding).enabled(() -> spec.enabled)
                    .visible(() -> spec.visible).tooltip(spec.tooltip);
            if (!spec.vanilla)
                builder.flat();
            for (Skin skin : spec.skins)
                builder.skin(com.sbancuz.offscreen.api.OffscreenButtons.State.valueOf(skin.state),
                        new com.sbancuz.offscreen.api.OffscreenButtons.Skin(skin.fill, skin.border, skin.text,
                                skin.borderWidth));
            if (spec.vanilla)
                builder.vanilla();
            if (spec.image != null)
                builder.image(new net.minecraft.util.ResourceLocation(spec.image), spec.imageX, spec.imageY,
                        spec.imageWidth, spec.imageHeight);
            if (spec.painter != null)
                builder.paint(nativeDraw -> {
                    Draw scoped = new Draw(nativeDraw);
                    try {
                        spec.painter.paint(scoped);
                    } finally {
                        scoped.active = false;
                    }
                });
            return builder.build(id, spec.x, spec.y, spec.width, spec.height);
        }
    }

    /**
     * Client-only GuiScreen initializer; ordinary server declaration loading never links this class.
     */
    private static final class Listener {
        /**
         * Creates the unique client binding listener.
         */
        private Listener() {}

        /**
         * Adds fresh shared controls to matching screens, retaining the screen's preexisting button list.
         *
         *
         * @param event initialized GUI
         */
        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void initialize(net.minecraftforge.client.event.GuiScreenEvent.InitGuiEvent.Post event) {
            for (Binding binding : BINDINGS) {
                boolean matches = false;
                for (Class<?> type = event.getGui().getClass(); type != null; type = type.getSuperclass())
                    if (type.getName().equals(binding.guiClass))
                        matches = true;
                if (matches)
                    event.getButtonList().add(Client.build(binding.button, nextId(event.getButtonList()),
                            () -> Client.open(binding.screen)));
            }
        }

        /**
         * Finds an unused ID without assuming another addon's chosen button numbers.
         *
         *
         * @param buttons actual existing buttons
         * @return first free nonnegative ID
         */
        private static int nextId(List<net.minecraft.client.gui.GuiButton> buttons) {
            int id = 0;
            while (true) {
                int candidate = id;
                if (buttons.stream().noneMatch(button -> button.id == candidate))
                    return id;
                id++;
            }
        }
    }

    /**
     * A fresh native screen per open, using shared controls and its exact containing window for callbacks.
     */
    private static final class NativeScreen extends com.sbancuz.offscreen.api.widgets.WidgetScreen {
        /**
         * Completed screen declaration.
         */
        private final Screen spec;
        /**
         * Exact owner supplied to this screen's callbacks.
         */
        private final Window owner;
        /**
         * Retains the declaration and exact window handle.
         *
         *
         * @param spec authored local screen
         * @param owner exact native owner
         */
        private NativeScreen(Screen spec, Window owner) {
            this(spec, owner, spec.widgetSpecs());
        }

        /**
         * Installs a prevalidated widget snapshot in a fresh screen.
         *
         * @param spec authored screen
         * @param owner exact window handle
         * @param declarations immutable widget roots
         */
        private NativeScreen(Screen spec, Window owner,
                List<com.sbancuz.offscreen.api.widgets.WidgetSpec> declarations) {
            super(owner.nativeWindow == null ? null : Client.window(owner.nativeWindow),
                    owner.state == null ? new com.sbancuz.offscreen.api.WindowState() : owner.state.value,
                    declarations);
            this.spec = spec;
            this.owner = owner;
        }

        /**
         * Prevents repeated cleanup notifications for one hosted entry.
         */
        private boolean disposed;
        /**
         * Dispatches copied event values and always expires borrowed drawing access.
         *
         *
         * @param kind event type
         * @param x pointer x
         * @param y pointer y
         * @param code input code
         * @param pressed key state
         * @param text decoded input
         * @param held drag duration
         * @param partialTicks interpolation fraction
         * @return whether input was consumed
         */
        private boolean emit(String kind, int x, int y, int code, boolean pressed, String text, long held,
                float partialTicks) {
            ScreenHandler handler = spec.handlers.get(kind);
            if (handler == null)
                return false;
            ScreenEvent event = new ScreenEvent(owner, kind, width, height, x, y, code, pressed, text, held,
                    partialTicks, this, 0, 0, 0);
            try {
                return handler.handle(event);
            } finally {
                event.active = false;
            }
        }

        /**
         * Copies every physical key field before the host reuses its pooled key record.
         *
         *
         * @param key borrowed native transition
         * @return whether the script consumed this transition
         */
        private boolean emitKey(com.sbancuz.offscreen.window.input.KeyEvent key) {
            ScreenHandler handler = spec.handlers.get("key");
            if (handler == null)
                return false;
            ScreenEvent event = new ScreenEvent(owner, "key", width, height, 0, 0, key.keyCode(), key.pressed(), "", 0,
                    0, this, key.sdlKeyCode(), key.sdlScanCode(), key.sdlMod());
            try {
                return handler.handle(event);
            } finally {
                event.active = false;
            }
        }

        /**
         * Draws through this screen's protected font reference.
         *
         *
         * @param text content
         * @param x left
         * @param y top
         * @param color ARGB
         * @param shadow text shadow
         */
        private void drawText(String text, int x, int y, int color, boolean shadow) {
            fontRenderer.drawString(text, x, y, color, shadow);
        }

        /**
         * Updates script logic on a client tick, independently of frame-rate limits.
         */
        @Override
        public void updateScreen() {
            emit("tick", 0, 0, 0, false, "", 0, 0);
        }

        /**
         * Rebuilds shared controls after initial layout or native resize; no extra native windows are allocated.
         */
        @Override
        public void initGui() {
            super.initGui();
            buttonList.clear();
            int id = 0;
            for (Button button : spec.buttons)
                buttonList.add(Client.build(button, id++, () -> button.action.run(owner)));
        }

        /**
         * Draws native elements and shared controls, then their tooltips above the screen contents.
         *
         *
         * @param x pointer x
         * @param y pointer y
         * @param ticks partial frame fraction
         */
        @Override
        public void drawScreen(int x, int y, float ticks) {
            drawRect(0, 0, width, height, spec.background);
            for (Element element : spec.elements)
                switch (element.kind) {
                    case "text" -> fontRenderer.drawString(element.value, element.x, element.y, element.color, false);
                    case "rect" -> Client.rect(element.x, element.y, element.width, element.height, element.color);
                    case "image" -> Client.image(element.value, element.x, element.y, element.width, element.height, 0,
                            0, 1, 1, -1);
                    default -> throw new IllegalStateException("Unknown screen element");
                }
            emit("draw", x, y, 0, false, "", 0, ticks);
            if (!widgets().isOpen())
                return;
            super.drawScreen(x, y, ticks);
            for (var button : buttonList)
                ((com.sbancuz.offscreen.api.OffscreenButtons.Button) button).tooltip(x, y, width, height);
        }

        /**
         * Closes this exact native window on Escape; other native keyboard handling remains with Minecraft.
         *
         *
         * @param typed character
         * @param key native key code
         * @throws java.io.IOException if parent input fails
         */
        @Override
        protected void keyTyped(char typed, int key) throws java.io.IOException {
            if (key == org.lwjgl.input.Keyboard.KEY_ESCAPE) {
                if (!owner.back())
                    owner.close();
            } else
                super.keyTyped(typed, key);
        }

        /**
         * Releases the facade's ownership reference after an OS-window close or normal disposal.
         */
        @Override
        public void onGuiClosed() {
            if (disposed)
                return;
            disposed = true;
            try {
                emit("close", 0, 0, 0, false, "", 0, 0);
            } finally {
                try {
                    super.onGuiClosed();
                } finally {
                    if (owner.nativeWindow == null || !Client.isOpen(owner.nativeWindow))
                        OWNED.remove(owner);
                }
            }
        }
    }

    /**
     * Vanilla adapter with complete script input callbacks before ordinary widget dispatch.
     */
    private static final class ScriptUI extends com.sbancuz.offscreen.integration.vanilla.VanillaUI {
        /**
         * Exact screen retained by this hosted entry.
         */
        private final NativeScreen screen;
        /**
         * Uses the existing vanilla scope, rendering and widget behavior.
         *
         *
         * @param screen fresh script-backed screen
         */
        private ScriptUI(NativeScreen screen) {
            super(screen);
            this.screen = screen;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onResize(int width, int height) {
            super.onResize(width, height);
            screen.widgets().resize(width, height);
            screen.emit("resize", 0, 0, 0, false, "", 0, 0);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onKeyPressed(com.sbancuz.offscreen.window.input.KeyEvent key) {
            if (!screen.emitKey(key) && screen.widgets().isOpen()
                    && !com.sbancuz.offscreen.api.widgets.WidgetScreen.key(screen.widgets(), key))
                super.onKeyPressed(key);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onTextInput(String text) {
            if (!screen.emit("text", 0, 0, 0, false, text, 0, 0) && screen.widgets().isOpen()
                    && !screen.widgets().text(text))
                super.onTextInput(text);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseClicked(int x, int y, int button) {
            if (screen.emit("click", x, y, button, false, "", 0, 0) || !screen.widgets().isOpen())
                return;
            if (screen.widgets().click(x, y, button)) {
                if (screen.widgets().isOpen())
                    screen.placeCursor(x, net.minecraft.client.gui.GuiScreen.isShiftKeyDown());
                return;
            }
            super.onMouseClicked(x, y, button);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseReleased(int x, int y, int button) {
            if (!screen.emit("release", x, y, button, false, "", 0, 0) && screen.widgets().isOpen()
                    && !screen.widgets().release())
                super.onMouseReleased(x, y, button);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseDrag(int x, int y, int button, long held) {
            if (screen.emit("drag", x, y, button, false, "", held, 0) || !screen.widgets().isOpen())
                return;
            if (screen.widgets().drag(x, y)) {
                if (screen.widgets().isOpen())
                    screen.placeCursor(x, true);
                return;
            }
            super.onMouseDrag(x, y, button, held);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseScroll(int x, int y, int scroll) {
            if (!screen.emit("scroll", x, y, scroll, false, "", 0, 0) && screen.widgets().isOpen()
                    && !screen.widgets().scroll(x, y, scroll))
                super.onMouseScroll(x, y, scroll);
        }
    }
}
