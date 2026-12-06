package com.sbancuz.offscreen.api.script;

import java.nio.file.Path;

import com.sbancuz.offscreen.api.io.LocalFiles;

/** General script file operations; all screen behavior stays in the calling script. */

public final class OffscreenFiles {
    /** Static script namespace. */
    private OffscreenFiles() {}

    /**
     * Reads a small UTF-8 settings file synchronously. Missing files return the fallback.
     *
     * @param path caller-owned path
     * @param fallback value for absence
     * @return decoded contents
     * @throws java.io.IOException if reading fails
     */

    public static String readText(String path, String fallback) throws java.io.IOException {
        return LocalFiles.readText(Path.of(path), fallback);
    }

    /**
     * Replaces a small UTF-8 settings document synchronously, using a temporary sibling.
     *
     * @param path caller-owned path
     * @param text complete new contents
     * @throws java.io.IOException if writing fails
     */

    public static void writeText(String path, String text) throws java.io.IOException {
        LocalFiles.writeText(Path.of(path), text);
    }

    /**
     * Reads text as data so languages without exception handling can display failures.
     *
     * @param path caller-owned file
     * @param fallback value for a missing file
     * @return value/error result; no exception is hidden as a successful read
     */

    public static TextResult read(String path, String fallback) {
        try {
            return new TextResult(readText(path, fallback), "");
        } catch (java.io.IOException | RuntimeException failure) {
            return new TextResult("", failure.toString());
        }
    }

    /**
     * Writes text and reports the outcome as data for script-side validation messages.
     *
     * @param path caller-owned file
     * @param text complete new contents
     * @return successful value or a failure description
     */

    public static TextResult write(String path, String text) {
        try {
            writeText(path, text);
            return new TextResult(text, "");
        } catch (java.io.IOException | RuntimeException failure) {
            return new TextResult("", failure.toString());
        }
    }
    /** Immutable I/O outcome, safe to retain across callback boundaries. */

    public static final class TextResult {
        /** Decoded or saved value; empty on failure. */
        private final String value;
        /** Error description, empty only on success. */
        private final String error;
        /**
         * Creates one completed outcome.
         *
         * @param value successful contents
         * @param error failure description
         */
        private TextResult(String value, String error) {
            this.value = value;
            this.error = error;
        }

        /**
         * Reads the completed result without waiting.
         *
         * @return whether the operation completed successfully
         */

        public boolean success() {
            return error.isEmpty();
        }

        /**
         * Reads the completed result without waiting.
         *
         * @return successful contents, or empty on failure
         */

        public String value() {
            return value;
        }

        /**
         * Reads the completed result without waiting.
         *
         * @return failure description, or empty on success
         */

        public String error() {
            return error;
        }
    }

    /**
     * Starts directory enumeration without executing script code on a worker.
     *
     * @param path directory to enumerate
     * @param limit maximum entries, 1 through 1000
     * @return owned pollable task; call close when the screen closes
     */

    public static DirectoryTask list(String path, int limit) {
        return new DirectoryTask(LocalFiles.list(Path.of(path), limit));
    }
    /** Nonblocking script view of the same native request used by Java, Kotlin, Scala and Groovy. */

    public static final class DirectoryTask {
        /** Sole owned request; the script is responsible for cancelling it on disposal. */
        private final LocalFiles.DirectoryRequest request;
        /**
         * Takes ownership of a background request.
         *
         * @param request fresh native request
         */
        private DirectoryTask(LocalFiles.DirectoryRequest request) {
            this.request = request;
        }

        /**
         * Reads the completed result without waiting.
         *
         * @return running, ready, failed or cancelled
         */

        public String status() {
            return request.status();
        }

        /**
         * Reads the completed result without waiting.
         *
         * @return a defensive array of completed names, or an empty array while pending
         */

        public String[] entries() {
            return request.entries().toArray(String[]::new);
        }

        /**
         * Reads the completed result without waiting.
         *
         * @return failure description, empty when no failure was published
         */

        public String error() {
            return request.error();
        }

        /** Cancels and releases this request; subsequent status is cancelled. */

        public void close() {
            request.close();
        }
    }
}
