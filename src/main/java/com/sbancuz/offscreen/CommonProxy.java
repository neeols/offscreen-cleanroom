package com.sbancuz.offscreen;

import com.sbancuz.offscreen.config.Configs;

import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;

/**
 * Startup hooks that can run in both client and dedicated-server processes. Native windows and GUI adapters belong in
 * {@link ClientProxy}.
 */
public class CommonProxy {
    /** Creates the common lifecycle handler without initializing any client rendering state. */
    public CommonProxy() {}

    /**
     * Loads annotated Forge configuration before feature gates are evaluated.
     *
     * @param event Forge pre-initialization event; configuration uses the mod ID
     */
    public void preInit(FMLPreInitializationEvent event) {
        Configs.registerAll();
        if (net.minecraftforge.fml.common.Loader.isModLoaded("crafttweaker"))
            com.sbancuz.offscreen.compat.crafttweaker.ZenScriptIntegration.register();
    }

    /**
     * Reserved common initialization hook. Addons register their own synchronized screen factories.
     *
     * @param event Forge initialization event
     */
    public void init(FMLInitializationEvent event) {}

    /**
     * Reserved post-initialization hook; currently no common-side work is needed.
     *
     * @param event Forge post-initialization event
     */
    public void postInit(FMLPostInitializationEvent event) {}

    /**
     * Reserved server-start hook; no commands or native windows are registered here.
     *
     * @param event Forge server-starting event
     */
    public void serverStarting(FMLServerStartingEvent event) {}
}
