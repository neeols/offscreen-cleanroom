package com.sbancuz.offscreen.mixins.early;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.sbancuz.offscreen.window.HostedStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets the hosted stack, rather than vanilla navigation, own hosted-screen disposal. */
@Mixin(Minecraft.class)
public class MinecraftHostedScreenLifecycle {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public MinecraftHostedScreenLifecycle() {}

    /**
     * Avoids closing a parent screen merely because its hosted child is being shown.
     *
     * @param screen screen vanilla is about to notify
     * @return true to call the original close callback for an unmanaged screen
     */
    @WrapWithCondition(method = "displayGuiScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiScreen;onGuiClosed()V"))
    private boolean offscreen$closeUnmanagedScreen(GuiScreen screen) {
        return !HostedStack.managesScreen(screen);
    }
}
