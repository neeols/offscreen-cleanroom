package com.sbancuz.offscreen.compat.groovy;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.cleanroommc.groovyscript.api.GroovyBlacklist;
import com.cleanroommc.groovyscript.api.GroovyPlugin;
import com.cleanroommc.groovyscript.compat.mods.GroovyContainer;
import com.cleanroommc.groovyscript.compat.mods.GroovyPropertyContainer;
import com.cleanroommc.groovyscript.registry.VirtualizedRegistry;

import net.minecraftforge.fml.common.FMLCommonHandler;

import groovy.lang.Closure;

/**
 * Optional GroovyScript entry point exposing {@code mods.offscreencleanroom.windows}.
 *
 * <p>
 * GroovyScript discovers this plugin only when installed. Its container can be created on either physical side without
 * loading Minecraft's GUI classes. Window/button operations explicitly require the main client thread; common scripts
 * can guard them with {@code FMLCommonHandler.instance().getSide().isClient()}.
 */
public final class OffscreenGroovyPlugin implements GroovyPlugin {
    /**
     * Allows GroovyScript to construct the discovered plugin.
     */
    public OffscreenGroovyPlugin() {}

    /**
     * Identifies the owning Forge mod.
     *
     *
     * @return stable Forge mod identifier
     */
    @Override
    public String getModId() {
        return "offscreencleanroom";
    }

    /**
     * Names this optional scripting container.
     *
     *
     * @return readable GroovyScript container name
     */
    @Override
    public String getContainerName() {
        return "OffscreenCleanroom";
    }

    /**
     * Accepts discovery without creating native resources or publishing definitions.
     *
     *
     * @param container actual optional plugin container; setup has no native side effects
     */
    @Override
    public void onCompatLoaded(GroovyContainer<?> container) {}

    /**
     * Creates a named facade with an independent resource owner.
     *
     *
     * @return fresh property container retaining its own script resource owner
     */
    @Override
    public GroovyPropertyContainer createGroovyPropertyContainer() {
        return new Container();
    }

    /**
     * Common-side-safe named registry container.
     */
    public static final class Container extends GroovyPropertyContainer {
        /**
         * Owned windows, actions and shared button construction for this script registry.
         */
        public final Windows windows = new Windows();
        /**
         * Creates only Java bookkeeping, never a native desktop window.
         */
        public Container() {}
    }

    /**
     * Client-only script operations with reload ownership above the full Java API.
     *
     * <p>
     * Returned builders are the actual {@code OffscreenButtons.Builder}, so closures can use every shared visual option
     * and build vanilla or ModularUI controls. The default action tracks its opened window. Replacing that action with
     * arbitrary Java API calls transfers resource ownership back to the script author.
     *
     * <p>
     * Reload invalidates old callbacks immediately, then schedules closure of this registry's windows and removal of
     * its attached actions on the client thread. It never closes unrelated addon windows. Native cleanup can therefore
     * complete after the reload hook returns. The facade does not run GUI work on a dedicated server or worker thread.
     */
    public static final class Windows extends VirtualizedRegistry<Object> {
        /**
         * Native window objects retained without exposing client classes to common class loading.
         */
        private final List<Object> owned = new ArrayList<>();
        /**
         * Weak button references permit discarded screens to be collected before reload.
         */
        private final List<Attachment> attachments = new ArrayList<>();
        /**
         * Retained callback handles allow reload to release script closures even if a foreign GUI keeps its button.
         */
        private final List<Callback> callbacks = new ArrayList<>();
        /**
         * Exact adapter receipts removed independently of other registrations for the same screen class.
         */
        private final List<AutoCloseable> adapters = new ArrayList<>();
        /**
         * Reload generation checked by callbacks, including callbacks retained by already-open external GUIs.
         */
        private volatile long generation;

        /**
         * Creates an empty named owner without loading native GUI classes.
         */
        public Windows() {
            super(List.of("windows"));
        }

        /**
         * Opens a fresh client-only script screen and owns the resulting native window until close or reload.
         *
         *
         * @param screen zero-argument closure constructing a fresh supported screen
         * @return actual Offscreen Window object, usable through its full Java API in Groovy
         * @throws IllegalStateException outside the main client thread or when adaptation/native setup fails
         */
        public Object open(Closure<?> screen) {
            return open(screen, "Offscreen", 1280, 800);
        }

        /**
         * Opens a titled, sized client-only script screen with reload cleanup.
         *
         *
         * @param screen fresh-screen closure, invoked exactly once by this open
         * @param title native desktop title
         * @param width positive native logical width
         * @param height positive native logical height
         * @return actual owned window
         * @throws IllegalStateException outside the main client thread
         * @throws IllegalArgumentException if dimensions or screen adaptation are invalid
         */
        public Object open(Closure<?> screen, String title, int width, int height) {
            return openAtGeneration(screen, title, width, height, generation, false);
        }

        /**
         * Carries a callback's expected generation across native construction, including a concurrent reload between
         * callback dispatch and the first factory call. Stale callbacks close partial output and become inert.
         *
         *
         * @param screen fresh-screen closure
         * @param title desktop title
         * @param width logical width
         * @param height logical height
         * @param createdIn expected generation
         * @param callback whether stale invocation should silently return instead of rejecting a direct open
         * @return owned window or null for a stale callback
         */
        private Object openAtGeneration(Closure<?> screen, String title, int width, int height, long createdIn,
                boolean callback) {
            clientThread();
            Objects.requireNonNull(screen, "screen");
            if (createdIn != generation) {
                if (callback)
                    return null;
                throw new IllegalStateException("Scripts reloaded before the window could be created");
            }
            Object window = Client.open(screen, title, width, height);
            synchronized (this) {
                if (createdIn != generation) {
                    Client.close(window);
                    if (callback)
                        return null;
                    throw new IllegalStateException("Scripts reloaded while the window was being created");
                }
                owned.add(window);
            }
            return window;
        }

        /**
         * Opens shared controls with this registry's normal reload ownership.
         *
         * @param title desktop title
         * @param width logical width
         * @param height logical height
         * @param controls detached immutable shared declarations
         * @return owned native window
         */
        public Object openWidgets(String title, int width, int height,
                List<com.sbancuz.offscreen.api.widgets.WidgetSpec> controls) {
            clientThread();
            long createdIn = generation;
            Object window = Client.openWidgets(title, width, height, List.copyOf(controls));
            synchronized (this) {
                if (createdIn != generation) {
                    Client.close(window);
                    throw new IllegalStateException("Scripts reloaded during widget creation");
                }
                owned.add(window);
            }
            return window;
        }

        /**
         * Appends an identity-owned adapter rule; reload cannot unregister another owner's same-class rule.
         *
         * @param type concrete screen class or superclass
         * @param factory closure returning a fresh HostUI for its supplied screen
         * @return idempotent cleanup receipt, also retained by this registry
         */
        public AutoCloseable registerAdapter(Class<?> type, Closure<?> factory) {
            clientThread();
            long createdIn = generation;
            synchronized (this) {
                AutoCloseable receipt = Client.registerAdapter(type, factory, () -> generation == createdIn);
                adapters.add(receipt);
                return receipt;
            }
        }

        /**
         * Opens any custom GUI framework through an explicit adapter, retaining script reload ownership.
         *
         *
         * @param screen fresh-screen closure
         * @param adapter closure receiving that screen and returning its HostUI
         * @param title desktop title
         * @param width positive logical width
         * @param height positive logical height
         * @return owned native window
         */
        public Object openAdapted(Closure<?> screen, Closure<?> adapter, String title, int width, int height) {
            clientThread();
            long createdIn = generation;
            Object window = Client.openAdapted(screen, adapter, title, width, height);
            synchronized (this) {
                if (createdIn != generation) {
                    Client.close(window);
                    throw new IllegalStateException("Scripts reloaded while the window was being created");
                }
                owned.add(window);
            }
            return window;
        }

        /**
         * Requires this registry's own live handle, so stale scripts cannot mutate another addon's windows.
         *
         *
         * @param window exact owned handle
         */
        private void requireOwned(Object window) {
            clientThread();
            synchronized (this) {
                if (owned.stream().noneMatch(value -> value == window))
                    throw new IllegalArgumentException("Window is not owned by this script registry");
            }
            if (!Client.isOpen(window))
                throw new IllegalStateException("Window is closed");
        }

        /**
         * Pushes a fresh supported child screen above an owned window's current screen.
         *
         *
         * @param window exact owned handle
         * @param screen fresh-screen closure
         */
        public void push(Object window, Closure<?> screen) {
            requireOwned(window);
            Client.push(window, screen);
        }

        /**
         * Replaces the stack with an explicitly adapted new root.
         *
         *
         * @param window exact owned handle
         * @param screen fresh-screen closure
         * @param adapter closure producing the root's HostUI
         */
        public void replace(Object window, Closure<?> screen, Closure<?> adapter) {
            requireOwned(window);
            Client.replace(window, screen, adapter);
        }

        /**
         * Pops a child while retaining the root.
         *
         *
         * @param window exact owned handle
         * @return true if a child was removed
         */
        public boolean back(Object window) {
            requireOwned(window);
            return Client.back(window);
        }

        /**
         * Configures every native window property through a delegated closure, with ownership checks.
         *
         *
         * @param window exact owned handle
         * @param configure closure receiving the actual Java Window; retain client-thread confinement
         * @return exact owned window
         */
        public Object configure(Object window, Closure<?> configure) {
            requireOwned(window);
            configure.call(window);
            return window;
        }

        /**
         * Creates a shared vanilla-looking builder whose click action opens a reload-owned script screen.
         *
         *
         * @param label visible text; empty text is allowed for an image-only button
         * @param screen fresh-screen closure, retained until the builder/callback is discarded
         * @return actual shared Builder; use its ordinary build or modular method
         * @throws IllegalStateException outside the main client thread
         */
        public Object button(String label, Closure<?> screen) {
            return button(label, screen, null);
        }

        /**
         * Creates a shared button and configures every visual option through a delegated Groovy closure.
         *
         *
         * @param label initial button text
         * @param screen zero-argument fresh-screen closure used by the default owned action
         * @param style receiver closure for the real Builder, or null to keep vanilla appearance
         * @return the configured shared Builder, not an automatically installed GUI control
         * @throws IllegalStateException outside the main client thread
         */
        public Object button(String label, Closure<?> screen, Closure<?> style) {
            clientThread();
            Runnable action = action(screen);
            Object builder = Client.button(label, action);
            if (style != null)
                configure(style, builder);
            return builder;
        }

        /**
         * Adds an owned pop-out callback to an existing custom GuiButton without restyling it.
         *
         *
         * @param button existing GuiButton subclass; the exact object is returned
         * @param screen zero-argument fresh-screen closure
         * @return supplied button with helper action attached
         * @throws IllegalArgumentException if button is not a GuiButton
         * @throws IllegalStateException outside the main client thread
         */
        public Object popOut(Object button, Closure<?> screen) {
            clientThread();
            Runnable action = action(screen);
            Client.attach(button, action);
            synchronized (this) {
                attachments.add(new Attachment(new WeakReference<>(button), action));
            }
            return button;
        }

        /**
         * Creates a click callback for an entirely custom GUI framework, with generation and window ownership.
         *
         *
         * @param screen closure constructing a fresh local screen per accepted invocation
         * @return callback that becomes inert on the next script reload
         */
        public Runnable action(Closure<?> screen) {
            Objects.requireNonNull(screen, "screen");
            synchronized (this) {
                Callback callback = new Callback(this, generation, screen);
                callbacks.add(callback);
                return callback;
            }
        }

        /**
         * Closes one window owned by this registry, leaving unrelated addon windows untouched.
         *
         *
         * @param window exact object returned by open or created by one of this registry's button actions
         * @return true if this registry owned and released it
         * @throws IllegalStateException outside the main client thread
         */
        public boolean close(Object window) {
            clientThread();
            boolean removed;
            synchronized (this) {
                removed = owned.stream().anyMatch(candidate -> candidate == window);
            }
            if (removed)
                Client.close(window);
            if (removed && !Client.isOpen(window))
                synchronized (this) {
                    owned.removeIf(candidate -> candidate == window);
                }
            return removed;
        }

        /**
         * Invalidates callbacks immediately and arranges main-thread disposal of only this owner's resources. Dedicated
         * servers have no native resources, so this hook performs only common Java bookkeeping there.
         */
        @Override
        @GroovyBlacklist
        public void onReload() {
            List<Object> windows;
            List<Attachment> buttons;
            List<AutoCloseable> registrations;
            synchronized (this) {
                generation++;
                for (Callback callback : callbacks)
                    callback.screen = null;
                callbacks.clear();
                windows = List.copyOf(owned);
                owned.clear();
                buttons = List.copyOf(attachments);
                attachments.clear();
                registrations = List.copyOf(adapters);
                adapters.clear();
            }
            if (FMLCommonHandler.instance().getSide().isClient())
                Client.cleanup(windows, buttons, registrations);
        }

        /**
         * Rejects GUI operations before any client-only implementation is linked on the server.
         *
         *
         * @throws IllegalStateException on a dedicated server or outside Minecraft's main client thread
         */
        private static void clientThread() {
            if (!FMLCommonHandler.instance().getSide().isClient())
                throw new IllegalStateException("Offscreen script GUI operations are client-only");
            Client.requireThread();
        }

        /**
         * Runs a rehydrated receiver closure without mutating the caller's original delegate or resolution policy.
         *
         *
         * @param closure caller-owned style closure
         * @param delegate actual shared Builder
         */
        private static void configure(Closure<?> closure, Object delegate) {
            Closure<?> scoped = (Closure<?>) closure.rehydrate(delegate, closure.getOwner(), closure.getThisObject());
            scoped.setResolveStrategy(Closure.DELEGATE_FIRST);
            if (scoped.getMaximumNumberOfParameters() == 0)
                scoped.call();
            else
                scoped.call(delegate);
        }
    }

    /**
     * Exact owned attachment; weak button ownership avoids retaining an otherwise discarded GUI.
     *
     *
     * @param button weak native button reference
     * @param action identity of the callback installed by this registry
     */
    private record Attachment(WeakReference<Object> button, Runnable action) {
    }

    /**
     * Generation-guarded action whose script closure can be released without mutating a caller's GUI.
     */
    private static final class Callback implements Runnable {
        /**
         * Registry owning windows opened by this action.
         */
        private final Windows owner;
        /**
         * Generation in which this callback was created.
         */
        private final long generation;
        /**
         * Script screen closure, explicitly cleared on reload.
         */
        private volatile Closure<?> screen;
        /**
         * Retains one caller-owned closure until activation or reload.
         *
         *
         * @param owner resource owner
         * @param generation expected reload generation
         * @param screen fresh-screen closure
         */
        private Callback(Windows owner, long generation, Closure<?> screen) {
            this.owner = owner;
            this.generation = generation;
            this.screen = screen;
        }

        /**
         * Opens only while both the generation and retained closure remain current.
         */
        @Override
        public void run() {
            Closure<?> current = screen;
            if (current != null && owner.generation == generation)
                owner.openAtGeneration(current, "Offscreen", 1280, 800, generation, true);
        }
    }

    /**
     * All client-only symbols are isolated here and reached only after the physical-side guard.
     */
    private static final class Client {
        /**
         * Static client bridge.
         */
        private Client() {}

        /**
         * Rejects native operations outside Minecraft's client thread.
         *
         *
         * @throws IllegalStateException outside the client thread
         */
        private static void requireThread() {
            if (!net.minecraft.client.Minecraft.getMinecraft().isCallingFromMinecraftThread())
                throw new IllegalStateException(
                        "Call Offscreen script GUI operations from a client GUI/input callback");
        }

        /**
         * Opens controls through the shared native widget adapter.
         *
         * @param title desktop title
         * @param width logical width
         * @param height logical height
         * @param controls immutable declarations
         * @return native window
         */
        private static Object openWidgets(String title, int width, int height,
                List<com.sbancuz.offscreen.api.widgets.WidgetSpec> controls) {
            return com.sbancuz.offscreen.api.widgets.WidgetScreen.open(title, width, height, controls);
        }

        /**
         * Installs a generation-guarded exact registration.
         *
         * @param type screen class
         * @param factory script callback
         * @param live generation predicate
         * @return exact cleanup receipt
         */
        private static AutoCloseable registerAdapter(Class<?> type, Closure<?> factory,
                java.util.function.BooleanSupplier live) {
            return com.sbancuz.offscreen.api.UIRegistry.scoped(type, screen -> {
                if (!live.getAsBoolean())
                    return null;
                var adapter = (com.sbancuz.offscreen.api.HostUI) factory.call(screen);
                if (adapter == null)
                    return null;
                if (!live.getAsBoolean()) {
                    adapter.dispose();
                    throw new IllegalStateException("Scripts reloaded during adapter creation");
                }
                return new com.sbancuz.offscreen.api.ReloadHostUI(adapter, live);
            });
        }

        /**
         * Checks whether an opaque handle still owns a native window.
         *
         *
         * @param window opaque handle
         * @return native open status
         */
        private static boolean isOpen(Object window) {
            return com.sbancuz.offscreen.api.OffscreenAPI.isOpen((com.sbancuz.offscreen.window.Window) window);
        }

        /**
         * Opens a custom adapter and closes partial output if title/size setup fails.
         *
         *
         * @param screen fresh screen
         * @param adapter HostUI-producing closure
         * @param title desktop title
         * @param width positive logical width
         * @param height positive logical height
         * @return open native window
         */
        private static Object openAdapted(Closure<?> screen, Closure<?> adapter, String title, int width, int height) {
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Window dimensions must be positive");
            var window = com.sbancuz.offscreen.api.OffscreenAPI.open(() -> screen.call(),
                    value -> (com.sbancuz.offscreen.api.HostUI) adapter.call(value));
            try {
                if (!com.sbancuz.offscreen.api.OffscreenAPI.isOpen(window))
                    throw new IllegalStateException("Could not adapt script screen");
                window.setTitle(Objects.requireNonNull(title));
                window.resize(width, height);
                return window;
            } catch (RuntimeException | Error failure) {
                com.sbancuz.offscreen.api.OffscreenAPI.close(window);
                throw failure;
            }
        }

        /**
         * Adapts a fresh child through the normal registry.
         *
         *
         * @param window native handle
         * @param screen fresh child closure
         */
        private static void push(Object window, Closure<?> screen) {
            com.sbancuz.offscreen.api.OffscreenAPI.push((com.sbancuz.offscreen.window.Window) window,
                    () -> screen.call());
        }

        /**
         * Adapts and installs a replacement root without changing the old stack on adaptation failure.
         *
         *
         * @param window native handle
         * @param screen fresh root
         * @param adapter HostUI-producing closure
         */
        private static void replace(Object window, Closure<?> screen, Closure<?> adapter) {
            var ui = (com.sbancuz.offscreen.api.HostUI) adapter.call(screen.call());
            if (ui == null)
                throw new IllegalArgumentException("Replacement adapter returned null");
            ((com.sbancuz.offscreen.window.Window) window).setUI(ui);
        }

        /**
         * Pops the native stack without removing its root.
         *
         *
         * @param window native handle
         * @return true if a child was removed
         */
        private static boolean back(Object window) {
            return ((com.sbancuz.offscreen.window.Window) window).pop();
        }

        /**
         * Opens through the same shared helper as Java and Kotlin.
         *
         *
         * @param screen factory closure
         * @param title desktop title
         * @param width logical width
         * @param height logical height
         * @return actual window
         */
        private static Object open(Closure<?> screen, String title, int width, int height) {
            return com.sbancuz.offscreen.api.OffscreenButtons.open(screen::call, title, width, height);
        }

        /**
         * Releases the exact supplied native window.
         *
         *
         * @param window exact native window object
         */
        private static void close(Object window) {
            com.sbancuz.offscreen.api.OffscreenAPI.close((com.sbancuz.offscreen.window.Window) window);
        }

        /**
         * Builds a styled control with its owned click callback.
         *
         *
         * @param text visible label
         * @param action owned action
         * @return actual shared builder
         */
        private static Object button(String text, Runnable action) {
            return com.sbancuz.offscreen.api.OffscreenButtons.button(text).action(action);
        }

        /**
         * Appends an action through the shared helper while keeping the custom subclass.
         *
         *
         * @param button caller-owned button
         * @param action generation-guarded callback
         */
        private static void attach(Object button, Runnable action) {
            if (!(button instanceof net.minecraft.client.gui.GuiButton nativeButton))
                throw new IllegalArgumentException("Expected a GuiButton for popOut attachment");
            com.sbancuz.offscreen.api.OffscreenButtons.attach(nativeButton, action);
        }

        /**
         * Schedules native cleanup if reload happened on another thread; each resource failure is logged separately.
         *
         *
         * @param windows exact owned native objects
         * @param buttons weak attached-button references
         * @param registrations exact registrations to remove at unload
         */
        private static void cleanup(List<Object> windows, List<Attachment> buttons, List<AutoCloseable> registrations) {
            Runnable cleanup = () -> {
                for (AutoCloseable registration : registrations) {
                    try {
                        registration.close();
                    } catch (Throwable failure) {
                        com.sbancuz.offscreen.Offscreen.LOG.error("Cannot unregister script-owned adapter", failure);
                    }
                }
                for (var button : buttons) {
                    Object value = button.button.get();
                    if (value instanceof net.minecraft.client.gui.GuiButton nativeButton)
                        com.sbancuz.offscreen.api.OffscreenButtons.detach(nativeButton, button.action);
                }
                for (Object window : windows) {
                    try {
                        var nativeWindow = (com.sbancuz.offscreen.window.Window) window;
                        com.sbancuz.offscreen.api.OffscreenAPI.closeImmediately(nativeWindow);
                    } catch (Throwable failure) {
                        com.sbancuz.offscreen.Offscreen.LOG.error("Cannot close script-owned window", failure);
                    }
                }
            };
            var mc = net.minecraft.client.Minecraft.getMinecraft();
            if (mc.isCallingFromMinecraftThread())
                cleanup.run();
            else
                mc.addScheduledTask(cleanup);
        }
    }
}
