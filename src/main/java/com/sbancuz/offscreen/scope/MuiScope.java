package com.sbancuz.offscreen.scope;

import com.cleanroommc.modularui.api.IMuiScreen;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.sbancuz.offscreen.mixins.late.ClientScreenHandlerAccessor;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Gives one detached ModularUI screen a temporary framework screen stack.
 *
 * <p>
 * ModularUI normally has one global current screen and navigation stack. A hosted action must see its own screen there,
 * without changing the main game's stack permanently. This scope saves the original entries, presents one hosted entry,
 * then restores the entries in place so the framework's list identity stays the same. Use only with ModularUI loaded,
 * on the client thread, and without reentering the same scope instance.
 */
public class MuiScope implements Scope {

    /** Hosted ModularUI screen installed during each scoped action. */
    private final ModularScreen screen;
    /** Previous framework current-screen pointer. */
    private ModularScreen savedCurrentScreen;
    /** Previous framework most-recent-wrapper pointer. */
    private IMuiScreen savedLastMui;
    /** Copy of the original stack entries, not a replacement for its global list. */
    private ObjectArrayList<IMuiScreen> savedMuiStack;

    /**
     * Retains the hosted screen without entering its framework context yet.
     *
     * @param screen non-null initialized ModularUI screen
     */
    public MuiScope(ModularScreen screen) {
        this.screen = screen;
    }

    /** Saves ModularUI's pointers and stack, then exposes only the hosted wrapper. */
    @Override
    public void enter() {
        savedCurrentScreen = ClientScreenHandlerAccessor.getCurrentScreenMui();
        savedLastMui = ClientScreenHandlerAccessor.getLastMui();
        // Copy the entries: saving only the global list reference would lose them on clear().
        savedMuiStack = new ObjectArrayList<>(ClientScreenHandlerAccessor.getMuiStack());

        ClientScreenHandlerAccessor.setCurrentScreenMui(screen);
        ClientScreenHandlerAccessor.setLastMui(screen.getScreenWrapper());
        final ObjectArrayList<IMuiScreen> stack = ClientScreenHandlerAccessor.getMuiStack();
        stack.clear();
        stack.add(screen.getScreenWrapper());
    }

    /** Restores the saved pointers and stack entries, then releases saved references. */
    @Override
    public void restore() {
        ClientScreenHandlerAccessor.setCurrentScreenMui(savedCurrentScreen);
        ClientScreenHandlerAccessor.setLastMui(savedLastMui);
        final ObjectArrayList<IMuiScreen> stack = ClientScreenHandlerAccessor.getMuiStack();
        stack.clear();
        stack.addAll(savedMuiStack);

        savedCurrentScreen = null;
        savedLastMui = null;
        savedMuiStack = null;
    }
}
