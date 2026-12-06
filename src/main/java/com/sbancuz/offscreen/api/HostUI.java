package com.sbancuz.offscreen.api;

import java.util.Map;
import java.util.WeakHashMap;

import com.sbancuz.offscreen.scope.Scope;
import com.sbancuz.offscreen.window.input.FrameEvent;
import com.sbancuz.offscreen.window.input.InputRouter;
import com.sbancuz.offscreen.window.input.KeyEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * Connects a GUI implementation to an offscreen window.
 *
 * <p>
 * Ordinary {@code GuiScreen} subclasses already use the built-in vanilla adapter. Implement this interface when a
 * screen needs different drawing, input, or cleanup behavior. Register its {@link HostUIFactory} for your own screen
 * class with {@link UIRegistry}, then open the screen through {@link OffscreenAPI}. The registry creates the adapter
 * for you. For a single open, pass the factory directly to
 * {@link OffscreenAPI#open(java.util.function.Supplier, HostUIFactory) OffscreenAPI.open(screenSupplier,
 * adapterFactory)} without registering it.
 *
 * <p>
 * A window knows about operating-system events and render targets. This adapter knows how its particular screen draws,
 * accepts input, and releases resources. All callbacks run on Minecraft's client thread. The hosting stack enters the
 * adapter's {@link #scope()} before ordinary screen actions and restores it afterward.
 *
 * <p>
 * The host keeps each adapter in a {@link com.sbancuz.offscreen.window.HostedScreen hosted entry}, which tracks its
 * layout and disposal. Entries form the window's navigation stack: pushing a child retains the parent underneath;
 * popping the child disposes its adapter and returns to the parent.
 *
 * <p>
 * Override the small input hooks instead of replacing {@link #onInput} unless you need custom dispatch. Default hooks
 * do nothing, allowing a read-only screen to implement just its screen identity, drawing, and disposal.
 */
public interface HostUI {

    /**
     * Supplies the temporary Minecraft/framework state needed by this screen. A scope borrows shared state on entry and
     * returns it on restoration. HostUI's default implementation returns a scope that changes no state.
     *
     * <p>
     * For example, {@link com.sbancuz.offscreen.scope.ScreenScope} temporarily sets Minecraft's current screen to the
     * hosted GUI. Return a retained scope instance: the host calls this method separately for entry and restoration.
     * Creating a new scope on each call would lose the saved state. The host enters and restores it around layout,
     * updates, input, and drawing; do not enter it again inside those callbacks.
     *
     * @return non-null scope retained for entry and restoration
     */
    default Scope scope() {
        return Scope.NOP;
    }

    /**
     * Advances the visible screen's logic on a client tick. HostUI's default implementation does nothing.
     *
     * <p>
     * Ticking is independent of the window's frame-rate limit. First layout happens during rendering, so this callback
     * can run before onResize. Initialize any state needed here before opening the window, or wait until layout has
     * supplied the required dimensions.
     */
    default void update() {}

    /**
     * Releases resources owned by this adapter when its hosted entry is removed. Do not dispose borrowed global
     * Minecraft or framework resources. The hosted entry prevents duplicate disposal calls for that entry.
     *
     * <p>
     * Disposal does not enter this adapter's scope. Do not assume that temporary Minecraft state supplied by the scope
     * is active during cleanup.
     */
    void dispose();

    /**
     * Responds after Minecraft has initialized the screen at its current GUI size.
     *
     * <p>
     * The host calls this during first layout, when the scaled dimensions change, or after an explicit relayout
     * request. Returning to a parent screen can call it again with the same dimensions.
     *
     * <p>
     * Drawing and pointer callbacks use these same GUI units. For example, a 480 by 320 GUI has its center at (240,
     * 160), even if its framebuffer is larger. Use these dimensions for layout and hit testing without applying the
     * display scale again.
     *
     * @param width scaled GUI width, not native drawable pixel width
     * @param height scaled GUI height, not native drawable pixel height
     */
    default void onResize(final int width, final int height) {}

    /**
     * Identifies the backing Minecraft screen for initialization and scope changes.
     *
     * @return non-null screen retained by this adapter
     */
    GuiScreen getGuiScreen();

    /**
     * Draws the screen into the host's already prepared rendering target. The host supplies the viewport, projection,
     * and scoped Minecraft state.
     *
     * @param mc client instance
     * @param mouseX pointer X in scaled GUI coordinates
     * @param mouseY pointer Y in scaled GUI coordinates, measured from the top
     * @param partialTicks fractional client tick for smooth animation
     * @param now frame's wall-clock timestamp in milliseconds, from {@code System.currentTimeMillis()}
     */
    void draw(Minecraft mc, int mouseX, int mouseY, float partialTicks, long now);

    /**
     * Delivers one mutable frame of input in a stable order: hover, button press, button release, drag, wheel, keys,
     * then text.
     *
     * <p>
     * Consumed fields are cleared so wrappers such as HEI can handle an event first and prevent the underlying screen
     * from handling it twice. Key and mouse callbacks temporarily expose the corresponding legacy LWJGL event state.
     * Unicode text arrives separately from key transitions. The wheel callback receives only a direction, even when the
     * accumulated delta is larger.
     *
     * @param event borrowed, reusable input buffer; do not retain it after dispatch
     * @param partialTicks fractional client tick for hover animation
     */
    default void onInput(FrameEvent event, float partialTicks) {
        onHoverUpdate(event.mouseX, event.mouseY, partialTicks);

        if (event.pressButton != -1) {
            // Clear before invoking addon code: wrappers must not replay the same press.
            final int button = event.pressButton;
            final int x = event.pressedX(), y = event.pressedY();
            event.pressButton = -1;
            InputRouter.dispatchMouse(x, y, button, true, 0, () -> {
                onMouseClicked(x, y, button);
                return null;
            });
            DragState.get(this).startDrag(button);
        }
        if (event.releaseButton != -1) {
            final int button = event.releaseButton;
            final int x = event.releasedX(), y = event.releasedY();
            event.releaseButton = -1;
            InputRouter.dispatchMouse(x, y, button, false, 0, () -> {
                onMouseReleased(x, y, button);
                return null;
            });
            DragState.get(this).stopDrag(button);
        }
        if (DragState.get(this).isDragging()) {
            final DragState ds = DragState.get(this);
            onMouseDrag(event.mouseX, event.mouseY, ds.button, System.currentTimeMillis() - ds.startMs);
        }
        if (event.wheelDelta != 0f) {
            final int scroll = event.wheelDelta > 0 ? 1 : -1;
            event.wheelDelta = 0f;
            InputRouter.dispatchMouse(event.mouseX, event.mouseY, -1, false, scroll, () -> {
                onMouseScroll(event.mouseX, event.mouseY, scroll);
                return null;
            });
        }
        // Keys before text – matches Mui2UI pre-wrapper ordering (keys then text)
        for (int i = 0; i < event.keyCount; i++) {
            final KeyEvent key = event.keys[i];
            InputRouter.dispatchKey(key, () -> {
                onKeyPressed(key);
                return null;
            });
        }
        event.keyCount = 0;

        if (!event.text.isEmpty()) {
            final String text = event.text.toString();
            event.text.setLength(0);
            onTextInput(text);
        }
    }

    /**
     * Updates pointer hover state even when no button changed.
     *
     * @param mouseX pointer X in GUI units
     * @param mouseY pointer Y in GUI units from the top
     * @param partialTicks fractional tick for animation
     */
    default void onHoverUpdate(int mouseX, int mouseY, float partialTicks) {}

    /**
     * Handles a mouse button press.
     *
     * @param mouseX pointer X in GUI units
     * @param mouseY pointer Y in GUI units from the top
     * @param button Minecraft/LWJGL button index: 0 for left, 1 for right, 2 for middle
     */
    default void onMouseClicked(int mouseX, int mouseY, int button) {}

    /**
     * Handles a mouse button release.
     *
     * @param mouseX pointer X in GUI units
     * @param mouseY pointer Y in GUI units from the top
     * @param button released Minecraft/LWJGL button index: 0 for left, 1 for right, 2 for middle
     */
    default void onMouseReleased(int mouseX, int mouseY, int button) {}

    /**
     * Continues a drag while the adapter's remembered button remains held.
     *
     * <p>
     * The default dispatcher calls this on each input pass while a drag is active, even when the pointer has not moved.
     * Timing starts when it handles the press, so time spent waiting in the native event queue is not included.
     *
     * @param mouseX current pointer X in GUI units
     * @param mouseY current pointer Y in GUI units from the top
     * @param button button that started the drag
     * @param heldMs elapsed wall-clock milliseconds since the dispatcher handled the press
     */
    default void onMouseDrag(int mouseX, int mouseY, int button, long heldMs) {}

    /**
     * Handles the sign of this frame's accumulated wheel movement.
     *
     * @param mouseX pointer X in GUI units
     * @param mouseY pointer Y in GUI units from the top
     * @param scroll positive one or negative one; magnitude is normalized
     */
    default void onMouseScroll(int mouseX, int mouseY, int scroll) {}

    /**
     * Handles a legacy key-down event; text composition uses {@link #onTextInput}.
     *
     * <p>
     * In the default dispatcher, even a letter-key press normally carries a zero character. Use the key code for
     * shortcuts and navigation, and handle decoded text in {@code onTextInput} rather than deriving it from that code.
     *
     * @param typedChar legacy character; normally zero for physical key transitions
     * @param keyCode LWJGL2-compatible key code
     */
    default void onKeyTyped(char typedChar, int keyCode) {}

    /**
     * Handles a legacy key-up event.
     *
     * @param typedChar event character, possibly zero
     * @param keyCode LWJGL2-compatible key code
     */
    default void onKeyReleased(char typedChar, int keyCode) {}

    /**
     * Routes key presses and releases to the matching legacy hooks.
     *
     * @param key borrowed mutable key event; copy values if retaining them
     */
    default void onKeyPressed(KeyEvent key) {
        if (key.pressed())
            onKeyTyped(key.character(), key.keyCode());
        else
            onKeyReleased(key.character(), key.keyCode());

    }

    /**
     * Receives decoded text independently of physical key events. A string may contain several Unicode code points; do
     * not assume one char.
     *
     * @param text nonempty text accumulated for this dispatch
     */
    default void onTextInput(String text) {}

    /**
     * Clears focused-widget state owned by this adapter. HostUI's default implementation does nothing.
     *
     * <p>
     * The HEI wrapper calls this when it consumes a mouse press. Implementations clear their own widget focus without
     * changing which native desktop window has focus.
     */
    default void clearComponentFocus() {}

    /**
     * Per-adapter memory for the default drag dispatcher. Weak keys allow an otherwise unreachable adapter to be
     * collected without explicit map cleanup. Access is confined to the client thread; the map is not synchronized.
     */
    final class DragState {
        /** Creates idle drag memory with no button held. */
        public DragState() {}

        /** Remembered button, or -1 when no drag is active. */
        private int button = -1;
        /** Wall-clock time at the latest press that started a drag. */
        private long startMs;

        /** Weak adapter keys; values do not hold their adapters alive. */
        private static final Map<HostUI, DragState> MAP = new WeakHashMap<>();

        /**
         * Retrieves or creates drag memory for an adapter.
         *
         * @param ui adapter receiving input
         * @return its reusable drag state
         */
        static DragState get(HostUI ui) {
            return MAP.computeIfAbsent(ui, k -> new DragState());
        }

        /**
         * Starts a drag, replacing any previously remembered button.
         *
         * @param b pressed button index
         */
        void startDrag(int b) {
            button = b;
            startMs = System.currentTimeMillis();
        }

        /**
         * Ends a drag only when its own button is released.
         *
         * @param b released button index
         */
        void stopDrag(int b) {
            if (button == b)
                button = -1;
        }

        /**
         * Tests whether a button is still remembered as held.
         *
         * @return true while a drag is active
         */
        boolean isDragging() {
            return button != -1;
        }
    }
}
