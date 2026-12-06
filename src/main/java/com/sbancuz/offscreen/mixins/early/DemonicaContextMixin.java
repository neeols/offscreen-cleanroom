package com.sbancuz.offscreen.mixins.early;

import com.sbancuz.offscreen.compat.DemonicaContexts;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes Demonica issue real GL calls while a secondary context is current. Its main-context cache cannot describe a
 * different context's state. This optional target is selected by the mixin plugin only when the target class is
 * available.
 */
@Pseudo
@Mixin(targets = "com.gtnewhorizons.angelica.glsm.GLStateManager", remap = false)
public abstract class DemonicaContextMixin {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public DemonicaContextMixin() {}

    /**
     * Leaves the original cache policy intact in the primary context.
     *
     * @param cir hook result; set to false only during tagged secondary-context work
     */
    @Inject(method = "isCachingEnabled()Z", at = @At("HEAD"), cancellable = true)
    private static void offscreen$contextCache(CallbackInfoReturnable<Boolean> cir) {
        if (DemonicaContexts.isSecondaryCurrent())
            cir.setReturnValue(false);
    }
}
