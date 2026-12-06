package com.sbancuz.offscreen.mixins.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import mezz.jei.Internal;
import mezz.jei.gui.GuiEventHandler;
import mezz.jei.runtime.JeiRuntime;

/**
 * Accesses HEI's global client state for temporary scope substitution. Static stub bodies fail loudly unless Mixin has
 * transformed them. Call them only in a Mixin-transformed runtime.
 */
@Mixin(value = Internal.class, remap = false)
public interface HeiInternalAccessor {
    /**
     * Substitutes or restores the runtime seen by HEI static lookups.
     *
     * @param runtime window-local runtime on entry, saved outer runtime on restoration
     */
    @Accessor("runtime")
    static void setRuntime(JeiRuntime runtime) {
        throw new AssertionError();
    }

    /**
     * Reads the main handler without replacing its registration ownership.
     *
     * @return HEI's global event handler used as the source of shared registrations
     */
    @Accessor("guiEventHandler")
    static GuiEventHandler getGuiEventHandler() {
        throw new AssertionError();
    }
}
