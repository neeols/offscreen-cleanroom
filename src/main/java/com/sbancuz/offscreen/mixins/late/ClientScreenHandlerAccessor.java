package com.sbancuz.offscreen.mixins.late;

import com.cleanroommc.modularui.api.IMuiScreen;
import com.cleanroommc.modularui.screen.ClientScreenHandler;
import com.cleanroommc.modularui.screen.ModularScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Borrows ModularUI's global client navigation state for a hosted scope. Save these values before replacing them and
 * restore them on exit. Static bodies deliberately throw: Mixin replaces them at runtime, so invoking untransformed
 * code is an error.
 */
@Mixin(value = ClientScreenHandler.class, remap = false)
public interface ClientScreenHandlerAccessor {

    /**
     * Reads the ModularUI screen that a scope must save before substitution.
     *
     * @return current ModularUI screen, possibly null
     */
    @Accessor("currentScreen")
    static ModularScreen getCurrentScreenMui() {
        throw new AssertionError();
    }

    /**
     * Substitutes or restores ModularUI's current-screen reference.
     *
     * @param screen screen to expose during the scope, or saved value on exit
     */
    @Accessor("currentScreen")
    static void setCurrentScreenMui(final ModularScreen screen) {
        throw new AssertionError();
    }

    /**
     * Reads the navigation wrapper that must survive a hosted action.
     *
     * @return previous ModularUI wrapper used by its navigation logic
     */
    @Accessor("lastMui")
    static IMuiScreen getLastMui() {
        throw new AssertionError();
    }

    /**
     * Substitutes or restores the previous-screen navigation wrapper.
     *
     * @param mui replacement or restored previous-screen wrapper; may be null
     */
    @Accessor("lastMui")
    static void setLastMui(final IMuiScreen mui) {
        throw new AssertionError();
    }

    /**
     * Exposes the navigation stack for save-and-restore copying.
     *
     * @return live navigation list; copy its contents before scoped replacement
     */
    @Accessor("muiStack")
    static ObjectArrayList<IMuiScreen> getMuiStack() {
        throw new AssertionError();
    }
}
