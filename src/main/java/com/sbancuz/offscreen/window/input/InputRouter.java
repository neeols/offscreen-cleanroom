package com.sbancuz.offscreen.window.input;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.function.Supplier;

import com.cleanroommc.lwjgly.LWJGLY;
import com.cleanroommc.lwjgly.spi.WindowBridge;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.Minecraft;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDL_CommonEvent;
import org.lwjgl.sdl.SDL_EventFilter;
import org.lwjgl.sdl.SDL_WindowEvent;

/**
 * Routes native events to their windows and lends legacy input APIs a hosted view.
 *
 * <p>
 * Old Minecraft GUI code reads global Keyboard/Mouse methods. During a hosted action, a temporary {@link WindowBridge}
 * answers those reads for the detached window, while preventing that action from draining or grabbing the main window's
 * input. The previous bridge, dimensions, current events, and repeat setting are restored afterward, including when
 * addon code throws.
 *
 * <p>
 * Scoped operations must run sequentially on the client thread. Nested scopes retain their outer values, but these
 * static markers are not thread-local. The native watcher copies relevant events into each window's synchronized queue;
 * it does not render or invoke GUI callbacks.
 */
public final class InputRouter {

    /** LWJGLY's legacy Keyboard current-event slot, borrowed during dispatch. */
    private static final Field KEY_CURRENT = currentField(Keyboard.class);
    /** LWJGLY's legacy Mouse current-event slot, borrowed during dispatch. */
    private static final Field MOUSE_CURRENT = currentField(Mouse.class);
    /** Keystroke constructor for the installed LWJGLY version. */
    private static final MethodHandle KEY_EVENT_CONSTRUCTOR = keyEventConstructor();
    /** Window currently lending input state to GUI code, or null outside a scope. */
    private static Window active;
    /** Key transition whose modifier snapshot takes priority over current held state. */
    private static KeyEvent activeKey;
    /** Mouse transition exposed to legacy event queries during a callback. */
    private static WindowBridge.MouseEvent activeMouse;
    /** Borrowed live SDL-ID registry owned by the driver. */
    private final Map<Integer, Window> windows;
    /** Retained native callback for the process-lifetime driver; must remain strongly reachable. */
    private final SDL_EventFilter watch;

    /**
     * Registers an SDL event watcher for the driver's lifetime. This router is intended to be constructed once; it has
     * no independent shutdown API.
     *
     * @param windows live map of native IDs to windows
     * @throws IllegalStateException if SDL cannot install the watcher
     */
    public InputRouter(final Map<Integer, Window> windows) {
        this.windows = windows;
        watch = SDL_EventFilter.create(this::onSdlEvent);
        if (!SDLEvents.SDL_AddEventWatch(watch, 0L)) {
            watch.free();
            throw new IllegalStateException("Unable to register Offscreen input watch: " + Window.sdlError());
        }
    }

    /**
     * Resolves LWJGLY's implementation-specific static current-event field.
     *
     * @param type legacy input facade class
     * @return accessible field used for scoped substitution
     * @throws IllegalStateException if the installed facade lacks the expected field
     */
    private static Field currentField(Class<?> type) {
        try {
            Field field = type.getDeclaredField("current");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Unsupported LWJGLY input implementation", failure);
        }
    }

    /**
     * Reads a static input slot while converting reflective access failures to runtime errors.
     *
     * @param field accessible static field
     * @return current field value, possibly null
     * @throws IllegalStateException if access fails
     */
    private static Object get(Field field) {
        try {
            return field.get(null);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * Replaces a static input slot for dispatch or restoration.
     *
     * @param field accessible static field
     * @param value replacement event, possibly null
     * @throws IllegalStateException if access fails
     */
    private static void set(Field field, Object value) {
        try {
            field.set(null, value);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * Resolves the keystroke constructor that matches the installed LWJGLY API.
     *
     * @return constructor accepting the full input record
     */
    private static MethodHandle keyEventConstructor() {
        var lookup = MethodHandles.publicLookup();
        var withModifiers = MethodType.methodType(void.class, int.class, int.class, boolean.class, boolean.class,
                char.class, long.class, int.class);
        try {
            try {
                return lookup.findConstructor(WindowBridge.KeyEvent.class, withModifiers);
            } catch (NoSuchMethodException absent) {
                // LWJGLY 2.3 uses the same event fields without the trailing SDL modifiers.
                int last = withModifiers.parameterCount() - 1;
                MethodHandle legacy = lookup.findConstructor(WindowBridge.KeyEvent.class,
                        withModifiers.dropParameterTypes(last, last + 1));
                return MethodHandles.dropArguments(legacy, last, int.class);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Unsupported LWJGLY key event implementation", failure);
        }
    }

    /**
     * Converts queued keyboard input into an LWJGLY event.
     *
     * @param key queued Offscreen keyboard input
     * @return keyboard event for the Minecraft window bridge
     */
    private static WindowBridge.KeyEvent bridgeKeyEvent(KeyEvent key) {
        try {
            return (WindowBridge.KeyEvent) KEY_EVENT_CONSTRUCTOR.invokeExact(key.sdlScanCode(), key.sdlKeyCode(),
                    key.pressed(), false, key.character(), System.nanoTime(), key.sdlMod());
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Unable to create LWJGLY key event", failure);
        }
    }

    /**
     * Runs client code as though input and display dimensions belonged to one hosted window. The native OS focus is not
     * changed. Focus queries inside the borrowed bridge deliberately report true so ordinary widgets can process the
     * supplied input.
     *
     * @param window non-null window supplying held input and drawable dimensions
     * @param action callback executed immediately; failures propagate after restoration
     */
    public static void runScoped(Window window, Runnable action) {
        Window previous = active;
        KeyEvent previousKey = activeKey;
        WindowBridge.MouseEvent previousMouse = activeMouse;
        WindowBridge bridge = LWJGLY.windowBridge();
        Object key = get(KEY_CURRENT);
        Object mouse = get(MOUSE_CURRENT);
        boolean repeatEvents = Keyboard.areRepeatEventsEnabled();
        Minecraft mc = Minecraft.getMinecraft();
        int displayWidth = mc.displayWidth, displayHeight = mc.displayHeight;
        // Forward unrelated platform operations to the original bridge. Override
        // only the view of input and size needed to isolate this hosted action.
        WindowBridge scoped = (WindowBridge) Proxy.newProxyInstance(WindowBridge.class.getClassLoader(),
                new Class<?>[]{WindowBridge.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "keyDown" -> keyDown(window, (int) args[0]);
                        case "mouseButtonDown" -> activeMouse != null && activeMouse.button() == (int) args[0]
                                ? activeMouse.pressed()
                                : window.mouseButtonDown((int) args[0]);
                        case "mouseX" -> activeMouse == null ? window.inputX() : activeMouse.x();
                        case "mouseY" -> activeMouse == null ? window.inputY() : activeMouse.y();
                        case "width" -> window.getPixelWidth();
                        case "height" -> window.getPixelHeight();
                        case "focused", "mouseInside" -> true;
                        case "mouseGrabbed" -> false;
                        // Event delivery is explicit below. Legacy polling must not
                        // consume the main game's queue or recapture its mouse.
                        case "queuedMouseEvents", "queuedKeyEvents" -> 0;
                        case "nextMouseEvent", "nextKeyEvent", "grabMouse", "mousePosition", "textInput", "pump" ->
                            null;
                        case "takeMouseDeltaX", "takeMouseDeltaY", "takeMouseWheel" -> 0f;
                        default -> {
                            try {
                                yield method.invoke(bridge, args);
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                        }
                    };
                });
        active = window;
        activeKey = null;
        activeMouse = null;
        LWJGLY.setWindowBridge(scoped);
        mc.displayWidth = window.getPixelWidth();
        mc.displayHeight = window.getPixelHeight();
        try {
            action.run();
        } finally {
            // Restore even after a nested scope or failing widget callback.
            mc.displayWidth = displayWidth;
            mc.displayHeight = displayHeight;
            LWJGLY.setWindowBridge(bridge);
            active = previous;
            activeKey = previousKey;
            activeMouse = previousMouse;
            set(KEY_CURRENT, key);
            set(MOUSE_CURRENT, mouse);
            Keyboard.enableRepeatEvents(repeatEvents);
        }
    }

    /**
     * Exposes one mouse event while a GUI callback runs, restoring the previous event afterward. GUI coordinates are
     * converted to the bridge's drawable-pixel coordinates when a window scope is active; without a scope they pass
     * through unchanged.
     *
     * <p>
     * Supply wheel movement in notches. LWJGLY converts it to legacy units when {@code Mouse.getEventDWheel()} is read,
     * using 120 units per notch. Do not multiply the wheel argument by 120 before passing it here.
     *
     * @param <T> callback result type
     * @param guiX pointer X in scaled GUI units
     * @param guiY pointer Y in scaled GUI units from the top
     * @param button Minecraft button index, or a negative value for no button
     * @param pressed button-down state for this transition
     * @param wheel vertical wheel movement in notches; zero for ordinary button events
     * @param action callback querying the synthetic legacy event
     * @return callback result
     */
    public static <T> T dispatchMouse(int guiX, int guiY, int button, boolean pressed, float wheel,
            Supplier<T> action) {
        Object previous = get(MOUSE_CURRENT);
        WindowBridge.MouseEvent previousMouse = activeMouse;
        int sdlButton = button < 0 ? 0 : switch (button) {
            case 0 -> 1;
            case 1 -> 3;
            case 2 -> 2;
            default -> button + 1;
        };
        float x = active == null ? guiX : (float) guiX * active.getPixelWidth() / Math.max(1, active.getGuiWidth());
        float y = active == null ? guiY : (float) guiY * active.getPixelHeight() / Math.max(1, active.getGuiHeight());
        activeMouse = new WindowBridge.MouseEvent(sdlButton, pressed, x, y, 0, 0, wheel, System.nanoTime());
        set(MOUSE_CURRENT, activeMouse);
        try {
            return action.get();
        } finally {
            set(MOUSE_CURRENT, previous);
            activeMouse = previousMouse;
        }
    }

    /**
     * Exposes a key transition and its modifier snapshot to one GUI callback. Uses SDL identity for the bridge, which
     * translates for the legacy facade. Previous event pointers are restored even if the callback fails.
     *
     * @param <T> callback result type
     * @param key borrowed event values for this dispatch
     * @param action callback querying the synthetic legacy key event
     * @return callback result
     */
    public static <T> T dispatchKey(KeyEvent key, Supplier<T> action) {
        Object previous = get(KEY_CURRENT);
        KeyEvent previousKey = activeKey;
        set(KEY_CURRENT, bridgeKeyEvent(key));
        activeKey = key;
        try {
            return action.get();
        } finally {
            set(KEY_CURRENT, previous);
            activeKey = previousKey;
        }
    }

    /**
     * Resolves held state as it was for the currently dispatched key when possible. Modifiers use the event's snapshot
     * so a later native release does not erase Ctrl/Shift/Alt before an older queued shortcut is processed.
     *
     * @param window owner of fallback held state
     * @param scancode queried SDL physical-key index
     * @return event-time modifier/transition state, otherwise current held state
     */
    private static boolean keyDown(Window window, int scancode) {
        if (activeKey != null) {
            int mask = switch (scancode) {
                case org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_LCTRL -> org.lwjgl.sdl.SDLKeycode.SDL_KMOD_LCTRL;
                case org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_RCTRL -> org.lwjgl.sdl.SDLKeycode.SDL_KMOD_RCTRL;
                case org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_LSHIFT -> org.lwjgl.sdl.SDLKeycode.SDL_KMOD_LSHIFT;
                case org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_RSHIFT -> org.lwjgl.sdl.SDLKeycode.SDL_KMOD_RSHIFT;
                case org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_LALT -> org.lwjgl.sdl.SDLKeycode.SDL_KMOD_LALT;
                case org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_RALT -> org.lwjgl.sdl.SDLKeycode.SDL_KMOD_RALT;
                default -> 0;
            };
            if (mask != 0)
                return (activeKey.sdlMod() & mask) != 0;
            if (scancode == activeKey.sdlScanCode())
                return activeKey.pressed();
        }
        return window.keyDown(scancode);
    }

    /**
     * Marks a window unfocused and clears its remembered held keys/buttons. The historical name does not imply a
     * separate owner comparison: this always clears the supplied window, as needed on focus loss or removal.
     *
     * @param window window losing input ownership
     */
    public void releaseIfOwner(final Window window) {
        window.setFocusState(false);
        window.clearInputState();
    }

    /**
     * Watches relevant SDL events, updates focus, and copies events to their owner. Unrelated event kinds and unknown
     * window IDs are ignored. Returning true leaves normal SDL event processing intact; this watcher does not consume
     * it.
     *
     * @param userdata unused native registration cookie
     * @param eventPtr event address valid only during the native callback
     * @return always true
     */
    private boolean onSdlEvent(final long userdata, final long eventPtr) {
        if (windows.isEmpty())
            return true;
        int type = SDL_CommonEvent.ntype(eventPtr);
        boolean relevant = (type >= SDLEvents.SDL_EVENT_WINDOW_FIRST && type <= SDLEvents.SDL_EVENT_WINDOW_LAST)
                || type == SDLEvents.SDL_EVENT_KEY_DOWN || type == SDLEvents.SDL_EVENT_KEY_UP
                || type == SDLEvents.SDL_EVENT_TEXT_INPUT || type == SDLEvents.SDL_EVENT_MOUSE_MOTION
                || type == SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN || type == SDLEvents.SDL_EVENT_MOUSE_BUTTON_UP
                || type == SDLEvents.SDL_EVENT_MOUSE_WHEEL;
        if (!relevant)
            return true;
        // All event kinds accepted above carry a window ID in this SDL union slot.
        Window window = windows.get(SDL_WindowEvent.nwindowID(eventPtr));
        if (window == null)
            return true;
        if (type == SDLEvents.SDL_EVENT_WINDOW_FOCUS_GAINED)
            window.setFocusState(true);
        else if (type == SDLEvents.SDL_EVENT_WINDOW_FOCUS_LOST)
            releaseIfOwner(window);
        window.capture(eventPtr);
        return true;
    }

    /**
     * Converts SDL's left/middle/right numbering to Minecraft's left/right/middle order. Extra buttons keep their
     * relative order after converting to zero-based indexing.
     *
     * @param sdlButton positive SDL button number
     * @return Minecraft/LWJGL button index
     */
    public static int sdlToGuiButton(final int sdlButton) {
        return switch (sdlButton) {
            case 1 -> 0;
            case 3 -> 1;
            case 2 -> 2;
            default -> sdlButton - 1;
        };
    }
}
