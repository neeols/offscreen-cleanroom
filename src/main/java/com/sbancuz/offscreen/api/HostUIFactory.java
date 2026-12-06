package com.sbancuz.offscreen.api;

/**
 * Creates the connection between a supplied screen and a desktop window's drawing and input handling.
 *
 * <p>
 * Return a fresh {@link HostUI} for each screen that is opened. This constructor function is called an adapter factory.
 * Register it for your screen type in {@link UIRegistry}, or supply it to an explicit opening call. The window disposes
 * the returned adapter after successful installation.
 *
 * @param <H> the HostUI type this factory produces
 */
@FunctionalInterface
public interface HostUIFactory<H extends HostUI> {

    /**
     * Connects a screen to the drawing, input, resizing, and cleanup needed by a desktop window. Creation runs
     * immediately on the caller's client thread.
     *
     * <p>
     * Registry calls supply an instance of the registered class or a subclass. Explicit calls must uphold that type
     * contract themselves. Returning null supplies no adapter; registry lookup stops without trying another
     * registration. Exceptions propagate to the caller.
     *
     * @param screen non-null screen to adapt
     * @return adapter to be owned by the window, or null to decline
     */
    H create(Object screen);
}
