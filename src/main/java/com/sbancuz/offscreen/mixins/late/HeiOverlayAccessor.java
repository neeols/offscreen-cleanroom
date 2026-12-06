package com.sbancuz.offscreen.mixins.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import mezz.jei.gui.overlay.IngredientListOverlay;
import mezz.jei.input.GuiTextFieldFilter;

/** Exposes an overlay's search widget for scoped text delivery and isolation checks. */
@Mixin(value = IngredientListOverlay.class, remap = false)
public interface HeiOverlayAccessor {
    /**
     * Exposes the search widget belonging to this overlay.
     *
     * @return this overlay's live search field, not the main window's field
     */
    @Accessor("searchField")
    GuiTextFieldFilter getSearchField();
}
