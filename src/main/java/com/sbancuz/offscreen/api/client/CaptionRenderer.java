package com.sbancuz.offscreen.api.client;

import java.util.Objects;
import java.util.function.ToIntFunction;

import net.minecraft.client.gui.FontRenderer;

/**
 * Generic custom-caption font bridge. No optional font mod is referenced by Offscreen. The title and all three control
 * labels use this renderer; formatted strings remain intact and are clipped geometrically, never truncated through a
 * formatting code or surrogate pair. Methods run on the client render thread. Implement close only for resources this
 * bridge owns.
 */
public interface CaptionRenderer extends AutoCloseable {
    /** Caption role, allowing different fonts or formatting rules for each element. */
    enum Role {
        /** Window title. */
        TITLE,
        /** Minimize label. */
        MINIMIZE,
        /** Maximize/fullscreen label. */
        MIDDLE,
        /** Close label. */
        CLOSE
    }
    /**
     * Measures complete formatted text without stripping provider-specific codes.
     *
     * @param role caption element
     * @param text complete, possibly formatted string
     * @return nonnegative width in GUI units
     */
    int width(Role role, String text);

    /**
     * Reads the current positive line height.
     *
     * @param role caption element
     * @return positive line height in GUI units
     */
    int height(Role role);

    /**
     * Draws a complete label. Control baseColor is automatically black/white for contrast. A formatting renderer may
     * intentionally override that base color; it then owns legibility.
     *
     * @param role caption element
     * @param text full formatted string
     * @param x left GUI coordinate
     * @param y top GUI coordinate
     * @param baseColor ARGB color including caption opacity
     */
    void draw(Role role, String text, int x, int y, int baseColor);

    /** Releases only owned resources; borrowed game/font-mod renderer instances must remain usable. */
    @Override
    default void close() {}

    /**
     * Returns a stateless bridge following Minecraft's current font renderer across resource reloads.
     *
     * @return a stateless bridge following Minecraft's current font renderer across resource reloads
     */
    static CaptionRenderer vanilla() {
        return DefaultHolder.VALUE;
    }
    /** Lazy client-only singleton; no optional font provider is initialized. */
    final class DefaultHolder {
        /** Dynamic delegation avoids retaining a replaced global Minecraft renderer. */
        private static final CaptionRenderer VALUE = new CaptionRenderer() {
            @Override
            public int width(Role role, String text) {
                return net.minecraft.client.Minecraft.getMinecraft().fontRenderer.getStringWidth(text);
            }

            @Override
            public int height(Role role) {
                return net.minecraft.client.Minecraft.getMinecraft().fontRenderer.FONT_HEIGHT;
            }

            @Override
            public void draw(Role role, String text, int x, int y, int color) {
                net.minecraft.client.Minecraft.getMinecraft().fontRenderer.drawString(text, x, y, color);
            }
        };
        /** Singleton holder only. */
        private DefaultHolder() {}
    }
    /**
     * Adapts any Minecraft FontRenderer subclass without taking ownership of that global renderer.
     *
     * @param renderer existing font renderer, including addon-provided subclasses
     * @return borrowed-font bridge
     */
    static CaptionRenderer from(FontRenderer renderer) {
        Objects.requireNonNull(renderer);
        return of(renderer::getStringWidth, () -> renderer.FONT_HEIGHT,
                (role, text, x, y, color) -> renderer.drawString(text, x, y, color));
    }

    /**
     * Adapts arbitrary formatted text APIs, not only FontRenderer subclasses.
     *
     * @param measure visible-width callback, accounting for formatting codes
     * @param lineHeight dynamic positive line-height supplier
     * @param draw text drawing callback receiving the semantic role and contrasting base color
     * @return generic borrowed-callback bridge
     */
    static CaptionRenderer of(ToIntFunction<String> measure, java.util.function.IntSupplier lineHeight, Draw draw) {
        Objects.requireNonNull(measure);
        Objects.requireNonNull(lineHeight);
        Objects.requireNonNull(draw);
        return new CaptionRenderer() {
            @Override
            public int width(Role role, String text) {
                return Math.max(0, measure.applyAsInt(text));
            }

            @Override
            public int height(Role role) {
                return Math.max(1, lineHeight.getAsInt());
            }

            @Override
            public void draw(Role role, String text, int x, int y, int baseColor) {
                draw.draw(role, text, x, y, baseColor);
            }
        };
    }
    /** Functional drawing adapter for any optional formatted-font API. */
    @FunctionalInterface
    interface Draw {
        /**
         * Draws complete text through the selected renderer.
         *
         * @param role caption element
         * @param text full string
         * @param x GUI x
         * @param y GUI y
         * @param color contrasting/default ARGB
         */
        void draw(Role role, String text, int x, int y, int color);
    }
}
