/**
 * Adapts ordinary Minecraft screens using protected-method mixin accessors.
 *
 * <p>
 * Drawing and input execute while Minecraft temporarily sees the hosted screen as current. Layout uses scaled GUI units
 * and standard screen initialization. This adapter does not provide arbitrary server-container synchronization; use an
 * explicit synchronized integration for server-owned inventory interactions.
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen.integration.vanilla;
