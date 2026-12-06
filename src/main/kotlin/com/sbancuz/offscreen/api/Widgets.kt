@file:JvmName("KotlinWidgetDeclarations")

package com.sbancuz.offscreen.api

/**
 * Authors one immutable shared widget declaration.
 * @param kind widget category
 * @param id stable screen-local identity
 * @param x left edge relative to the containing panel
 * @param y top edge
 * @param width positive width
 * @param height positive height
 * @param configure initial values, binding, validation, children and change callback
 * @return reusable declaration; each open gets independent input state
 */
fun widget(kind: com.sbancuz.offscreen.api.widgets.WidgetSpec.Kind, id: String, x: Int, y: Int,
           width: Int, height: Int, configure: com.sbancuz.offscreen.api.widgets.WidgetSpec.Builder.() -> Unit = {}): com.sbancuz.offscreen.api.widgets.WidgetSpec =
    com.sbancuz.offscreen.api.widgets.WidgetSpec.widget(kind,id,x,y,width,height).apply(configure).build()

