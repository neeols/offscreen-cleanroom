package com.sbancuz.offscreen.api.script;

import java.util.Locale;
import java.util.Objects;

/**
 * Shared media declarations for native languages and ZenScript. Native/GL/audio classes are reached only inside the
 * client bridge.
 */

public final class OffscreenMedia {
    /** Static factories only. */
    private OffscreenMedia() {}

    /**
     * Declares an addon/resource-pack source.
     *
     *
     * @param id namespaced resource identifier
     *
     * @return immutable source declaration
     */

    public static Source resource(String id) {
        return new Source("resource", id);
    }

    /**
     * Declares a local media file.
     *
     *
     * @param path local path
     *
     * @return immutable source declaration
     */

    public static Source file(String path) {
        return new Source("file", path);
    }

    /**
     * Declares an HTTP(S) source.
     *
     *
     * @param url source URL
     *
     * @return immutable source declaration
     */

    public static Source url(String url) {
        return new Source("url", url);
    }

    /**
     * Declares bounded output settings, using a 256 MiB encoded URL/resource limit.
     *
     *
     * @param width decoded width
     *
     * @param height decoded height
     *
     * @param fps video sample rate
     *
     * @param audio enable sound when present
     *
     * @param loop repeat at end
     *
     * @return immutable options
     */

    public static Options options(int width, int height, int fps, boolean audio, boolean loop) {
        return new Options(new com.sbancuz.offscreen.api.client.media.MediaOptions(width, height, fps, audio, loop,
                256L * 1024 * 1024));
    }

    /**
     * Starts asynchronous preparation owned by this exact window. Call play after retaining the handle.
     *
     *
     * @param window native owner
     *
     * @param source immutable encoded source
     *
     * @param kind image, video or audio
     *
     * @param ffmpegExecutable explicit installed FFmpeg path, or empty for built-in ImageIO/Java Sound decoding
     *
     * @param options bounded output options
     *
     * @return owned player facade
     */

    public static Player open(OffscreenWindows.Window window, Source source, String kind, String ffmpegExecutable,
            Options options) {
        OffscreenWindows.checkClient();
        return new Player(Client.open(window, Objects.requireNonNull(source), kind,
                Objects.requireNonNull(ffmpegExecutable), Objects.requireNonNull(options)));
    }
    /** Common encoded-source declaration; opening is deferred until client playback preparation. */

    public static final class Source {
        /** Immutable source category and identifier. */
        private final String type, value;
        /**
         * Retains a source without downloading or opening it.
         *
         *
         * @param type source category
         *
         * @param value source identifier
         */
        private Source(String type, String value) {
            this.type = type;
            this.value = Objects.requireNonNull(value);
        }
    }

    /** Immutable bounded decoding settings. */

    public static final class Options {
        /** Validated common output settings. */
        private final com.sbancuz.offscreen.api.client.media.MediaOptions value;
        /**
         * Retains already validated common output options.
         *
         *
         * @param value bounded options
         */
        private Options(com.sbancuz.offscreen.api.client.media.MediaOptions value) {
            this.value = value;
        }
    }

    /** Window-owned playback handle. All operations belong on the main client thread. */

    public static final class Player {
        /** Opaque client-owned media player. */
        private final Object value;
        /**
         * Retains the opaque client player.
         *
         *
         * @param value exact native player
         */
        private Player(Object value) {
            this.value = value;
        }

        /** Starts or resumes this player. */

        public void play() {
            Client.player(value).play();
        }

        /** Pauses this player's clock and audio output. */

        public void pause() {
            Client.player(value).pause();
        }

        /**
         * Replaces decoding with a fresh generation at the requested source time.
         *
         *
         * @param seconds finite nonnegative source time
         */

        public void seek(double seconds) {
            Client.player(value).seek(seconds);
        }

        /**
         * Sets this player's independent software volume.
         *
         *
         * @param value inclusive zero to one
         */

        public void volume(double value) {
            Client.player(this.value).volume(value);
        }

        /**
         * Mutes this player without affecting other sounds.
         *
         *
         * @param value mute
         */

        public void muted(boolean value) {
            Client.player(this.value).muted(value);
        }

        /** Advances end/loop handling, including audio-only players. */

        public void update() {
            Client.player(value).update();
        }

        /**
         * Draws a frame inside the existing screen/layer callback.
         *
         *
         * @param x GUI left
         *
         * @param y GUI top
         *
         * @param width output width
         *
         * @param height output height
         *
         * @param opacity alpha multiplier
         *
         * @return whether a frame was drawn
         */

        public boolean draw(double x, double y, double width, double height, double opacity) {
            if (!Double.isFinite(opacity) || opacity < 0 || opacity > 1)
                throw new IllegalArgumentException("Opacity must be between zero and one");
            return Client.player(value).draw(x, y, width, height, (float) opacity);
        }

        /**
         * Returns the lifecycle name.
         *
         * @return LOADING, READY, PLAYING, PAUSED, ENDED, FAILED or CLOSED
         */

        public String state() {
            return Client.player(value).status().state().name();
        }

        /**
         * Returns a retained fatal error or an empty string.
         *
         * @return diagnostic error
         */

        public String error() {
            var e = Client.player(value).status().failure();
            return e == null ? "" : e.toString();
        }

        /**
         * Returns an optional video-audio output failure.
         *
         * @return diagnostic error or empty string
         */

        public String audioError() {
            var e = Client.player(value).status().audioFailure();
            return e == null ? "" : e.toString();
        }

        /**
         * Returns the source position in seconds.
         *
         * @return source time
         */

        public double position() {
            return Client.player(value).status().seconds();
        }

        /**
         * Reads audio output progress, retained after this generation reaches EOF.
         *
         * @return consumed PCM sample frames
         */

        public long audioFramesPlayed() {
            return Client.player(value).audioFramesPlayed();
        }

        /** Releases this player's workers, native processes, audio and GPU storage once. */

        public void close() {
            Client.player(value).close();
        }
    }

    /** Client symbols are isolated from common script declarations. */
    private static final class Client {
        /** Utility class. */
        private Client() {}

        /**
         * Resolves an opaque client player after the side/thread check.
         *
         *
         * @param value opaque player
         *
         * @return player
         */
        private static com.sbancuz.offscreen.api.client.media.MediaPlayer player(Object value) {
            OffscreenWindows.checkClient();
            return (com.sbancuz.offscreen.api.client.media.MediaPlayer) value;
        }

        /**
         * Materializes source declarations and starts an owned player on the client.
         *
         *
         * @param window owner facade
         *
         * @param source source declaration
         *
         * @param kind category name
         *
         * @param binary configured executable or empty string
         *
         * @param options bounded options
         *
         * @return player
         */
        private static Object open(OffscreenWindows.Window window, Source source, String kind, String binary,
                Options options) {
            var input = switch (source.type) {
                case "file" ->
                    com.sbancuz.offscreen.api.client.media.MediaSource.file(java.nio.file.Path.of(source.value));
                case "resource" -> com.sbancuz.offscreen.api.client.media.MediaSource
                        .resource(new net.minecraft.util.ResourceLocation(source.value));
                case "url" -> com.sbancuz.offscreen.api.client.media.MediaSource.url(java.net.URI.create(source.value));
                default -> throw new IllegalArgumentException("Unknown media source type");
            };
            var category = com.sbancuz.offscreen.api.client.media.MediaSource.Kind
                    .valueOf(kind.toUpperCase(Locale.ROOT));
            var decoder = binary.isEmpty()
                    ? com.sbancuz.offscreen.api.client.media.MediaDecoders.builtin()
                    : com.sbancuz.offscreen.api.client.media.MediaDecoders.ffmpeg(java.nio.file.Path.of(binary));
            var nativeWindow = (com.sbancuz.offscreen.window.Window) window.animationHandle();
            return nativeWindow.ownVisual(
                    com.sbancuz.offscreen.api.client.media.MediaPlayer.open(input, category, options.value, decoder));
        }
    }
}
