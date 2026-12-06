/**
 * Public entry points for opening, adapting, and managing detached GUI windows.
 *
 * <p>
 * Start with {@link com.sbancuz.offscreen.api.OffscreenAPI} for local screens. Ordinary {@code GuiScreen} subclasses
 * use the built-in vanilla adapter. For custom adapter behavior, implement {@link com.sbancuz.offscreen.api.HostUI} and
 * register its factory through {@link com.sbancuz.offscreen.api.UIRegistry}.
 *
 * <p>
 * For ModularUI screens that update server state, use
 * {@link com.sbancuz.offscreen.integration.mui2.OffscreenSimpleFactory}. It manages the synchronized session for you.
 * {@link com.sbancuz.offscreen.api.Session} provides the lower-level lifecycle hooks for other server/framework
 * bindings.
 *
 * <p>
 * Window operations run on Minecraft's client thread after initialization. Unless annotated otherwise, parameters are
 * non-null. Explicit null-friendly helpers document their no-op or empty result. No helper silently schedules arbitrary
 * background-thread calls onto the client thread.
 *
 * @see <a href="doc-files/start.html">Your first window walkthrough</a>
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen.api;
