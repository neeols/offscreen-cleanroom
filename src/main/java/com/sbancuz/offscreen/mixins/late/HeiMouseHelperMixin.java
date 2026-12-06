package com.sbancuz.offscreen.mixins.late;

import com.sbancuz.offscreen.window.input.MouseShadow;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import mezz.jei.input.MouseHelper;

/**
 * Supplies HEI with the active hosted mouse position instead of the main window's global pointer. Outside a mouse
 * shadow, HEI's original implementation runs normally.
 */
@Mixin(value = MouseHelper.class, remap = false)
public class HeiMouseHelperMixin {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public HeiMouseHelperMixin() {}

    /**
     * Prevents a detached GUI initialization from rewriting HEI's global mouse setup.
     *
     * @param event completed screen initialization
     * @param ci cancellation handle, used only inside an active HEI scope
     */
    @Inject(method = "onGuiInit", at = @At("HEAD"), cancellable = true)
    private static void offscreen$init(net.minecraftforge.client.event.GuiScreenEvent.InitGuiEvent.Post event,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (com.sbancuz.offscreen.integration.nei.NeiScope.active() != null)
            ci.cancel();
    }

    /**
     * Overrides horizontal mouse lookup only while a hosted shadow is active.
     *
     * @param ci return handle receiving the hosted horizontal position in GUI units
     */
    @Inject(method = "getX", at = @At("HEAD"), cancellable = true)
    private static void offscreen$x(CallbackInfoReturnable<Integer> ci) {
        if (MouseShadow.isActive())
            ci.setReturnValue(MouseShadow.getX());
    }

    /**
     * Overrides vertical mouse lookup only while a hosted shadow is active.
     *
     * @param ci return handle receiving the hosted top-down vertical GUI position
     */
    @Inject(method = "getY", at = @At("HEAD"), cancellable = true)
    private static void offscreen$y(CallbackInfoReturnable<Integer> ci) {
        if (MouseShadow.isActive())
            ci.setReturnValue(MouseShadow.getY());
    }
}
