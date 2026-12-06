package com.sbancuz.offscreen.compat;

import net.minecraftforge.fml.common.Loader;

/**
 * Single place for optional-mod presence checks. Results are cached after the first lookup so mod initialization never
 * pays for repeated {@link Loader#isModLoaded} calls and never hardcodes class names.
 */
public enum ModCompat {

    /** ModularUI integration; the legacy enum name is retained for API compatibility. */
    MODULAR_UI2("modularui"),
    /** HEI integration using its jei mod ID; legacy NEI naming remains in the port's API. */
    NEI("jei"),
    /** Retained upstream presence flag; it does not enable a Hodgepodge integration in this port. */
    HODGEPODGE("hodgepodge");

    /** Actual Forge mod identifier, which can differ from this historical enum name. */
    private final String modId;
    /** Lazy presence result; null until queried after mod discovery. */
    private volatile Boolean loaded;

    /**
     * Creates one optional dependency gate.
     *
     * @param modId Forge identifier to query
     */
    ModCompat(final String modId) {
        this.modId = modId;
    }

    /**
     * Returns the actual Forge identifier used for discovery.
     *
     * @return mod ID string
     */
    public String modId() {
        return modId;
    }

    /**
     * Lazily checks presence and caches it for the process lifetime. Call only after Forge has discovered mods; an
     * early false result is not retried.
     *
     * @return whether Forge reports the optional mod as loaded
     */
    public boolean isLoaded() {
        Boolean cached = loaded;
        if (cached == null) {
            cached = Loader.isModLoaded(modId);
            loaded = cached;
        }
        return cached;
    }
}
