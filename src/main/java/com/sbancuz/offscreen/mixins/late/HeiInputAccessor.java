package com.sbancuz.offscreen.mixins.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import mezz.jei.input.InputHandler;

/** Calls HEI's key handler while the detached window's input and runtime are scoped. */
@Mixin(value = InputHandler.class, remap = false)
public interface HeiInputAccessor {
    /**
     * Offers a key to HEI before the underlying screen receives an unconsumed event.
     *
     * @param character typed UTF-16 character, or zero for a non-text key
     * @param keyCode legacy LWJGL key code
     * @return whether HEI consumed the event
     */
    @Invoker("handleKeyDown")
    boolean invokeHandleKeyDown(char character, int keyCode);
}
