package com.sbancuz.offscreen.compat;

import java.util.function.Supplier;

import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.integration.nei.NeiScope;
import com.sbancuz.offscreen.integration.nei.NeiWrapperUI;
import com.sbancuz.offscreen.scope.Scope;

import net.minecraft.client.gui.inventory.GuiContainer;

import mezz.jei.gui.recipes.RecipesGui;

/**
 * HEI adapter boundary with the upstream NEI class name retained for compatibility. Callers should gate loading this
 * helper on HEI presence because its implementation references HEI classes. Supported containers and recipe screens
 * receive a wrapper; ordinary screens keep their original adapter.
 */
public final class NeiCompat {
    /** Static integration entry points only. */
    private NeiCompat() {}

    /**
     * Adds HEI drawing/input support to eligible screen adapters. This checks screen type, not existing wrapper
     * identity; avoid wrapping twice.
     *
     * @param base non-null adapter to inspect
     * @return new wrapper for a supported HEI screen, otherwise the original adapter
     */
    public static HostUI wrapIfNeeded(HostUI base) {
        if (!ModCompat.NEI.isLoaded())
            return base;
        if (base.getGuiScreen() instanceof GuiContainer || base.getGuiScreen() instanceof RecipesGui)
            return new NeiWrapperUI(base);
        return base;
    }

    /**
     * Creates window-local HEI state. Requires HEI to be loaded. The supplier is retained for API compatibility but is
     * not evaluated by this implementation.
     *
     * @param containerSupplier current-container supplier retained for compatibility
     * @return scope owning this window's isolated HEI overlay/input state
     */
    public static Scope windowScope(Supplier<GuiContainer> containerSupplier) {
        return new NeiScope(containerSupplier);
    }
}
