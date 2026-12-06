package com.sbancuz.offscreen.api.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Small UTF-8 settings files and cancellable background directory listings. These operations own no windows or graphics
 * resources. Read/write are synchronous; directory enumeration runs on a bounded shared worker pool and returns
 * immutable data.
 */
public final class LocalFiles {
    /** Maximum encoded size of a small settings document, including multibyte characters. */
    public static final int MAX_TEXT_BYTES = 1_048_576;
    /** Bounded work queue prevents repeated reloads from allocating unlimited threads. */
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> {
                Thread thread = new Thread(task, "Offscreen file reader");
                thread.setDaemon(true);
                return thread;
            });
    /** Static utility only. */
    private LocalFiles() {}

    /**
     * Reads a small UTF-8 file, or the supplied default if it does not exist. Permission, encoding and I/O failures
     * propagate instead of being mistaken for absence.
     *
     * @param path caller-owned file
     * @param fallback value returned only for a missing file
     * @return decoded document
     * @throws IOException if reading fails or the byte limit is exceeded
     */
    public static String readText(Path path, String fallback) throws IOException {
        try (var input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(MAX_TEXT_BYTES + 1);
            if (bytes.length > MAX_TEXT_BYTES)
                throw new IOException("Settings document exceeds 1 MiB");
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (NoSuchFileException missing) {
            return fallback;
        }
    }

    /**
     * Writes UTF-8 through a temporary sibling and replaces the destination when complete. An atomic move is preferred;
     * filesystems without one use ordinary replacement.
     *
     * @param path caller-owned destination
     * @param text complete new document
     * @throws IOException if writing or replacement fails, or the byte limit is exceeded
     */
    public static void writeText(Path path, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_TEXT_BYTES)
            throw new IOException("Settings document exceeds 1 MiB");
        Path target = path.toAbsolutePath();
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".offscreen-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Starts a bounded directory listing. Poll the request during client updates and close it on disposal.
     *
     * @param directory caller-selected directory, never created or modified by enumeration
     * @param limit maximum returned entries, from 1 through 1000
     * @return caller-owned request; no callback runs on a worker or client thread
     */
    public static DirectoryRequest list(Path directory, int limit) {
        if (limit < 1 || limit > 1000)
            throw new IllegalArgumentException("Entry limit must be 1 through 1000");
        return new DirectoryRequest(directory, limit);
    }

    /**
     * A single immutable publication, so status, entries and error always agree.
     *
     * @param status completion state
     * @param entries immutable result names
     * @param error failure description, empty unless failed
     */
    private record Result(String status, List<String> entries, String error) {
    }

    /**
     * Thread-safe, nonblocking directory result. Closing consumes ownership and cancels pending work. Cancellation wins
     * over late completion; a disposed result never becomes ready again.
     */
    public static final class DirectoryRequest implements AutoCloseable {
        /** Initial state identity is also the compare-and-set token used by the worker. */
        private final Result running = new Result("running", List.of(), "");
        /** One atomic snapshot avoids exposing partially filled worker arrays. */
        private final AtomicReference<Result> result = new AtomicReference<>(running);
        /** Submitted task, or null if the bounded queue rejected it. */
        private Future<?> future;

        /**
         * Starts work only after all publication state has been initialized.
         *
         * @param directory directory to enumerate
         * @param limit maximum retained names
         */
        private DirectoryRequest(Path directory, int limit) {
            try {
                future = WORKERS.submit(() -> {
                    try (var stream = Files.newDirectoryStream(directory)) {
                        List<String> names = new ArrayList<>();
                        for (Path entry : stream) {
                            if (Thread.currentThread().isInterrupted() || result.get() != running)
                                return;
                            names.add(entry.getFileName().toString());
                            if (names.size() == limit)
                                break;
                        }
                        names.sort(String::compareTo);
                        result.compareAndSet(running, new Result("ready", List.copyOf(names), ""));
                    } catch (Exception failure) {
                        result.compareAndSet(running, new Result("failed", List.of(), failure.toString()));
                    }
                });
            } catch (RejectedExecutionException busy) {
                result.set(new Result("failed", List.of(), "The file worker queue is full"));
            }
        }

        /**
         * Reads the currently published snapshot without waiting.
         *
         * @return running, ready, failed or cancelled; this method never waits
         */
        public String status() {
            return result.get().status();
        }

        /**
         * Reads the currently published snapshot without waiting.
         *
         * @return immutable completed entries, or an empty list before success
         */
        public List<String> entries() {
            return result.get().entries();
        }

        /**
         * Reads the currently published snapshot without waiting.
         *
         * @return a failure description, or an empty string when no failure was published
         */
        public String error() {
            return result.get().error();
        }

        /** Cancels pending work, discards any published entries and is safe to repeat. */
        @Override
        public void close() {
            result.set(new Result("cancelled", List.of(), ""));
            if (future != null) {
                future.cancel(true);
                if (future instanceof Runnable queued)
                    WORKERS.remove(queued);
            }
        }
    }
}
