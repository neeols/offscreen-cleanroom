package com.sbancuz.offscreen.api.client.media;

/**
 * Bounded decoding settings. These values describe the output, not a claim that every source has this resolution.
 *
 *
 * @param width decoded video/image canvas width
 *
 * @param height decoded canvas height
 *
 * @param fps video sampling rate
 *
 * @param audio enable an audio stream when available
 *
 * @param loop restart after the presentation reaches its end
 *
 * @param encodedByteLimit maximum resource/URL bytes to spool; local files are streamed directly
 */
public record MediaOptions(int width, int height, int fps, boolean audio, boolean loop, long encodedByteLimit) {
    /**
     * Rejects invalid settings before starting a worker or native process.
     *
     *
     * @param width output width, 1–4096
     *
     * @param height output height, 1–4096
     *
     * @param fps output frames per second, 1–120
     *
     * @param audio allow sound
     *
     * @param loop repeat on end
     *
     * @param encodedByteLimit positive encoded-source limit
     */
    public MediaOptions {
        if (width < 1 || height < 1 || width > 4096 || height > 4096 || fps < 1 || fps > 120 || encodedByteLimit < 1)
            throw new IllegalArgumentException("Invalid media dimensions, frame rate or source limit");
    }

    /**
     * Returns a 640×360, 30 FPS player with sound and no loop.
     *
     * @return bounded default settings
     */
    public static MediaOptions defaults() {
        return new MediaOptions(640, 360, 30, true, false, 256L * 1024 * 1024);
    }
}
