package com.sbancuz.offscreen.scope;

import java.util.function.Supplier;

import com.sbancuz.offscreen.Offscreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * Temporarily makes a detached GUI appear to be Minecraft's current screen.
 *
 * <p>
 * Existing GUI code often reads the global currentScreen field instead of a screen passed as an argument. This scope
 * gives that code the hosted screen for one action, then puts the main screen back. Use only on the client thread and
 * do not enter this same instance twice without restoring it.
 */
public final class ScreenScope implements Scope {

    /** Resolves the hosted screen at entry time rather than freezing it at construction. */
    private final Supplier<GuiScreen> wrapperScreenSupplier;
    /** Main or outer-scope screen to restore; null can mean normal in-world play. */
    private GuiScreen savedScreen;
    /** Whether the game had captured in-world focus before the action. */
    private boolean savedFocus;

    /**
     * Creates a scope without changing the current Minecraft screen.
     *
     * @param wrapperScreenSupplier non-null supplier called for each entry
     */
    public ScreenScope(final Supplier<GuiScreen> wrapperScreenSupplier) {
        this.wrapperScreenSupplier = wrapperScreenSupplier;
    }

    /** Saves the current screen/focus and installs the supplied hosted screen. */
    @Override
    public void enter() {
        final Minecraft mc = Minecraft.getMinecraft();
        savedFocus = mc.inGameHasFocus;
        savedScreen = mc.currentScreen;
        mc.currentScreen = wrapperScreenSupplier.get();
    }

    /**
     * Restores the saved screen and reacquires gameplay focus if the hosted action lost it during ordinary in-world
     * play. Focus-restoration errors are logged. This does not force focus when a main-menu GUI was previously open.
     */
    @Override
    public void restore() {
        final Minecraft mc = Minecraft.getMinecraft();
        mc.currentScreen = savedScreen;
        savedScreen = null;
        // Only recover a focus state that existed before we borrowed currentScreen.
        if (savedFocus && mc.currentScreen == null && !mc.inGameHasFocus) {
            try {
                mc.setIngameFocus();
            } catch (final Throwable t) {
                Offscreen.LOG.warn("[Offscreen] setIngameFocus restoration failed", t);
            }
        }
    }
}
