package com.sbancuz.offscreen.integration.vanilla;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.mixins.early.GuiContainerAccessor;
import com.sbancuz.offscreen.mixins.early.GuiScreenAccessor;
import com.sbancuz.offscreen.scope.Scope;
import com.sbancuz.offscreen.scope.ScopePipeline;
import com.sbancuz.offscreen.scope.ScreenScope;
import com.sbancuz.offscreen.window.input.KeyEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;

/**
 * Adapts an ordinary Minecraft GuiScreen to hosted drawing and explicit input callbacks.
 *
 * <p>
 * The host initializes screen dimensions and enters a ScreenScope before use. Protected vanilla input methods are
 * reached through mixin accessors. This adapter does not create a server container or synchronize arbitrary inventory
 * screens.
 */
public class VanillaUI implements HostUI {

    /** Backing screen owned through this adapter's hosted entry. */
    private final GuiScreen screen;
    /** Reusable scope exposing this screen as Minecraft's currentScreen during actions. */
    private final Scope scope;

    /**
     * Retains a screen and builds its temporary current-screen scope.
     *
     * @param screen non-null local screen to host
     */
    public VanillaUI(GuiScreen screen) {
        this.screen = screen;
        this.scope = ScopePipeline.builder().always(new ScreenScope(this::getGuiScreen)).build();
    }

    /**
     * Returns the retained scope that exposes this screen as Minecraft's current screen.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public Scope scope() {
        return scope;
    }

    /**
     * Calls the backing screen's onGuiClosed callback.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void dispose() {
        screen.onGuiClosed();
    }

    /**
     * Calls updateScreen only when the backing GUI has a positive width.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void update() {
        if (screen.width <= 0)
            return;
        screen.updateScreen();
    }

    /**
     * Returns the original Minecraft screen retained by this adapter.
     */
    @Override
    public GuiScreen getGuiScreen() {
        return screen;
    }

    /**
     * Recenters vanilla container coordinates after the host initializes the screen's size.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onResize(final int width, final int height) {
        if (screen instanceof GuiContainer container) {
            final GuiContainerAccessor accessor = (GuiContainerAccessor) container;
            accessor.setGuiTop((height - accessor.getYSize()) / 2);
            accessor.setGuiLeft((width - accessor.getXSize()) / 2);
        }
    }

    /**
     * Calls drawScreen using GUI coordinates; the wall-clock argument is unused.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void draw(Minecraft mc, final int mouseX, final int mouseY, float partialTicks, long now) {
        screen.drawScreen(mouseX, mouseY, partialTicks);
    }

    /**
     * Calls vanilla's mouseClicked accessor and logs callback failures at trace level. If the accessor is unavailable,
     * the press is ignored.
     */
    @Override
    public void onMouseClicked(int mouseX, int mouseY, int button) {
        if (!(screen instanceof GuiScreenAccessor acc))
            return;
        try {
            acc.invokeMouseClicked(mouseX, mouseY, button);
        } catch (final Throwable t) {
            Offscreen.LOG.trace("[Offscreen] mouseClicked failed", t);
        }
    }

    /**
     * Calls vanilla's mouseReleased accessor; callback failures propagate. If the accessor is unavailable, the release
     * is ignored.
     */
    @Override
    public void onMouseReleased(int mouseX, int mouseY, int button) {
        if (!(screen instanceof GuiScreenAccessor acc))
            return;
        acc.invokeMouseMovedOrUp(mouseX, mouseY, button);
    }

    /**
     * Calls vanilla's mouseClickMove accessor. The GuiScreen accessor mixin must be applied.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onMouseDrag(int mouseX, int mouseY, int button, long heldMs) {
        ((GuiScreenAccessor) screen).invokeMouseClickMove(mouseX, mouseY, button, heldMs);
    }

    /**
     * Lets vanilla read the synthetic legacy mouse event supplied by InputRouter. Logs IOException failures without
     * terminating the hosted frame; unchecked failures propagate.
     */
    @Override
    public void onMouseScroll(int mouseX, int mouseY, int scroll) {
        try {
            screen.handleMouseInput();
        } catch (java.io.IOException failure) {
            Offscreen.LOG.warn("[Offscreen] mouse wheel handling failed", failure);
        }
    }

    /**
     * Feeds UTF-16 code units to vanilla's char-based input API with key code zero. Supplementary Unicode characters
     * arrive as a surrogate pair of callbacks.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onTextInput(String text) {
        for (int i = 0; i < text.length(); i++)
            onKeyTyped(text.charAt(i), 0);
    }

    /**
     * Calls vanilla's keyTyped accessor and logs callback failures at trace level. If the accessor is unavailable, the
     * event is ignored.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onKeyTyped(char typedChar, int keyCode) {
        if (!(screen instanceof GuiScreenAccessor acc))
            return;
        try {
            acc.invokeKeyTyped(typedChar, keyCode);
        } catch (final Throwable t) {
            Offscreen.LOG.trace("[Offscreen] keyTyped failed", t);
        }
    }

    /** {@inheritDoc} Keeps key-up delivery separate from the vanilla keyTyped down-event path. */
    @Override
    public void onKeyPressed(KeyEvent key) {
        if (key.pressed())
            onKeyTyped(key.character(), key.keyCode());
        else
            onKeyReleased(key.character(), key.keyCode());
    }
}
