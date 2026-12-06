package com.sbancuz.offscreen;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Forge entry point forwarding lifecycle events to the appropriate physical side.
 *
 * <p>
 * The common/server proxy avoids loading client rendering classes. Forge injects a client proxy only in a client
 * process. Cleanroom is required; ModularUI and HEI appear as load-order hints, not mandatory dependencies.
 */
@Mod(modid = Offscreen.MODID, version = "0.1.1", name = "OffscreenCleanroom", acceptedMinecraftVersions = "[1.12.2]", dependencies = "required-after:cleanroom@[0.7.13-alpha,);after:crafttweaker;after:modularui;after:jei")
public class Offscreen {
    /** Creates the mod entry point; Forge supplies its proxy before lifecycle callbacks. */
    public Offscreen() {}

    /** Stable mod identifier used by Forge metadata, configuration, and logging. */
    public static final String MODID = "offscreencleanroom";
    /** Shared logger for lifecycle, rendering, and integration diagnostics. */
    public static final Logger LOG = LogManager.getLogger(MODID);

    /** Forge-injected startup implementation for the physical client or dedicated server. */
    @SidedProxy(clientSide = "com.sbancuz.offscreen.ClientProxy", serverSide = "com.sbancuz.offscreen.CommonProxy")
    public static CommonProxy proxy;

    /**
     * Delegates configuration/startup preparation to the sided proxy.
     *
     * @param event Forge pre-initialization event
     */
    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }

    /**
     * Delegates adapter and client-driver registration after mod discovery.
     *
     * @param event Forge initialization event
     */
    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    /**
     * Forwards the post-initialization hook, currently unused by the common proxy.
     *
     * @param event Forge post-initialization event
     */
    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }

    /**
     * Forwards server startup without introducing client-only dependencies here.
     *
     * @param event integrated or dedicated server startup event
     */
    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        proxy.serverStarting(event);
    }
}
