package com.sbancuz.offscreen.mixins.late;

import com.cleanroommc.modularui.screen.PanelManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Gives the hosted adapter access to ModularUI's own panel-screen close procedure. */
@Mixin(value = PanelManager.class, remap = false)
public interface PanelManagerAccessor {

    /** Closes the manager's screen on the client thread; the caller owns lifecycle ordering. */
    @Invoker("closeScreen")
    void offscreen$closeScreen();
}
