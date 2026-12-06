package com.sbancuz.offscreen.mixins.late;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import mezz.jei.gui.overlay.IIngredientGridSource;
import mezz.jei.ingredients.IngredientFilter;

/** Exposes live HEI filter listeners so a scope can isolate window-specific notifications. */
@Mixin(value = IngredientFilter.class, remap = false)
public interface HeiFilterAccessor {
    /**
     * Exposes the callback list isolated by a window's listener lease.
     *
     * @return mutable grid-change listeners; preserve and restore the original entries
     */
    @Accessor("listeners")
    List<IIngredientGridSource.Listener> getListeners();

    /**
     * Exposes callbacks that refresh collapsed ingredient groups.
     *
     * @return mutable callbacks for collapsed-group state changes
     */
    @Accessor("collapsedStateListeners")
    List<Runnable> getCollapsedStateListeners();
}
