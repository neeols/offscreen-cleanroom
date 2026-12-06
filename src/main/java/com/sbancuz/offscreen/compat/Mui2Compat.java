package com.sbancuz.offscreen.compat;

import com.cleanroommc.modularui.screen.ModularScreen;
import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.api.UIRegistry;
import com.sbancuz.offscreen.integration.mui2.Mui2UI;
import com.sbancuz.offscreen.integration.mui2.SyncedMui2UI;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * ModularUI integration boundary, retaining the upstream MUI2 naming for compatibility. Load this helper only after
 * {@link ModCompat#MODULAR_UI2} confirms presence. Client registration uses GUI classes and belongs on the physical
 * client.
 */
public final class Mui2Compat {

    /** Static integration boundary; no helper instances are required. */
    private Mui2Compat() {}

    /**
     * Registers a client adapter for ModularScreen and optionally adds HEI wrapping. A server-bound screen without a
     * session is still adapted but emits a warning: callers should use the synchronized factory to establish proper
     * ownership.
     */
    @SideOnly(Side.CLIENT)
    public static void registerClient() {
        UIRegistry.register(ModularScreen.class, screen -> {
            final ModularScreen ms = (ModularScreen) screen;
            final HostUI base;
            if (SyncedMui2UI.isServerBound(ms)) {
                Offscreen.LOG.warn(
                        "[Offscreen] server-bound screen hosted without a session; use the factory open overload");
                base = new SyncedMui2UI(ms);
            } else {
                base = new Mui2UI(ms);
            }
            if (ModCompat.NEI.isLoaded()) {
                return NeiCompat.wrapIfNeeded(base);
            }
            return base;
        });
    }

}
