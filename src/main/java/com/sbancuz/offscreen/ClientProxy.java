package com.sbancuz.offscreen;

import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.api.UIRegistry;
import com.sbancuz.offscreen.compat.ModCompat;
import com.sbancuz.offscreen.compat.Mui2Compat;
import com.sbancuz.offscreen.compat.NeiCompat;
import com.sbancuz.offscreen.core.Driver;
import com.sbancuz.offscreen.integration.vanilla.VanillaUI;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

/**
 * Client-only registration of the window driver and screen adapters. Forge selects this class through the sided proxy;
 * dedicated servers use the common proxy and do not initialize the native input watcher or GUI adapters.
 */
public class ClientProxy extends CommonProxy {
    /** Creates the physical-client proxy that Forge injects during mod loading. */
    public ClientProxy() {}

    /**
     * Registers vanilla screen support and adapters for the optional integrations that are installed.
     *
     * @param event client initialization event
     */
    @Override
    public void init(final FMLInitializationEvent event) {
        super.init(event);

        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(Driver.INSTANCE);

        UIRegistry.register(GuiScreen.class, screen -> {
            final HostUI base = new VanillaUI((GuiScreen) screen);
            // HEI gets its own wrapper rather than adding HEI dependencies to vanilla rendering.
            if (ModCompat.NEI.isLoaded()) {
                return NeiCompat.wrapIfNeeded(base);
            }
            return base;
        });

        if (ModCompat.MODULAR_UI2.isLoaded()) {
            Mui2Compat.registerClient();
        }

    }
}
