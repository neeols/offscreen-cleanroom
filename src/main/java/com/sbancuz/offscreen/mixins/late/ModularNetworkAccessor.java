package com.sbancuz.offscreen.mixins.late;

import com.cleanroommc.modularui.network.ModularNetworkSide;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Exposes ModularUI's channel cleanup for cancelled or superseded offscreen arrivals. */
@Mixin(value = ModularNetworkSide.class, remap = false)
public interface ModularNetworkAccessor {
    /**
     * Invokes the existing network-side cleanup rather than inventing a second owner.
     *
     * @param networkId channel to deactivate
     * @param dispose whether ModularUI should also dispose that channel's resources
     */
    @Invoker("deactivate")
    void offscreen$deactivate(int networkId, boolean dispose);
}
