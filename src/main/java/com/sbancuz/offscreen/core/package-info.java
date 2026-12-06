/**
 * Client event-loop coordination and window/session ownership registries.
 *
 * <p>
 * The driver renders at the end of render ticks, updates at the end of client ticks, and releases hosted state when
 * leaving a world. Registries tolerate removal during traversal, but their concurrent storage does not make native
 * window or GUI calls safe from network/background threads.
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen.core;
