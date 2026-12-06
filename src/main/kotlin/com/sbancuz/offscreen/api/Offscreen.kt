@file:JvmName("KotlinOffscreen")

package com.sbancuz.offscreen.api

import com.sbancuz.offscreen.window.Window
import net.minecraft.client.gui.GuiButton

/**
 * Configures a shared button with a Kotlin receiver block, without creating a native window.
 *
 * All Java builder methods remain available inside [configure], including custom painters, images and dynamic labels.
 * Example: `offscreenButton("Open") { opens(::MyScreen); tooltip("Open a window") }.build(1, x, y, 100, 20)`.
 * Call on Minecraft's client thread. Kotlin callers supply their normal Kotlin runtime, such as Forgelin Continuous;
 * ordinary Java clients do not need Kotlin installed solely to use OffscreenCleanroom.
 *
 * @param text initial label, including empty text for an image-only button
 * @param configure optional synchronous builder configuration
 * @return live shared builder for vanilla, ModularUI or custom-framework use
 */
fun offscreenButton(text: String, configure: OffscreenButtons.Builder.() -> Unit = {}): OffscreenButtons.Builder =
    OffscreenButtons.button(text).apply(configure)

/**
 * Appends a pop-out action to this existing custom button while preserving its subclass and appearance.
 *
 * The supplier creates a fresh local screen on each accepted click, not during this call. The extra action runs
 * after the containing GUI's normal action. Calling again replaces this helper's previous attachment. Add the
 * returned button to the GUI normally. Server-backed containers require their synchronized factory instead.
 *
 * @receiver existing vanilla GuiButton or subclass
 * @param screen fresh supported local screen supplier
 * @return this exact button, with its concrete Kotlin type preserved
 */
fun <B : GuiButton> B.popOut(screen: () -> Any): B = OffscreenButtons.popOut(this, screen)

/**
 * Creates a reusable callback for a button supplied by any GUI framework.
 *
 * Running it opens one fresh supported screen on the client thread. The framework retains all drawing and input
 * behavior. Keep desktop-window ownership with the screen/addon if it needs programmatic closure.
 *
 * @param screen supported local screen supplier
 * @return callback suitable for Java Runnable-based click APIs
 */
fun popOutAction(screen: () -> Any): Runnable = OffscreenButtons.popOut(screen)

/**
 * Creates a Kotlin function for callbacks that do not expect a Java Runnable.
 * The screen stays lazy and is created afresh on each client-thread invocation.
 * @param screen fresh supported screen supplier
 * @return repeatable action; native setup failures propagate normally
 */
fun popOutFunction(screen: () -> Any): () -> Unit {
    val action = popOutAction(screen)
    return { action.run() }
}

/**
 * Opens and sizes a local desktop window through the shared helper, cleaning partial output if setup fails.
 *
 * Call after client initialization with Minecraft's primary GL context available. This is synchronous and must not
 * run on a worker or dedicated-server thread. Closing the returned window releases its hosted UI; it does not close
 * the main game. Kotlin's `apply` can configure the returned window further through the complete Java API.
 *
 * @param title native desktop title
 * @param width positive logical window width, default 1280
 * @param height positive logical window height, default 800
 * @param screen supplier of a fresh supported local screen
 * @return actual open window owned by the caller
 * @throws IllegalArgumentException if a dimension is not positive
 * @throws IllegalStateException if screen adaptation or native-window setup fails
 */
fun openWindow(title: String, width: Int = 1280, height: Int = 800, screen: () -> Any): Window =
    OffscreenButtons.open(screen, title, width, height)

/**
 * Opens any supported screen with a caller-supplied adapter, bypassing registry lookup.
 * Keep the returned window on the client thread. All adapter callbacks and cleanup remain with the Java host.
 * @param factory adapter factory, receiving the fresh screen object
 * @param screen fresh screen supplier, invoked once
 * @return open window, or null if either supplier or adapter returns null
 */
fun <H : HostUI> openWindow(factory: HostUIFactory<H>, screen: () -> Any?): Window? =
    OffscreenAPI.open(screen, factory)

/**
 * Pushes a fresh child screen while retaining this window's current screen as its parent.
 * Supply local screens; synchronized containers still use their registered server factory.
 * @receiver destination client window
 * @param screen child supplier, invoked immediately once
 * @return this window for further Java API configuration
 */
fun Window.pushScreen(screen: () -> Any): Window = apply { OffscreenAPI.push(this, screen) }

/**
 * Replaces this window's stack with an explicitly adapted fresh root.
 * The window owns adapter disposal after successful installation.
 * @receiver destination client window
 * @param factory factory for the replacement screen
 * @param screen fresh root supplier
 * @return this window
 */
fun <H : HostUI> Window.replaceScreen(factory: HostUIFactory<H>, screen: () -> Any): Window = apply {
    val adapter = factory.create(screen()) ?: error("Replacement adapter returned null")
    setUI(adapter)
}

/**
 * Installs a client-thread background callback, drawn after clear and before the hosted GUI projection.
 * Set up the projection your drawing needs; an opaque hosted screen may cover it.
 * @receiver destination client window
 * @param draw callback, or null to remove it
 * @return this window
 */
fun Window.background(draw: (() -> Unit)?): Window = apply { setBackground(draw?.let { Runnable(it) }) }

/**
 * Creates a typed, client-only adapter covering layout, drawing, all input hooks, scopes and cleanup.
 * @param screen fresh backing GUI; never reuse an adapter after it is disposed
 * @param configure shared callback builder receiver
 * @return host-owned adapter; no window has been allocated yet
 */
fun hostUI(screen: net.minecraft.client.gui.GuiScreen, configure: HostUIBuilder.() -> Unit): HostUI =
    HostUIBuilder.forScreen(screen).apply(configure).build()

/**
 * Opens shared widgets on the client thread, with independent values, focus, input and scroll positions.
 * @param title desktop title
 * @param width logical desktop width
 * @param height logical desktop height
 * @param controls reusable immutable declarations
 * @return caller-owned native window
 */
fun openWidgets(title: String, width: Int, height: Int, vararg controls: com.sbancuz.offscreen.api.widgets.WidgetSpec): Window =
    com.sbancuz.offscreen.api.widgets.WidgetScreen.open(title,width,height,controls.toList())
