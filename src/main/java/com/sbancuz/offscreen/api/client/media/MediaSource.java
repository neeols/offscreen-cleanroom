package com.sbancuz.offscreen.api.client.media;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.Objects;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

/** An encoded source. Resource and HTTP bytes are opened only by the decoding worker, never by the draw callback. */
public final class MediaSource {
    /** Intended stream category; animated images can use VIDEO with a suitable decoder. */
    public enum Kind {
        /** Still image. */
        IMAGE,
        /** Video or animated image. */
        VIDEO,
        /** Audio-only source. */
        AUDIO
    }

    /** Checked input supplier for addon-owned sources. */
    @FunctionalInterface
    public interface Input {
        /**
         * Opens a fresh stream owned by the decoding generation.
         *
         * @return input stream
         * @throws IOException on failure
         */
        InputStream open() throws IOException;
    }
    /** Source label for diagnostics. */
    private final String name;
    /** Fresh input provider. */
    private final Input input;
    /** Direct local file, when one exists. */
    private final Path file;
    /**
     * Retains source metadata without opening it.
     *
     *
     * @param name diagnostic label
     *
     * @param input fresh input supplier
     *
     * @param file optional direct file
     */
    private MediaSource(String name, Input input, Path file) {
        this.name = Objects.requireNonNull(name);
        this.input = Objects.requireNonNull(input);
        this.file = file;
    }

    /**
     * Refers to a local file without loading its encoded contents into memory.
     *
     *
     * @param path local media path
     *
     * @return immutable source
     */
    public static MediaSource file(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        return new MediaSource(absolute.getFileName().toString(), () -> Files.newInputStream(absolute), absolute);
    }

    /**
     * Refers to the client's current resource pack contents, including addon assets.
     *
     *
     * @param id resource name
     *
     * @return immutable source
     */
    public static MediaSource resource(ResourceLocation id) {
        return supplied(id.toString(),
                () -> Minecraft.getMinecraft().getResourceManager().getResource(id).getInputStream());
    }

    /**
     * Refers to an HTTP(S) source with bounded connection/read waits. Download size is checked during spooling.
     *
     *
     * @param uri HTTP or HTTPS URL
     *
     * @return immutable source
     */
    public static MediaSource url(URI uri) {
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
            throw new IllegalArgumentException("Media URL must use HTTP or HTTPS");
        return supplied(uri.toString(), () -> {
            URLConnection connection = uri.toURL().openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            try {
                InputStream body = connection.getInputStream();
                return new FilterInputStream(body) {
                    @Override
                    public void close() throws IOException {
                        if (connection instanceof HttpURLConnection http)
                            http.disconnect();
                        super.close();
                    }
                };
            } catch (IOException failure) {
                if (connection instanceof HttpURLConnection http)
                    http.disconnect();
                throw failure;
            }
        });
    }

    /**
     * Uses an addon input provider. Each retry/seek must be able to open it again.
     *
     *
     * @param name diagnostic label
     *
     * @param input fresh checked input supplier
     *
     * @return immutable source
     */
    public static MediaSource supplied(String name, Input input) {
        return new MediaSource(name, input, null);
    }

    /**
     * Returns the diagnostic source label.
     *
     * @return source label
     */
    public String name() {
        return name;
    }

    /**
     * Opens and registers a fresh input. A cancelled generation cannot retain it.
     *
     *
     * @param cancellation active decoding scope
     *
     * @return owned encoded input
     *
     * @throws IOException when opening fails
     */
    public InputStream open(MediaCancellation cancellation) throws IOException {
        cancellation.check();
        return cancellation.own(new FilterInputStream(input.open()) {
            private boolean closed;
            @Override
            public synchronized void close() throws IOException {
                if (closed)
                    return;
                closed = true;
                super.close();
            }
        });
    }

    /**
     * Resolves a seekable local path. Temporary source files are deleted by the generation after its processes close.
     *
     *
     * @param maxBytes maximum bytes for non-file inputs
     *
     * @param cancellation active scope
     *
     * @return direct or temporary path
     *
     * @throws IOException on source failure or limit overflow
     */
    public Path materialize(long maxBytes, MediaCancellation cancellation) throws IOException {
        cancellation.check();
        if (file != null) {
            if (!Files.isRegularFile(file))
                throw new FileNotFoundException(name);
            return file;
        }
        Path temporary = Files.createTempFile("offscreen-media-", ".input");
        cancellation.own(() -> Files.deleteIfExists(temporary));
        try (InputStream stream = open(cancellation); OutputStream output = Files.newOutputStream(temporary)) {
            byte[] bytes = new byte[65536];
            long total = 0;
            int count;
            while ((count = stream.read(bytes)) != -1) {
                cancellation.check();
                total += count;
                if (total > maxBytes)
                    throw new IOException("Encoded media exceeds configured source limit");
                output.write(bytes, 0, count);
            }
        }
        return temporary;
    }
}
