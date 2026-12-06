package com.sbancuz.offscreen.api;

import javax.annotation.Nullable;

/**
 * Records whether a window is initializing, waiting for the server, ready, failed, closing, or closed.
 *
 * <p>
 * Read this on the client thread when displaying status or reporting an error. A failure includes its reason and a
 * message for the user. The result does not change with later window actions; request another status value to see those
 * changes.
 *
 * @param state current presentation phase
 * @param failureReason last failure, or null when no failure occurred
 * @param message localized explanation, or an empty string
 */
public record WindowStatus(State state, @Nullable FailureReason failureReason, String message) {
    /** Presentation phase; an open native window need not contain a usable screen. */
    public enum State {
        /** A local or newly attached screen has not finished layout. */
        INITIALIZING,
        /** A synchronized request still needs its server response. */
        WAITING_FOR_SERVER,
        /** The screen completed layout and its binding is healthy. */
        READY,
        /** A local error screen is visible; the failed server session is released. */
        FAILED,
        /** Native window is closed, optionally retaining its last failure. */
        CLOSED,
        /** Server interaction ended; a frozen visual is playing its finite exit. */
        CLOSING
    }

    /** Stable machine-readable causes; localized messages are intended for people. */
    public enum FailureReason {
        /** No usable server reply arrived within the tick budget. */
        TIMEOUT,
        /** Sending the open request threw an exception. */
        REQUEST_FAILED,
        /** Constructing, attaching or first initializing the returned screen failed. */
        ATTACHMENT_FAILED,
        /** An already initialized synchronized screen threw during maintenance or drawing. */
        CALLBACK_FAILED
    }

    /**
     * Creates a detached snapshot; failure information can survive native closure.
     *
     * @param state current presentation phase
     * @param failureReason last failure, or null when no failure occurred
     * @param message localized explanation, or an empty string
     */
    public WindowStatus {
        java.util.Objects.requireNonNull(state, "state");
        java.util.Objects.requireNonNull(message, "message");
    }
}
