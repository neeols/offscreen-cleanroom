package com.sbancuz.offscreen.scaladsl

import com.sbancuz.offscreen.api.widgets.WidgetSpec

/** Describes text fields, sliders and other controls before a screen opens.
  * The same declaration can create independent controls in several screens. Declaring it here does not
  * open a window or load Minecraft client classes, so definitions can be prepared in common mod code.
  */
object WidgetDeclarations:
  /** Builds an immutable declaration without allocating a live screen.
    * @param kind widget category
    * @param id stable screen-local identifier
    * @param x left edge relative to the containing panel
    * @param y top edge
    * @param width positive width
    * @param height positive height
    * @param configure typed defaults, validation and callbacks
    * @return detached reusable declaration
    */
  def widget(kind: WidgetSpec.Kind, id: String, x: Int, y: Int, width: Int, height: Int)
            (configure: WidgetSpec.Builder => Unit): WidgetSpec =
    val builder = WidgetSpec.widget(kind, id, x, y, width, height)
    configure(builder)
    builder.build()
