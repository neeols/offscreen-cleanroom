package com.sbancuz.offscreen.mixins.late;

import java.util.List;
import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import mezz.jei.api.gui.IAdvancedGuiHandler;
import mezz.jei.api.gui.IGhostIngredientHandler;
import mezz.jei.api.gui.IGlobalGuiHandler;
import mezz.jei.api.gui.IGuiScreenHandler;
import mezz.jei.api.gui.ISlotIngredientProvider;
import mezz.jei.gui.GuiScreenHelper;

/**
 * Exposes HEI's integration registrations so detached helpers can use the same mod integrations. Returned collections
 * are live, not defensive copies; the scope copies their entries into its helper during initialization on the client
 * thread.
 */
@Mixin(value = GuiScreenHelper.class, remap = false)
public interface HeiGuiScreenHelperAccessor {
    /**
     * Exposes integrations that are not restricted to a screen class.
     *
     * @return registrations applying to every GUI
     */
    @Accessor("globalGuiHandlers")
    List<IGlobalGuiHandler> getGlobalGuiHandlers();

    /**
     * Exposes advanced integration callbacks for copying into a detached helper.
     *
     * @return handlers for extra GUI areas and ingredients
     */
    @Accessor("advancedGuiHandlers")
    List<IAdvancedGuiHandler<?>> getAdvancedGuiHandlers();

    /**
     * Exposes ghost-drag registrations shared with detached helpers.
     *
     * @return screen-class mappings for dragging ghost ingredients into widgets
     */
    @Accessor("ghostIngredientHandlers")
    Map<Class, IGhostIngredientHandler> getGhostIngredientHandlers();

    /**
     * Exposes registrations that recognize ingredient slots.
     *
     * @return screen-class mappings for discovering ingredients in slots
     */
    @Accessor("slotIngredientProviders")
    Map<Class, ISlotIngredientProvider> getSlotIngredientProviders();

    /**
     * Exposes screen-specific layout registrations.
     *
     * @return screen-class mappings for HEI screen layout integration
     */
    @Accessor("guiScreenHandlers")
    Map<Class, IGuiScreenHandler> getGuiScreenHandlers();
}
