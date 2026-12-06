package com.sbancuz.offscreen.mixins.late;

import com.cleanroommc.modularui.screen.viewport.GuiContext;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Writes event-local input into a hosted ModularUI context on the client thread. */
@Mixin(value = GuiContext.class, remap = false)
public interface GuiContextAccessor {

    /**
     * Supplies the button identity before a hosted widget callback.
     *
     * @param button zero-based button index for the current callback
     */
    @Accessor("mouseButton")
    void offscreen$setMouseButton(int button);

    /**
     * Supplies the current wheel movement before widget dispatch.
     *
     * @param wheel signed wheel amount for the current callback
     */
    @Accessor("mouseWheel")
    void offscreen$setMouseWheel(int wheel);

    /**
     * Supplies the physical key identity expected by existing widgets.
     *
     * @param keyCode legacy LWJGL key code used by ModularUI widgets
     */
    @Accessor("keyCode")
    void offscreen$setKeyCode(int keyCode);

    /**
     * Supplies one text character for the current widget callback.
     *
     * @param character one UTF-16 character delivered to the widget
     */
    @Accessor("typedChar")
    void offscreen$setTypedChar(char character);
}
