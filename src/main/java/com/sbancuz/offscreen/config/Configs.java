package com.sbancuz.offscreen.config;

import com.sbancuz.offscreen.Offscreen;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;

/** Loads Forge's annotated configuration fields during mod initialization. */
public final class Configs {
    /** Static initialization helper; no instances are required. */
    private Configs() {}

    /** Synchronizes this mod's configuration file and annotated static defaults. */
    public static void registerAll() {
        ConfigManager.sync(Offscreen.MODID, Config.Type.INSTANCE);
    }
}
