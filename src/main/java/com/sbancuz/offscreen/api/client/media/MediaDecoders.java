package com.sbancuz.offscreen.api.client.media;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;
import javax.sound.sampled.*;

/** Built-in Java decoders and an optional external FFmpeg bridge. No executable or codec library is bundled. */
public final class MediaDecoders {
    /** Static factories only. */
    private MediaDecoders() {}

    /**
     * Uses installed ImageIO readers for still images and Java Sound providers for audio. Video requires another
     * decoder.
     *
     *
     * @return stateless built-in decoder
     */
    public static MediaDecoder builtin() {
        return (source, kind, options, start, cancellation) -> {
            if (kind == MediaSource.Kind.VIDEO)
                throw new IOException("Video requires a configured decoder, such as MediaDecoders.ffmpeg(path)");
            if (kind == MediaSource.Kind.AUDIO) {
                AudioInputStream encoded = cancellation
                        .own(AudioSystem.getAudioInputStream(new BufferedInputStream(source.open(cancellation))));
                AudioFormat original = encoded.getFormat();
                AudioFormat pcm = new AudioFormat(original.getSampleRate(), 16, original.getChannels(), true, false);
                AudioInputStream decoded = cancellation.own(AudioSystem.getAudioInputStream(pcm, encoded));
                return session(null, decoded, pcm);
            }
            BufferedImage image;
            try (ImageInputStream stream = ImageIO.createImageInputStream(source.open(cancellation))) {
                if (stream == null)
                    throw new IOException("No image stream provider accepted the source");
                Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext())
                    throw new IOException("No installed ImageIO reader accepts this image; use another decoder");
                ImageReader reader = readers.next();
                try {
                    reader.setInput(stream, true, true);
                    if ((long) reader.getWidth(0) * reader.getHeight(0) > 64L * 1024 * 1024)
                        throw new IOException("Decoded source image exceeds the 64 megapixel limit");
                    image = fit(reader.read(0), options.width(), options.height());
                } finally {
                    reader.dispose();
                }
            }
            return session(new MediaDecoder.Frame(image, start), null, null);
        };
    }

    /**
     * Letterboxes an image into bounded output storage, retaining alpha.
     *
     *
     * @param image decoded source
     *
     * @param width target width
     *
     * @param height target height
     *
     * @return independent CPU canvas
     */
    private static BufferedImage fit(BufferedImage image, int width, int height) {
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        double ratio = Math.min(width / (double) image.getWidth(), height / (double) image.getHeight());
        int w = Math.max(1, (int) Math.round(image.getWidth() * ratio)),
                h = Math.max(1, (int) Math.round(image.getHeight() * ratio));
        Graphics2D g = result.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, (width - w) / 2, (height - h) / 2, w, h, null);
        } finally {
            g.dispose();
        }
        return result;
    }

    /**
     * Wraps one still frame or a Java Sound stream. Resource ownership stays with the outer cancellation scope.
     *
     *
     * @param frame optional still frame
     *
     * @param audio optional PCM stream
     *
     * @param format optional PCM format
     *
     * @return session
     */
    private static MediaDecoder.Session session(MediaDecoder.Frame frame, InputStream audio, AudioFormat format) {
        return new MediaDecoder.Session() {
            private boolean delivered;
            public boolean hasVideo() {
                return frame != null;
            }

            public MediaDecoder.Frame nextFrame() {
                if (delivered)
                    return null;
                delivered = true;
                return frame;
            }

            public InputStream audio() {
                return audio;
            }

            public AudioFormat audioFormat() {
                return format;
            }

            public void close() {}
        };
    }

    /**
     * Uses the explicitly configured executable. Supported containers/codecs are those enabled in that FFmpeg build.
     * Arguments are passed directly to ProcessBuilder; neither media paths nor URLs are interpreted by a shell.
     *
     *
     * @param executable installed executable path
     *
     * @return reusable optional decoder
     */
    public static MediaDecoder ffmpeg(Path executable) {
        Path binary = executable.toAbsolutePath().normalize();
        return (source, kind, options, start, cancellation) -> {
            Path input = source.materialize(options.encodedByteLimit(), cancellation);
            Pipe video = null, audio = null;
            if (kind != MediaSource.Kind.AUDIO) {
                ArrayList<String> args = arguments(binary, input, kind == MediaSource.Kind.IMAGE ? 0 : start);
                Collections.addAll(args, "-map", "0:v:0", "-an", "-sn", "-dn", "-vf",
                        (kind == MediaSource.Kind.IMAGE ? "" : "fps=" + options.fps() + ",") + "scale="
                                + options.width() + ":" + options.height()
                                + ":force_original_aspect_ratio=decrease,format=rgba,pad=" + options.width() + ":"
                                + options.height() + ":(ow-iw)/2:(oh-ih)/2:color=black@0");
                if (kind == MediaSource.Kind.IMAGE)
                    Collections.addAll(args, "-frames:v", "1");
                Collections.addAll(args, "-pix_fmt", "rgba", "-f", "rawvideo", "pipe:1");
                video = launch(args, cancellation);
            }
            if (kind != MediaSource.Kind.IMAGE && options.audio()) {
                ArrayList<String> args = arguments(binary, input, start);
                Collections.addAll(args, "-map", kind == MediaSource.Kind.AUDIO ? "0:a:0" : "0:a:0?", "-vn", "-sn",
                        "-dn", "-ac", "2", "-ar", "48000", "-acodec", "pcm_s16le", "-f", "s16le", "pipe:1");
                audio = launch(args, cancellation);
            }
            if (kind == MediaSource.Kind.AUDIO && audio == null)
                throw new IOException("Audio-only playback requires audio=true");
            final Pipe frames = video, sound = audio;
            return new MediaDecoder.Session() {
                private long frameIndex;
                public boolean hasVideo() {
                    return frames != null;
                }

                public MediaDecoder.Frame nextFrame() throws Exception {
                    if (frames == null)
                        return null;
                    int count = Math.multiplyExact(Math.multiplyExact(options.width(), options.height()), 4);
                    byte[] rgba = frames.process.getInputStream().readNBytes(count);
                    cancellation.check();
                    if (rgba.length == 0) {
                        frames.verify();
                        if (kind == MediaSource.Kind.IMAGE)
                            throw new IOException("Decoder produced no still image");
                        return null;
                    }
                    if (rgba.length != count)
                        throw new EOFException("Decoder returned a truncated video frame");
                    BufferedImage image = new BufferedImage(options.width(), options.height(),
                            BufferedImage.TYPE_INT_ARGB);
                    int[] argb = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
                    for (int i = 0; i < argb.length; i++) {
                        int b = i * 4;
                        argb[i] = ((rgba[b + 3] & 255) << 24) | ((rgba[b] & 255) << 16) | ((rgba[b + 1] & 255) << 8)
                                | (rgba[b + 2] & 255);
                    }
                    return new MediaDecoder.Frame(image, start + frameIndex++ / (double) options.fps());
                }

                public InputStream audio() {
                    if (sound == null)
                        return null;
                    return new FilterInputStream(sound.process.getInputStream()) {
                        @Override
                        public int read(byte[] bytes, int offset, int length) throws IOException {
                            int n = super.read(bytes, offset, length);
                            if (n < 0 && kind == MediaSource.Kind.AUDIO)
                                sound.verify();
                            return n;
                        }
                    };
                }

                public AudioFormat audioFormat() {
                    return new AudioFormat(48000, 16, 2, true, false);
                }

                public void close() {}
            };
        };
    }

    /**
     * Builds fixed input arguments without shell quoting.
     *
     *
     * @param binary configured executable
     *
     * @param input materialized source
     *
     * @param start seek time
     *
     * @return mutable private argument list
     */
    private static ArrayList<String> arguments(Path binary, Path input, double start) {
        return new ArrayList<>(java.util.List.of(binary.toString(), "-nostdin", "-v", "error", "-ss",
                Double.toString(start), "-i", input.toString()));
    }

    /**
     * Starts and immediately owns a decoder process. Its stderr is drained with bounded diagnostic retention.
     *
     *
     * @param arguments fixed argument vector
     *
     * @param cancellation active generation
     *
     * @return owned pipe
     *
     * @throws IOException on launch failure
     */
    private static Pipe launch(java.util.List<String> arguments, MediaCancellation cancellation) throws IOException {
        cancellation.check();
        Process process = new ProcessBuilder(arguments).start();
        Pipe pipe = cancellation.own(new Pipe(process));
        Thread.ofPlatform().daemon(true).name("Offscreen media diagnostics").start(pipe::drain);
        return pipe;
    }
    /** Owned process with bounded error text and a bounded shutdown wait. */
    private static final class Pipe implements AutoCloseable {
        /** Exact spawned child process. */
        private final Process process;
        /** Bounded retained stderr, guarded during concurrent draining. */
        private final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        /**
         * Owns the exact spawned process.
         *
         *
         * @param process decoder process
         */
        Pipe(Process process) {
            this.process = process;
        }

        /** Drains stderr even after the retained diagnostic limit is reached. */
        void drain() {
            try (InputStream stream = process.getErrorStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = stream.read(buffer)) != -1)
                    synchronized (errors) {
                        int keep = Math.min(n, 8192 - errors.size());
                        if (keep > 0)
                            errors.write(buffer, 0, keep);
                    }
            } catch (IOException ignored) {
                /* Process cancellation closes the pipe. */}
        }

        /**
         * Verifies EOF on a decoding worker.
         *
         *
         * @throws IOException on failed exit or a process that does not finish after closing stdout
         */
        void verify() throws IOException {
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS))
                    throw new IOException("Decoder did not terminate after its output ended");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Decoder interrupted", e);
            }
            if (process.exitValue() != 0) {
                String message;
                synchronized (errors) {
                    message = errors.toString(java.nio.charset.StandardCharsets.UTF_8);
                }
                throw new IOException("Decoder failed (" + process.exitValue() + "): " + message);
            }
        }

        /** Terminates this exact child, including a blocked pipe read. */
        public void close() {
            process.destroy();
            if (process.isAlive())
                process.destroyForcibly();
            try {
                process.waitFor(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
