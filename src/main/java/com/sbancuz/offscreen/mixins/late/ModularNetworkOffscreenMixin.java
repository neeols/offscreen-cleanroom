package com.sbancuz.offscreen.mixins.late;

import com.cleanroommc.modularui.network.ModularNetworkSide;
import com.sbancuz.offscreen.integration.mui2.MuiSyncedSession;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks server-requested container closures to prevent automatic reopening. */
@Mixin(value = ModularNetworkSide.class, remap = false)
public abstract class ModularNetworkOffscreenMixin {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public ModularNetworkOffscreenMixin() {}

    /**
     * Identifies which logical network side owns the target instance.
     *
     * @return whether this ModularUI network-side instance belongs to the client
     */
    @Shadow
    public abstract boolean isClient();

    /**
     * Marks a received close before normal cleanup can look like an accidental disconnect.
     *
     * @param networkId channel being closed
     * @param dispose ModularUI's resource-disposal flag
     * @param player player whose container is closing
     * @param sync true for a close being sent onward; false for the received/local path
     * @param ci callback handle; normal cleanup is never cancelled
     */
    @Inject(method = "closeContainer(IZLnet/minecraft/entity/player/EntityPlayer;Z)V", at = @At("HEAD"), remap = false)
    private void offscreen$onServerClose(final int networkId, final boolean dispose, final EntityPlayer player,
            final boolean sync, final CallbackInfo ci) {
        if (isClient() && !sync)
            MuiSyncedSession.markServerClosed(networkId);
    }

    /**
     * Prevents automatic reopening when the server closes every channel.
     *
     * @param player affected player
     * @param sync whether ModularUI is sending the close onward
     * @param ci callback handle; normal cleanup continues
     */
    @Inject(method = "closeAll(Lnet/minecraft/entity/player/EntityPlayer;Z)V", at = @At("HEAD"), remap = false)
    private void offscreen$onServerCloseAll(final EntityPlayer player, final boolean sync, final CallbackInfo ci) {
        if (isClient() && !sync)
            MuiSyncedSession.markAllServerClosed();
    }
}
