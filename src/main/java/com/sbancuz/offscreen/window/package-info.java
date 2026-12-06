/**
 * Native desktop windows, hosted screen navigation, and two-context presentation.
 *
 * <p>
 * To open a local screen from an addon, start with {@link com.sbancuz.offscreen.api.OffscreenAPI}. Keep the returned
 * {@link com.sbancuz.offscreen.window.Window} reference for later title, size, navigation, and close operations.
 *
 * <p>
 * Minecraft's primary graphics context draws each GUI into a shared texture. The owning desktop window's context
 * attaches that texture to its own framebuffer and presents it after a GPU synchronization fence. Every context switch
 * must also select the matching LWJGL capabilities and optional shader-context tag. Lifecycle work stays on the client
 * thread and releases resources in their owning contexts before those contexts are destroyed.
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen.window;
