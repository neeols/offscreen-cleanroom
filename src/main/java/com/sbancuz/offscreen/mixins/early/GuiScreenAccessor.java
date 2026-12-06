package com.sbancuz.offscreen.mixins.early;

import java.io.IOException;

import net.minecraft.client.gui.GuiScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Invokes protected vanilla input callbacks without draining Minecraft's input queue. Call on the client thread inside
 * the hosted screen's scope; coordinates are GUI units.
 */
@Mixin(GuiScreen.class)
public interface GuiScreenAccessor {

    /**
     * Delivers a button press to the screen.
     *
     * @param mouseX horizontal GUI position
     * @param mouseY vertical GUI position, measured down from the top
     * @param mouseButton zero-based vanilla button index
     * @throws IOException if the screen's callback reports an I/O failure
     */
    @Invoker("mouseClicked")
    void invokeMouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException;

    /**
     * Delivers a button release; the historical method name is retained for compatibility.
     *
     * @param mouseX horizontal GUI position
     * @param mouseY vertical GUI position
     * @param mouseButton released zero-based button index
     */
    @Invoker("mouseReleased")
    void invokeMouseMovedOrUp(int mouseX, int mouseY, int mouseButton);

    /**
     * Delivers a drag while a button remains down.
     *
     * @param mouseX current horizontal GUI position
     * @param mouseY current vertical GUI position
     * @param button held zero-based button index
     * @param elapsed milliseconds since the press began
     */
    @Invoker("mouseClickMove")
    void invokeMouseClickMove(int mouseX, int mouseY, int button, long elapsed);

    /**
     * Delivers one vanilla keyboard callback, which accepts one UTF-16 character.
     *
     * @param typedChar character, or zero for a key without text
     * @param keyCode legacy LWJGL key code, or zero for text-only delivery
     * @throws IOException if the screen's callback reports an I/O failure
     */
    @Invoker("keyTyped")
    void invokeKeyTyped(char typedChar, int keyCode) throws IOException;
}
