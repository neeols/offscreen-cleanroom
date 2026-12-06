package com.sbancuz.offscreen.api.client.media;

import java.awt.image.BufferedImage;
import java.io.InputStream;

import javax.sound.sampled.AudioFormat;

/** Optional decoder contract. Implementations produce CPU frames and PCM audio; they never create OpenGL resources. */
@FunctionalInterface
public interface MediaDecoder {
    /**
     * Opens one decoding generation on a worker. Register partial resources in cancellation as soon as created.
     *
     *
     * @param source encoded input
     *
     * @param kind intended stream category
     *
     * @param options bounded output options
     *
     * @param startSeconds seek position in seconds
     *
     * @param cancellation exact generation's scope
     *
     * @return decoder session
     *
     * @throws Exception when opening fails
     */
    Session open(MediaSource source, MediaSource.Kind kind, MediaOptions options, double startSeconds,
            MediaCancellation cancellation) throws Exception;
    /**
     * One video frame and its source presentation time.
     *
     * @param image CPU image
     * @param seconds source timestamp
     */
    record Frame(BufferedImage image, double seconds) {
    }

    /** Active decoder. Video and audio may be consumed by separate workers. */
    interface Session extends AutoCloseable {
        /**
         * Returns whether this session has a video/still stream.
         *
         * @return video availability
         */
        boolean hasVideo();

        /**
         * Reads the next frame, blocking only the decoding worker.
         *
         *
         * @return next frame, or null at end
         *
         * @throws Exception on decoding failure
         */
        Frame nextFrame() throws Exception;

        /**
         * Returns PCM bytes, or null without audio.
         *
         * @return borrowed PCM stream
         */
        InputStream audio();

        /**
         * Returns the PCM stream format.
         *
         * @return signed little-endian 16-bit PCM format
         */
        AudioFormat audioFormat();

        /** Releases session-local resources; the outer cancellation scope also releases partial setup. */
        @Override
        void close();
    }
}
