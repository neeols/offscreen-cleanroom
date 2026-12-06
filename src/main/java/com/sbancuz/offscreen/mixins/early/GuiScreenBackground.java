package com.sbancuz.offscreen.mixins.early;

import com.sbancuz.offscreen.window.HostedScreen;

import net.minecraft.client.gui.GuiScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses vanilla's world-dimming backdrop for the screen currently hosted offscreen. */
@Mixin(GuiScreen.class)
public class GuiScreenBackground {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public GuiScreenBackground() {}

    /**
     * Cancels only when the active hosted render scope identifies this exact screen.
     *
     * @param ci cancellation handle for the background call
     */
    @Inject(method = "drawDefaultBackground", at = @At("HEAD"), cancellable = true)
    private void offscreen$suppressForeignDim(final CallbackInfo ci) {
        if (HostedScreen.isSuppressingBgFor((GuiScreen) (Object) this)) {
            ci.cancel();
        }
    }
}
