package com.sbancuz.offscreen.api;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

/**
 * Tells Offscreen how to draw and handle input for each screen type. Register a function that creates a {@link HostUI}
 * for your screen; {@link HostUIFactory} is the API name for that function.
 * <p>
 * Resolution walks the screen's class hierarchy from concrete → root, returning the first registered match (nearest
 * superclass). Interfaces are not searched. If several registrations name the same type, the earliest wins, even if its
 * factory returns null.
 *
 * <p>
 * Register and query on the client thread. This mutable list is not synchronized. Registrations retain their classes
 * and factories until removed.
 */
public final class UIRegistry {

    /**
     * Insertion-ordered rules; insertion order breaks ties for an exact class.
     */
    private static final List<Registration<?>> registrations = new ArrayList<>();

    /**
     * Only static registration and lookup operations are needed.
     */
    private UIRegistry() {}

    /**
     * Appends an adapter registration without replacing earlier registrations.
     *
     *
     * @param <T> screen class accepted by the registration
     * @param <H> adapter type returned by the factory
     * @param screenType non-null concrete class or superclass to match
     * @param factory non-null factory accepting instances of screenType
     */
    public static <T, H extends HostUI> void register(Class<T> screenType, HostUIFactory<H> factory) {
        registrations.add(new Registration<>(screenType, factory));
    }

    /**
     * Registers one screen-to-adapter rule and returns a handle for removing that rule. Closing the handle leaves other
     * registrations alone, even if the same class and function were registered twice. It does not close existing
     * windows.
     *
     * @param screenType concrete class or superclass
     * @param factory fresh adapter factory
     * @param <T> screen class
     * @param <H> adapter type
     * @return handle to close on the client thread when this rule is no longer needed; repeated closure is harmless
     */
    public static <T, H extends HostUI> AutoCloseable scoped(Class<T> screenType, HostUIFactory<H> factory) {
        Registration<T> registration = new Registration<>(java.util.Objects.requireNonNull(screenType),
                java.util.Objects.requireNonNull(factory));
        registrations.add(registration);
        return () -> registrations.removeIf(value -> value == registration);
    }

    /**
     * Builds an adapter without opening a native window.
     *
     * <p>
     * Exact class matches beat superclass matches regardless of insertion order. Object is not considered during
     * superclass traversal. Once a matching rule is found, its result is final: null does not trigger another factory.
     * Factory exceptions propagate; created adapters are not cached here.
     *
     *
     * @param screen screen instance, or null to return null immediately
     * @return selected factory's result, or null when no registration matches
     */
    public static @Nullable HostUI resolve(Object screen) {
        if (screen == null)
            return null;
        final Class<?> screenClass = screen.getClass();

        for (Registration<?> reg : registrations) {
            if (reg.screenType == screenClass) {
                return reg.factory.create(screen);
            }
        }

        for (Class<?> c = screenClass.getSuperclass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Registration<?> reg : registrations) {
                if (reg.screenType == c) {
                    return reg.factory.create(screen);
                }
            }
        }

        return null;
    }

    /**
     * Checks for an exact registration; inherited matches do not count.
     *
     *
     * @param screenType class to find
     * @return true if at least one rule names that class
     */
    public static boolean isRegistered(Class<?> screenType) {
        for (Registration<?> reg : registrations) {
            if (reg.screenType == screenType)
                return true;
        }
        return false;
    }

    /**
     * Removes all rules for an exact class without disposing existing adapters.
     *
     *
     * @param screenType class whose factories should no longer be selected
     * @return true if any rule was removed
     */
    public static boolean unregister(Class<?> screenType) {
        return registrations.removeIf(r -> r.screenType == screenType);
    }

    /**
     * Removes all rules, including the built-in vanilla and integration adapters. Intended for controlled setup. Addons
     * should normally unregister only their own types. Existing windows are neither closed nor re-adapted.
     */
    public static void clear() {
        registrations.clear();
    }

    /**
     * One matching rule and its adapter constructor.
     *
     *
     * @param <T> registered screen type
     * @param screenType class identity used in lookup
     * @param factory constructor invoked only after a match
     */
    private record Registration<T>(Class<T> screenType, HostUIFactory<?> factory) {
    }
}
