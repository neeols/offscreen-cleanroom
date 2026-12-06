package com.sbancuz.offscreen.mixins.late;

import com.cleanroommc.modularui.api.UIFactory;
import com.cleanroommc.modularui.factory.GuiManager;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.sbancuz.offscreen.integration.mui2.MuiSyncedSession;

import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.network.PacketBuffer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Diverts factory-requested screens into offscreen windows using the captured request identity.
 */
@Mixin(value = GuiManager.class, remap = false)
public abstract class GuiManagerOffscreenMixin {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public GuiManagerOffscreenMixin() {}

    /**
     * Records the factory and request token before ModularUI constructs the reply screen. This runs in ModularUI's
     * client handling flow, not an arbitrary network thread.
     *
     * @param windowId vanilla container ID supplied by ModularUI
     * @param networkId ModularUI synchronization channel ID
     * @param factory factory named in the server reply
     * @param data serialized factory data inspected by the session router
     * @param player receiving client player
     * @param ci injection callback; this hook does not cancel construction
     */
    @Inject(method = "openFromClient(IILcom/cleanroommc/modularui/api/UIFactory;"
            + "Lnet/minecraft/network/PacketBuffer;Lnet/minecraft/client/entity/EntityPlayerSP;)V", at = @At("HEAD"), remap = false)
    private static void offscreen$captureArrival(final int windowId, final int networkId, final UIFactory factory,
            final PacketBuffer data, final EntityPlayerSP player, final CallbackInfo ci) {
        MuiSyncedSession.onArriving(factory, networkId, data);
    }

    /**
     * Routes a matching arrival into its detached window, otherwise keeps normal display.
     *
     * @param screen newly constructed server-backed screen
     * @param original ModularUI's normal main-window display operation
     * @return true for a handled arrival, otherwise the original display result
     */
    @WrapOperation(method = "openFromClient(IILcom/cleanroommc/modularui/api/UIFactory;"
            + "Lnet/minecraft/network/PacketBuffer;Lnet/minecraft/client/entity/EntityPlayerSP;)V", at = @At(value = "INVOKE", target = "Lcom/cleanroommc/modularui/api/MCHelper;displayScreen(Lnet/minecraft/client/gui/GuiScreen;)Z"), remap = false)
    private static boolean offscreen$divertArrival(final GuiScreen screen, final Operation<Boolean> original) {
        if (MuiSyncedSession.tryDivert(screen))
            return true;
        return original.call(screen);
    }

    /**
     * Always clears borrowed arrival identity, including when the addon builder throws.
     *
     * @param windowId vanilla container identity
     * @param networkId ModularUI binding identity
     * @param factory responding factory
     * @param data serialized request context
     * @param player receiving player
     * @param original framework construction operation
     */
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "openFromClient(IILcom/cleanroommc/modularui/api/UIFactory;Lnet/minecraft/network/PacketBuffer;Lnet/minecraft/client/entity/EntityPlayerSP;)V", remap = false)
    private static void offscreen$guardConstruction(int windowId, int networkId, UIFactory factory, PacketBuffer data,
            EntityPlayerSP player, Operation<Void> original) {
        try {
            original.call(windowId, networkId, factory, data, player);
        } catch (RuntimeException | Error failure) {
            if (!MuiSyncedSession.failArrival(failure))
                throw failure;
        } finally {
            MuiSyncedSession.clearArrival();
        }
    }

}
