package com.sbancuz.offscreen.window;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.HashMap;
import java.util.Map;

import com.sbancuz.offscreen.Offscreen;

import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.windows.RECT;
import org.lwjgl.system.windows.User32;

/** Constrains the system's resize rectangle before Windows applies it. */
final class WindowsResize {
    /** Destruction and modal window sizing messages. */
    private static final int DESTROY = 0x0082, SIZING = 0x0214, ENTER_SIZE_MOVE = 0x0231, EXIT_SIZE_MOVE = 0x0232;
    /** Message sent after Windows applies a window size. */
    private static final int SIZE = 0x0005;
    /** Left, right, and top sizing edges. */
    private static final int LEFT = 1, RIGHT = 2, TOP = 3, TOP_LEFT = 4, TOP_RIGHT = 5;
    /** Bottom sizing edges. */
    private static final int BOTTOM = 6, BOTTOM_LEFT = 7, BOTTOM_RIGHT = 8;

    /** Resize handlers by native window handle. */
    private static final Map<Long, WindowsResize> WINDOWS = new HashMap<>();
    /** Linker for Win32 calls and the window callback. */
    private static final Linker LINKER = Linker.nativeLinker();
    /** Library for window subclassing. */
    private static final SymbolLookup COMCTL = SymbolLookup.libraryLookup("comctl32.dll", Arena.global());
    /** Library for window bounds and timers. */
    private static final SymbolLookup USER = SymbolLookup.libraryLookup("user32.dll", Arena.global());
    /** Signature of a Windows subclass callback. */
    private static final FunctionDescriptor SUBCLASS = FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG,
            JAVA_LONG, JAVA_LONG, JAVA_LONG);
    /** Registers the window callback. */
    private static final MethodHandle INSTALL = function(COMCTL, "SetWindowSubclass",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG));
    /** Unregisters the window callback. */
    private static final MethodHandle REMOVE = function(COMCTL, "RemoveWindowSubclass",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG));
    /** Forwards messages to the next window procedure. */
    private static final MethodHandle NEXT = function(COMCTL, "DefSubclassProc",
            FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG));
    /** Signature shared by the two rectangle queries. */
    private static final FunctionDescriptor RECT_QUERY = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS);
    /** Reads the complete window rectangle. */
    private static final MethodHandle WINDOW_RECT = function(USER, "GetWindowRect", RECT_QUERY);
    /** Reads the drawable client rectangle. */
    private static final MethodHandle CLIENT_RECT = function(USER, "GetClientRect", RECT_QUERY);
    /** Schedules redraws during Windows sizing. */
    private static final MethodHandle START_TIMER = function(USER, "SetTimer",
            FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG, JAVA_INT, ADDRESS));
    /** Cancels the redraw timer. */
    private static final MethodHandle STOP_TIMER = function(USER, "KillTimer",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG));
    /** Callback kept alive for every registered window. */
    private static final MemorySegment PROCEDURE = procedure();

    /** Offscreen window that owns rendering and GUI scale. */
    private final Window window;
    /** Win32 handle of the owning SDL window. */
    private final MemorySegment hwnd;
    /** Caption style to restore when snapping is removed. */
    private final boolean hadMaximizeButton;
    /** Current content dimensions and scale choices. */
    private ResizeSteps steps;
    /** Whether Windows is inside its native sizing loop. */
    private boolean sizing;

    /**
     * Captures the caption style for later restoration.
     *
     * @param window owning Offscreen window
     * @param hwnd native window handle
     */
    private WindowsResize(Window window, MemorySegment hwnd) {
        this.window = window;
        this.hwnd = hwnd;
        hadMaximizeButton = (User32.GetWindowLongPtr(hwnd.address(), User32.GWL_STYLE) & User32.WS_MAXIMIZEBOX) != 0;
    }

    /**
     * Registers the resize handler on the SDL window.
     *
     * @param window owning Offscreen window
     * @param sdlWindow native SDL pointer
     * @return installed handler, or null when Windows rejects it
     */
    static WindowsResize install(Window window, long sdlWindow) {
        int properties = SDLVideo.SDL_GetWindowProperties(sdlWindow);
        long handle = SDLProperties.SDL_GetPointerProperty(properties, SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0);
        if (handle == 0)
            return null;
        MemorySegment hwnd = MemorySegment.ofAddress(handle);
        try {
            var resize = new WindowsResize(window, hwnd);
            if ((int) INSTALL.invokeExact(hwnd, PROCEDURE, 0L, 0L) == 0)
                return null;
            WINDOWS.put(handle, resize);
            resize.maximizeButton(false);
            return resize;
        } catch (Throwable failure) {
            throw new IllegalStateException("Could not attach stepped window resizing", failure);
        }
    }

    /**
     * Updates the native maximize button.
     *
     * @param enabled whether ordinary maximize is available
     */
    void maximizeButton(boolean enabled) {
        long style = User32.GetWindowLongPtr(hwnd.address(), User32.GWL_STYLE);
        long next = enabled ? style | User32.WS_MAXIMIZEBOX : style & ~User32.WS_MAXIMIZEBOX;
        if (style == next)
            return;
        try (var stack = MemoryStack.stackPush()) {
            var error = stack.mallocInt(1);
            User32.SetWindowLongPtr(error, hwnd.address(), User32.GWL_STYLE, next);
            User32.SetWindowPos(error, hwnd.address(), 0, 0, 0, 0, 0, User32.SWP_FRAMECHANGED | User32.SWP_NOMOVE
                    | User32.SWP_NOSIZE | User32.SWP_NOZORDER | User32.SWP_NOACTIVATE);
        }
    }

    /**
     * Fits the client area and saves the new scale choices.
     *
     * @param next content dimensions and step choices
     * @param scale initial allowed scale
     * @return true if the window accepted the new size
     */
    boolean configure(ResizeSteps next, int scale) {
        try (var stack = MemoryStack.stackPush()) {
            RECT outer = RECT.malloc(stack);
            RECT client = RECT.malloc(stack);
            if (!bounds(hwnd, outer, client))
                return false;
            int width = next.width() * scale;
            int height = next.height() * scale;
            if (width != client.right() || height != client.bottom()) {
                width += outer.right() - outer.left() - client.right();
                height += outer.bottom() - outer.top() - client.bottom();
                if (!User32.SetWindowPos(stack.mallocInt(1), hwnd.address(), 0, 0, 0, width, height,
                        User32.SWP_NOMOVE | User32.SWP_NOZORDER | User32.SWP_NOACTIVATE))
                    return false;
            }
            steps = next;
            return true;
        } catch (Throwable failure) {
            throw new IllegalStateException("Could not fit stepped window resizing", failure);
        }
    }

    /** Restores ordinary window controls and removes the callback. */
    void close() {
        try {
            WINDOWS.remove(hwnd.address());
            stopSizing();
            REMOVE.invoke(hwnd, PROCEDURE, 0L);
            maximizeButton(hadMaximizeButton);
        } catch (Throwable failure) {
            Offscreen.LOG.error("Could not clear stepped window resizing", failure);
        }
    }

    /**
     * Resolves a callable Win32 function.
     *
     * @param library library containing the function
     * @param name exported symbol
     * @param descriptor native call signature
     * @return callable function
     */
    private static MethodHandle function(SymbolLookup library, String name, FunctionDescriptor descriptor) {
        return LINKER.downcallHandle(library.findOrThrow(name), descriptor);
    }

    /**
     * Creates the Win32 callback.
     *
     * @return callback address
     */
    private static MemorySegment procedure() {
        try {
            return LINKER.upcallStub(
                    MethodHandles.lookup().findStatic(WindowsResize.class, "handle", SUBCLASS.toMethodType()), SUBCLASS,
                    Arena.global());
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Handles resize events and forwards other messages.
     *
     * @param hwnd window receiving the message
     * @param message Windows message number
     * @param wParam first message argument
     * @param lParam second message argument
     * @param id subclass identifier
     * @param data registration data supplied by Windows
     * @return native message result
     */
    private static long handle(MemorySegment hwnd, int message, long wParam, long lParam, long id, long data) {
        var resize = WINDOWS.get(hwnd.address());
        try {
            if (resize != null) {
                if (message == DESTROY) {
                    WINDOWS.remove(hwnd.address());
                    resize.stopSizing();
                    REMOVE.invoke(hwnd, PROCEDURE, id);
                }
                if (message == SIZING && resize.snap((int) wParam, lParam))
                    return 1;
                if (message == ENTER_SIZE_MOVE)
                    resize.sizing = true;
                if (message == EXIT_SIZE_MOVE)
                    resize.stopSizing();
                if (message == User32.WM_TIMER && wParam == PROCEDURE.address()) {
                    if (resize.sizing)
                        resize.window.tryRenderFrame();
                    return 0;
                }
            }
        } catch (Throwable failure) {
            Offscreen.LOG.error("Native window resize failed", failure);
        }
        try {
            long result = (long) NEXT.invokeExact(hwnd, message, wParam, lParam);
            if (message == SIZE && resize != null && resize.sizing) {
                // The modal sizing loop may outlast a frame-limited redraw.
                START_TIMER.invoke(hwnd, PROCEDURE.address(), 16, MemorySegment.NULL);
                resize.window.tryRenderFrame();
            }
            return result;
        } catch (Throwable failure) {
            Offscreen.LOG.error("Native window sizing event failed", failure);
            return 0;
        }
    }

    /**
     * Stops redraws when the native sizing loop exits.
     *
     * @throws Throwable if the timer call fails
     */
    private void stopSizing() throws Throwable {
        if (sizing) {
            sizing = false;
            STOP_TIMER.invoke(hwnd, PROCEDURE.address());
        }
    }

    /**
     * Reads both window rectangles.
     *
     * @param hwnd target window
     * @param outer destination for outer bounds
     * @param client destination for client bounds
     * @return true if both queries succeeded
     * @throws Throwable if a native call fails
     */
    private static boolean bounds(MemorySegment hwnd, RECT outer, RECT client) throws Throwable {
        return (int) WINDOW_RECT.invokeExact(hwnd, MemorySegment.ofAddress(outer.address())) != 0
                && (int) CLIENT_RECT.invokeExact(hwnd, MemorySegment.ofAddress(client.address())) != 0;
    }

    /**
     * Rewrites the proposal while keeping the opposite edge fixed.
     *
     * @param edge native edge or corner being dragged
     * @param address rectangle address supplied by Windows
     * @return true if the proposed bounds were updated
     * @throws Throwable if a native call fails
     */
    private boolean snap(int edge, long address) throws Throwable {
        if (steps == null || address == 0 || edge < LEFT || edge > BOTTOM_RIGHT)
            return false;
        try (var stack = MemoryStack.stackPush()) {
            RECT outer = RECT.malloc(stack);
            RECT client = RECT.malloc(stack);
            if (!bounds(hwnd, outer, client))
                return false;

            int frameWidth = outer.right() - outer.left() - client.right();
            int frameHeight = outer.bottom() - outer.top() - client.bottom();
            RECT proposed = RECT.create(address);
            int scale = scaleFor(edge, proposed.right() - proposed.left() - frameWidth,
                    proposed.bottom() - proposed.top() - frameHeight, steps);
            int width = steps.width() * scale + frameWidth;
            int height = steps.height() * scale + frameHeight;
            int x = edge == LEFT || edge == TOP_LEFT || edge == BOTTOM_LEFT
                    ? proposed.right() - width
                    : proposed.left();
            int y = edge == TOP || edge == TOP_LEFT || edge == TOP_RIGHT ? proposed.bottom() - height : proposed.top();
            proposed.set(x, y, x + width, y + height);
            window.guiScale(scale);
            return true;
        }
    }

    /**
     * Chooses a scale using the axes controlled by the dragged border.
     *
     * @param edge native edge or corner being dragged
     * @param width proposed client width
     * @param height proposed client height
     * @param steps allowed scales and content dimensions
     * @return nearest allowed scale
     */
    private static int scaleFor(int edge, int width, int height, ResizeSteps steps) {
        double horizontal = (double) width / steps.width();
        double vertical = (double) height / steps.height();
        double requested = switch (edge) {
            case LEFT, RIGHT -> horizontal;
            case TOP, BOTTOM -> vertical;
            default -> Math.min(horizontal, vertical);
        };
        return steps.nearest(requested);
    }
}
