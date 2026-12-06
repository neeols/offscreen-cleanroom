package com.sbancuz.offscreen.mixins.early;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.sbancuz.offscreen.core.Driver;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.renderer.EntityRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps Minecraft's lost-focus pause from interrupting a focused detached window. */
@Mixin(EntityRenderer.class)
public class EntityRendererFocus {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public EntityRendererFocus() {}

    /**
     * Treats all Offscreen windows as part of the game's focus boundary.
     *
     * @param requested the player's existing pause-on-lost-focus setting
     * @return that setting only when no managed secondary window has focus
     */
    @ModifyExpressionValue(method = "updateCameraAndRender", at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;pauseOnLostFocus:Z"))
    private boolean offscreen$pauseWhenAllWindowsUnfocused(boolean requested) {
        return requested && Driver.INSTANCE.getWindows().stream().noneMatch(Window::isFocused);
    }
}
