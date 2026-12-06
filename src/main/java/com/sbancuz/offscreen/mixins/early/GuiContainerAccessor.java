package com.sbancuz.offscreen.mixins.early;

import net.minecraft.client.gui.inventory.GuiContainer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Accesses a container screen's protected layout in scaled GUI units. Mixin supplies the implementations at runtime;
 * these methods do not allocate or relayout a screen.
 */
@Mixin(GuiContainer.class)
public interface GuiContainerAccessor {

    /**
     * Reads the container panel's horizontal layout extent.
     *
     * @return inventory panel width, not the native window width
     */
    @Accessor("xSize")
    int getXSize();

    /**
     * Reads the container panel's vertical layout extent.
     *
     * @return inventory panel height in GUI units
     */
    @Accessor("ySize")
    int getYSize();

    /**
     * Reads the horizontal origin used by container widgets.
     *
     * @return panel's left edge relative to the screen
     */
    @Accessor("guiLeft")
    int getGuiLeft();

    /**
     * Moves the container panel's horizontal layout origin.
     *
     * @param l replacement left edge in GUI units
     */
    @Accessor("guiLeft")
    void setGuiLeft(final int l);

    /**
     * Reads the vertical origin used by container widgets.
     *
     * @return panel's top edge relative to the screen
     */
    @Accessor("guiTop")
    int getGuiTop();

    /**
     * Moves the container panel's vertical layout origin.
     *
     * @param t replacement top edge in GUI units
     */
    @Accessor("guiTop")
    void setGuiTop(final int t);
}
