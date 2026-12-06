package com.sbancuz.offscreen.integration.mui2;

import com.cleanroommc.modularui.api.UpOrDown;
import com.cleanroommc.modularui.screen.ClientScreenHandler;
import com.cleanroommc.modularui.screen.GuiContainerWrapper;
import com.cleanroommc.modularui.screen.ModularContainer;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.mixins.late.GuiContextAccessor;
import com.sbancuz.offscreen.mixins.late.PanelManagerAccessor;
import com.sbancuz.offscreen.scope.MuiScope;
import com.sbancuz.offscreen.scope.Scope;
import com.sbancuz.offscreen.scope.ScopePipeline;
import com.sbancuz.offscreen.scope.ScreenScope;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * Adapts a ModularUI screen and its Minecraft wrapper to a desktop window.
 *
 * <p>
 * If no wrapper exists, construction makes a client-only ModularContainer and wrapper. A server-bound screen must
 * instead retain its existing wrapper and use a synchronized session. Minecraft and ModularUI global screen state are
 * both borrowed through scopes before drawing, ticking, or delivering widget input. The historical MUI2 name is
 * retained while this port targets ModularUI 3.
 */
public class Mui2UI implements HostUI {

    /** Framework screen whose panels and input context receive callbacks. */
    private final ModularScreen screen;
    /** Minecraft-facing GUI wrapper, reused or constructed for a local screen. */
    private final GuiScreen wrapper;
    /** Minecraft current-screen scope followed by ModularUI's global-state scope. */
    private final Scope scope;

    /**
     * Retains the framework screen and ensures it has a usable Minecraft wrapper.
     *
     * @param screen non-null ModularUI screen constructed on the client thread
     */
    public Mui2UI(ModularScreen screen) {
        this.screen = screen;
        if (screen.getScreenWrapper() != null) {
            this.wrapper = (GuiScreen) screen.getScreenWrapper();
        } else {
            ModularContainer container = new ModularContainer();
            container.constructClientOnly();
            this.wrapper = new GuiContainerWrapper(container, screen);
        }

        this.scope = ScopePipeline.builder().always(new ScreenScope(() -> this.wrapper))
                .always(new MuiScope(this.screen)).build();
    }

    /**
     * Lets synchronized subclasses access the retained framework screen.
     *
     * @return borrowed ModularUI screen
     */
    protected final ModularScreen screen() {
        return screen;
    }

    /**
     * Returns the retained scope that enters Minecraft's screen state before ModularUI's state.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public Scope scope() {
        return scope;
    }

    /**
     * Ticks the ModularUI context, then calls the screen's update hook.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void update() {
        screen.getContext().tick();
        screen.onUpdate();
    }

    /**
     * Closes an open ModularUI panel manager, then disposes it once closed. An already-disposed manager is ignored.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void dispose() {
        var panels = screen.getPanelManager();
        if (panels.isDisposed())
            return;
        if (panels.isOpen())
            ((PanelManagerAccessor) panels).offscreen$closeScreen();
        if (panels.isClosed())
            panels.dispose();
    }

    /**
     * Returns the Minecraft wrapper retained for this ModularUI screen.
     */
    @Override
    public GuiScreen getGuiScreen() {
        return wrapper;
    }

    /**
     * Clears the ModularUI widget context's focused component.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void clearComponentFocus() {
        screen.getContext().removeFocus();
    }

    /**
     * Draws through the ModularUI renderer, then runs the screen's per-frame update.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void draw(Minecraft mc, final int mouseX, final int mouseY, float partialTicks, long now) {
        ClientScreenHandler.drawScreen(screen, wrapper, mouseX, mouseY, partialTicks);
        screen.onFrameUpdate();
    }

    /**
     * Passes the initialized GUI dimensions to ModularUI for relayout.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onResize(final int width, final int height) {
        screen.onResize(width, height);
    }

    /**
     * Updates ModularUI's pointer coordinates, clamping negative values to zero, then resets its input bookkeeping.
     */
    @Override
    public void onHoverUpdate(int mouseX, int mouseY, float partialTicks) {
        int mx = Math.max(mouseX, 0);
        int my = Math.max(mouseY, 0);
        screen.getContext().updateState(mx, my, partialTicks);
        screen.getContext().reset();
    }

    /**
     * Sets the context's button and delivers the press unless ModularUI's pre-input hook consumes it.
     */
    @Override
    public void onMouseClicked(int mouseX, int mouseY, int button) {
        ((GuiContextAccessor) screen.getContext()).offscreen$setMouseButton(button);
        if (!screen.onMouseInputPre(button, true))
            screen.onMousePressed(button);
    }

    /**
     * Sets the context's button and delivers the release unless ModularUI's pre-input hook consumes it.
     */
    @Override
    public void onMouseReleased(int mouseX, int mouseY, int button) {
        ((GuiContextAccessor) screen.getContext()).offscreen$setMouseButton(button);
        if (!screen.onMouseInputPre(button, false))
            screen.onMouseRelease(button);
    }

    /**
     * Sets the context's drag button and calls ModularUI's drag handler. Pointer coordinates come from the preceding
     * hover update.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onMouseDrag(int mouseX, int mouseY, int button, long heldMs) {
        ((GuiContextAccessor) screen.getContext()).offscreen$setMouseButton(button);
        screen.onMouseDrag(button, heldMs);
    }

    /**
     * Sets a legacy 120-unit wheel notch in the context and delivers one ModularUI up/down step.
     */
    @Override
    public void onMouseScroll(int mouseX, int mouseY, int scroll) {
        ((GuiContextAccessor) screen.getContext()).offscreen$setMouseWheel(scroll * 120);
        screen.onMouseScroll(scroll > 0 ? UpOrDown.UP : UpOrDown.DOWN, 1);
    }

    /**
     * Offers key presses to ModularUI widgets before handling Escape or the inventory key. If widgets do not consume
     * either key, it cancels an active drag or closes the top framework panel.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onKeyTyped(char typedChar, int keyCode) {
        GuiContextAccessor context = (GuiContextAccessor) screen.getContext();
        context.offscreen$setKeyCode(keyCode);
        context.offscreen$setTypedChar(typedChar);
        if (screen.onKeyPressed(typedChar, keyCode))
            return;
        if (keyCode == org.lwjgl.input.Keyboard.KEY_ESCAPE
                || Minecraft.getMinecraft().gameSettings.keyBindInventory.isActiveAndMatches(keyCode)) {
            if (screen.getContext().hasDraggable())
                screen.getContext().dropDraggable(true);
            else
                screen.getPanelManager().closeTopPanel();
        }
    }

    /**
     * Sets the context's released key and character, then calls ModularUI's key-release handler.
     */
    @Override
    public void onKeyReleased(char typedChar, int keyCode) {
        GuiContextAccessor context = (GuiContextAccessor) screen.getContext();
        context.offscreen$setKeyCode(keyCode);
        context.offscreen$setTypedChar(typedChar);
        screen.onKeyRelease(typedChar, keyCode);
    }

    /**
     * Delivers UTF-16 code units through ModularUI's char-based input API with KEY_NONE.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    public void onTextInput(String text) {
        for (int index = 0; index < text.length(); index++) {
            onKeyTyped(text.charAt(index), org.lwjgl.input.Keyboard.KEY_NONE);
        }
    }
}
