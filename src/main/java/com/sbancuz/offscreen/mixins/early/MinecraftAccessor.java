package com.sbancuz.offscreen.mixins.early;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Timer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes Minecraft's existing client timer without creating a second game clock. */
@Mixin(Minecraft.class)
public interface MinecraftAccessor {

    /**
     * Exposes the game clock used for hosted frame interpolation.
     *
     * @return live client timer; read on the client thread
     */
    @Accessor("timer")
    Timer getTimer();
}
