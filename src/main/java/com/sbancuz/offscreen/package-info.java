/**
 * OffscreenCleanroom mod initialization and sided startup.
 *
 * <p>
 * This port retains the upstream {@code com.sbancuz.offscreen} API namespace while using the mod ID
 * {@code offscreencleanroom}. Client-specific registration lives in the client proxy so dedicated-server startup does
 * not eagerly load Minecraft rendering classes or native windows.
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen;
