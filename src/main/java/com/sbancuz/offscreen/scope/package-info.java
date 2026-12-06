/**
 * Temporary state borrowing for Minecraft and optional GUI frameworks.
 *
 * <p>
 * A scope saves shared state, substitutes the hosted window's state for one action, then restores the saved values.
 * Pipelines enter in order and restore in reverse order, including when an action fails. Scopes are client-thread-only;
 * the same instance must not be entered recursively unless it explicitly supports nested saved states. Drawing belongs
 * between entry and restoration, never after disposal.
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen.scope;
