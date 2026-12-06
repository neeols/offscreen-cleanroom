package com.sbancuz.offscreen.scaladsl

import com.sbancuz.offscreen.api.{OffscreenButtons, OffscreenAPI, HostUI, HostUIFactory}
import com.sbancuz.offscreen.window.Window
import net.minecraft.client.gui.GuiButton

/** Compact Scala 3 syntax for the complete shared Offscreen button and window APIs.
  *
  * Import `com.sbancuz.offscreen.scaladsl.Offscreen.*`. Keep your GUI's own appearance and input code and add just
  * `popOut(existingButton)(new MyScreen)`, or build a new vanilla-looking button with
  * `popOut("Open")(new MyScreen).build(42, x, y, 100, 20)`. A screen expression is evaluated freshly on each click,
  * not while declaring the button. Java builder methods still provide images, tooltips, per-state skins and custom
  * painters. Native Scalar for Scala 3 supplies the optional runtime; Java-only consumers do not load this object.
  *
  * Window and GUI operations must run on Minecraft's main client thread after initialization. Supply local screens;
  * a server-backed container must use its synchronized factory. Ordinary GUI layout still belongs to your screen.
  */
object Offscreen:

  /** Starts a shared vanilla-looking builder; later customization remains optional.
    * @param text visible label, including empty text for image-only controls
    * @return the complete Java builder, with no native window allocated
    */
  def button(text: String): OffscreenButtons.Builder = OffscreenButtons.button(text)

  /** Starts a builder with a label evaluated at each draw.
    * @param text live non-null label function
    * @return the complete shared builder
    */
  def button(text: () => String): OffscreenButtons.Builder = OffscreenButtons.button(() => text())

  /** Appends a fresh-screen pop-out action to any existing GuiButton subclass without restyling it.
    *
    * The containing GUI's normal action remains intact. Calling again replaces this helper's earlier attachment.
    * To remove only the added behavior, call `OffscreenButtons.detach(control)`.
    *
    * @param control existing native or fully custom button
    * @param screen fresh supported screen expression evaluated only on accepted activation
    * @tparam B concrete button type, preserved in the result
    * @return the exact supplied control
    */
  def popOut[B <: GuiButton](control: B)(screen: => AnyRef): B = OffscreenButtons.popOut(control, () => screen)

  /** Builds a vanilla-looking shared button whose action opens a fresh local screen.
    * @param text visible label
    * @param screen fresh supported screen expression, evaluated per click
    * @return the shared builder for normal layout, styling or ModularUI adaptation
    */
  def popOut(text: String)(screen: => AnyRef): OffscreenButtons.Builder = button(text).opens(() => screen)

  /** Makes only the pop-out callback for a completely custom GUI framework or button implementation.
    * @param screen supported screen expression, evaluated on each callback invocation
    * @return client-thread Runnable; it does not take over drawing or input
    */
  def popOutAction(screen: => AnyRef): Runnable = OffscreenButtons.popOut(() => screen)

  /** Creates a native Scala callback without opening or evaluating a screen yet.
    * @param screen fresh screen expression, evaluated once per invocation
    * @return repeatable client-thread action; native errors propagate to its caller
    * @note Keep popOutAction when a Java Runnable is required. This helper shares its exact behavior.
    */
  def popOutFunction(screen: => AnyRef): () => Unit =
    val action = popOutAction(screen)
    () => action.run()

  /** Opens a sized local window using the same cleanup-on-failure helper as Java and Kotlin.
    *
    * The caller owns the returned window and can close it with `OffscreenAPI.close(window)`. Closing it releases its
    * hosted screens without closing Minecraft. This method is synchronous; never call it from a worker thread.
    *
    * @param title native desktop title
    * @param width positive logical width, default 1280
    * @param height positive logical height, default 800
    * @param screen fresh supported local screen expression, evaluated once during this call
    * @return actual open window
    * @throws java.lang.IllegalArgumentException if dimensions are invalid
    * @throws java.lang.IllegalStateException if adaptation or native window setup fails
    */
  def open(title: String, width: Int = 1280, height: Int = 800)(screen: => AnyRef): Window =
    OffscreenButtons.open(() => screen, title, width, height)

  /** Creates a button with fully caller-controlled painting and the same shared action/layout facilities.
    *
    * A painter receives geometry, interaction state, configured font and label. It can call `background()` or
    * `content()` to reuse default layers. The helper restores native attributes, matrices and Minecraft's GL cache
    * on success or failure; painters must not replace the framebuffer or GL context.
    *
    * @param text initial label
    * @param paint full visual callback, invoked only during native GUI drawing
    * @return configurable shared builder
    */
  def custom(text: String)(paint: OffscreenButtons.Draw => Unit): OffscreenButtons.Builder =
    button(text).paint(draw => paint(draw))

  /** Fluent receiver syntax over the complete shared Java builder. */
  extension (builder: OffscreenButtons.Builder)
    /** Applies several layout-independent style choices and returns the same live builder.
      * @param configure synchronous configuration callback
      * @return this exact builder
      */
    def styled(configure: OffscreenButtons.Builder => Unit): OffscreenButtons.Builder =
      configure(builder)
      builder

    /** Connects a Scala action expression, evaluated once per accepted activation.
      * @param action client-thread action expression
      * @return this exact builder
      */
    def onClick(action: => Unit): OffscreenButtons.Builder = builder.action(() => action)

  /** Opens a fresh screen through an explicit adapter, including entirely custom GUI frameworks.
    * @param factory adapter factory; null adapter results leave no native window
    * @param screen fresh screen expression, evaluated once
    * @tparam H adapter type
    * @return native window or null when no screen/adapter was produced
    */
  def adapted[H <: HostUI](factory: HostUIFactory[H])(screen: => AnyRef): Window =
    OffscreenAPI.open(() => screen, factory)

  /** Opens through the same explicit adapter and represents an absent screen/adapter with None.
    * @param factory caller-owned adapter factory
    * @param screen fresh expression, evaluated once on the client thread
    * @tparam H adapter type
    * @return caller-owned native window, or None; native errors still propagate
    * @note Does not catch setup failures or close a successful window automatically.
    */
  def adaptedOption[H <: HostUI](factory: HostUIFactory[H])(screen: => AnyRef): Option[Window] =
    Option(adapted(factory)(screen))

  /** Screen-stack and background syntax over the complete native window object. */
  extension (window: Window)
    /** Pushes one fresh child and retains its parent.
      * @param screen supported local screen expression, evaluated once now
      * @return the same window
      */
    def pushScreen(screen: => AnyRef): Window =
      OffscreenAPI.push(window, () => screen)
      window

    /** Replaces the stack with a caller-adapted root; ownership transfers to the window.
      * @param factory factory for the new screen
      * @param screen fresh root expression
      * @tparam H adapter type
      * @return the same window
      */
    def replaceScreen[H <: HostUI](factory: HostUIFactory[H])(screen: => AnyRef): Window =
      val adapter = factory.create(screen)
      if adapter == null then throw new IllegalArgumentException("Replacement adapter returned null")
      window.setUI(adapter)
      window

    /** Installs drawing behind the GUI, before its normal projection is installed.
      * @param draw client-thread drawing expression; arrange its projection explicitly
      * @return the same window
      */
    def background(draw: => Unit): Window =
      window.setBackground(() => draw)
      window

  /** Builds a typed client-only adapter over the shared host callbacks.
    * @param screen fresh backing GUI
    * @param configure all drawing, input, layout, scope and disposal hooks
    * @return fresh adapter, without allocating a native window
    */
  def hostUI(screen: net.minecraft.client.gui.GuiScreen)(configure: com.sbancuz.offscreen.api.HostUIBuilder => Unit): HostUI =
    val builder = com.sbancuz.offscreen.api.HostUIBuilder.forScreen(screen)
    configure(builder)
    builder.build()

  /** Builds an immutable widget prototype shared with Java and every scripting facade.
    * @param kind control category
    * @param id screen-local stable identity
    * @param x relative left edge
    * @param y relative top edge
    * @param width positive width
    * @param height positive height
    * @param configure values, binding, validation and callbacks
    * @return reusable declaration
    */
  def widget(kind: com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind, id: String, x: Int, y: Int, width: Int, height: Int)
            (configure: com.sbancuz.offscreen.api.widgets.WidgetSpec.Builder => Unit): com.sbancuz.offscreen.api.widgets.WidgetSpec =
    WidgetDeclarations.widget(kind,id,x,y,width,height)(configure)

  /** Opens controls with fresh per-window state on the client thread.
    * @param title desktop title
    * @param width logical width
    * @param height logical height
    * @param controls reusable widget declarations
    * @return caller-owned native window
    */
  def openWidgets(title: String, width: Int, height: Int)(controls: com.sbancuz.offscreen.api.widgets.WidgetSpec*): Window =
    import scala.jdk.CollectionConverters.*
    com.sbancuz.offscreen.api.widgets.WidgetScreen.open(title,width,height,controls.asJava)
