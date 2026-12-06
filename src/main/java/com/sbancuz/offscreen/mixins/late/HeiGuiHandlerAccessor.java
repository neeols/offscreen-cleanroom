package com.sbancuz.offscreen.mixins.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import mezz.jei.gui.GuiEventHandler;
import mezz.jei.gui.GuiScreenHelper;

/** Gives each detached HEI handler access to its own GUI helper. */
@Mixin(value = GuiEventHandler.class, remap = false)
public interface HeiGuiHandlerAccessor {
    /**
     * Reads the helper from which detached handlers copy integrations.
     *
     * @return handler's existing helper, containing screen integration registrations
     */
    @Accessor("guiScreenHelper")
    GuiScreenHelper getGuiScreenHelper();
}
