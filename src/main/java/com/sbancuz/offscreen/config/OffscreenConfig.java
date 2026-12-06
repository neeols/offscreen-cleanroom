package com.sbancuz.offscreen.config;

import com.sbancuz.offscreen.Offscreen;

import net.minecraftforge.common.config.Config;

/**
 * Forge-backed frame-rate preferences for native offscreen windows. By default, focused windows redraw more often than
 * background windows. These limits affect presentation, not Minecraft's server tick rate.
 */
@Config(modid = Offscreen.MODID, category = "general")
@Config.LangKey("offscreen.config.category.general")
public class OffscreenConfig {
    /** Creates a configuration holder; Forge-managed preferences remain static fields. */
    public OffscreenConfig() {}

    /** Focused presentation cap; default 60, 0 for unlimited, otherwise 1–2,147,483,647 FPS. */
    @Config.LangKey("offscreen.config.general.focused_fps")
    @Config.Comment({"FPS limit when the offscreen window is focused: 0 for unlimited, otherwise 1 to 2147483647.",
            "Actual FPS depends on Minecraft's render loop and hardware."})
    @Config.RangeInt(min = 0, max = Integer.MAX_VALUE)
    public static int focusedFps = 60;

    /** Background presentation cap; default 10, 0 for unlimited, otherwise 1–2,147,483,647 FPS. */
    @Config.LangKey("offscreen.config.general.unfocused_fps")
    @Config.Comment({"FPS limit when the offscreen window is not focused: 0 for unlimited, otherwise 1 to 2147483647.",
            "Actual FPS depends on Minecraft's render loop and hardware."})
    @Config.RangeInt(min = 0, max = Integer.MAX_VALUE)
    public static int unfocusedFps = 10;
}
