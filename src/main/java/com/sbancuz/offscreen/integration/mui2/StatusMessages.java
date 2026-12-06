package com.sbancuz.offscreen.integration.mui2;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import com.sbancuz.offscreen.Offscreen;

import net.minecraft.client.resources.I18n;

/** Localized feedback with packaged English defaults when the active language table lacks a key. */
final class StatusMessages {
    /** Defaults come from the same resource translators maintain, rather than a second text catalog. */
    private static final Properties ENGLISH = loadEnglish();

    /** Utility class; no instances or mutable translation registration. */
    private StatusMessages() {}

    /**
     * Reads immutable-at-runtime defaults through this mod's own class loader.
     *
     * @return packaged messages, or an empty map if the resource cannot be read
     */
    private static Properties loadEnglish() {
        Properties messages = new Properties();
        try (var stream = StatusMessages.class.getResourceAsStream("/assets/offscreencleanroom/lang/en_us.lang")) {
            if (stream != null)
                try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    messages.load(reader);
                }
        } catch (Exception failure) {
            Offscreen.LOG.error("[Offscreen] could not load status message defaults", failure);
        }
        return messages;
    }

    /**
     * Prefers the active language and falls back to the bundled English message.
     *
     * @param key translation key
     * @return localized message, or packaged English default
     */
    static String text(String key) {
        return I18n.hasKey(key) ? I18n.format(key) : ENGLISH.getProperty(key, key);
    }
}
