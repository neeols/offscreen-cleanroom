package com.sbancuz.offscreen.api.client.media;

import java.io.*;
import java.util.Objects;
import java.util.concurrent.*;

import javax.sound.sampled.*;

import com.sbancuz.offscreen.api.client.FrameImage;

/**
 * Window-owned media playback. Decode/download work runs on daemon workers; draw/upload and close belong on the client
 * render thread. At most three decoded frames wait in memory. Seek replaces the decoding generation so late results
 * cannot overwrite the new position. Audio uses a Java Sound output line and is independent of Minecraft's positional
 * sound engine and volume sliders.
 */
public final class MediaPlayer implements AutoCloseable {
    /** Observable lifecycle. */
    public enum State {
        /** A worker is opening/decoding the source. */
        LOADING,
        /** First data is available before playback is requested. */
        READY,
        /** Playback clock is advancing. */
        PLAYING,
        /** Clock and audio output are paused. */
        PAUSED,
        /** Presentation reached the end. */
        ENDED,
        /** A source, decoder, output device or upload failed. */
        FAILED,
        /** All owned resources were released. */
        CLOSED
    }

    /**
     * Detached status, safe to inspect after closure.
     *
     *
     * @param state lifecycle phase
     *
     * @param seconds current source position
     *
     * @param frameAvailable whether a CPU video frame is available
     *
     * @param failure retained fatal failure, or null
     *
     * @param audioFailure optional video-audio output failure, or null
     */
    public record Status(State state, double seconds, boolean frameAvailable, Throwable failure,
            Throwable audioFailure) {
    }
    /** Immutable input and decoder. */
    private final MediaSource source;
    /** Intended source stream category. */
    private final MediaSource.Kind kind;
    /** Immutable output bounds and loop/audio settings. */
    private final MediaOptions options;
    /** Configured CPU decoder, with no mandatory codec dependency. */
    private final MediaDecoder decoder;
    /** Client-owned lazy GPU image. Workers never use it. */
    private final FrameImage image = new FrameImage();
    /** Exact current generation. */
    private Generation generation;
    /** Observable state and playback clock. */
    private State state = State.LOADING;
    /** Source-time anchor and independent software PCM gain. */
    private double offset, volume = 1;
    /** Monotonic timestamp at the latest play/resume boundary. */
    private long epoch;
    /** Playback intent, first-data readiness, mute and disposal guards. */
    private boolean playing, prepared, muted, closed;
    /** CPU frames become immutable after publication. */
    /** Presented CPU frame and the exact frame already uploaded to the texture. */
    private MediaDecoder.Frame current, uploaded;
    /** Fatal and optional audio-output failures retained for inspection. */
    private Throwable failure, audioFailure;
    /**
     * Starts asynchronous preparation without automatically playing audio/video. Still frames can be drawn immediately.
     *
     *
     * @param source encoded source
     *
     * @param kind intended stream category
     *
     * @param options bounded output settings
     *
     * @param decoder installed decoder
     *
     * @return independent player; tie it to a window with window.ownVisual(player)
     */
    public static MediaPlayer open(MediaSource source, MediaSource.Kind kind, MediaOptions options,
            MediaDecoder decoder) {
        if (kind == MediaSource.Kind.AUDIO && !Objects.requireNonNull(options).audio())
            throw new IllegalArgumentException("Audio-only playback requires audio=true");
        return new MediaPlayer(source, kind, options, decoder);
    }

    /**
     * Retains validated settings and starts a fresh generation.
     *
     *
     * @param source encoded source
     *
     * @param kind category
     *
     * @param options output settings
     *
     * @param decoder CPU decoder
     */
    private MediaPlayer(MediaSource source, MediaSource.Kind kind, MediaOptions options, MediaDecoder decoder) {
        this.source = Objects.requireNonNull(source);
        this.kind = Objects.requireNonNull(kind);
        this.options = Objects.requireNonNull(options);
        this.decoder = Objects.requireNonNull(decoder);
        restart(0);
    }

    /** Starts/resumes playback. Playing an ended source starts it again from zero. */
    public void play() {
        boolean replay;
        synchronized (this) {
            check();
            if (state == State.FAILED)
                throw new IllegalStateException("Media failed; seek to start a fresh decoding attempt", failure);
            replay = state == State.ENDED;
            if (!playing)
                epoch = System.nanoTime();
            playing = true;
            if (prepared)
                state = State.PLAYING;
            notifyAll();
        }
        if (replay)
            restart(0);
    }

    /** Pauses playback and stops its audio line without losing the source position. */
    public void pause() {
        Generation g;
        synchronized (this) {
            check();
            if (state == State.FAILED)
                return;
            offset = position();
            playing = false;
            if (prepared)
                state = State.PAUSED;
            g = generation;
        }
        if (g != null && g.line != null)
            g.line.stop();
    }

    /**
     * Starts a new decoding generation at a source position. Playback/paused intent is retained.
     *
     *
     * @param seconds finite nonnegative source time
     */
    public void seek(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0)
            throw new IllegalArgumentException("Seek time must be finite and nonnegative");
        restart(seconds);
    }

    /**
     * Sets independent software PCM volume; it does not change the computer's output volume.
     *
     *
     * @param value inclusive zero to one
     */
    public synchronized void volume(double value) {
        check();
        if (!Double.isFinite(value) || value < 0 || value > 1)
            throw new IllegalArgumentException("Volume must be between zero and one");
        volume = value;
    }

    /**
     * Mutes/unmutes this exact player.
     *
     *
     * @param value mute audio
     */
    public synchronized void muted(boolean value) {
        check();
        muted = value;
    }

    /**
     * Returns a detached lifecycle/position/error sample.
     *
     * @return immutable status
     */
    public synchronized Status status() {
        return new Status(state, position(), current != null, failure, audioFailure);
    }

    /**
     * Reads the number of PCM sample frames consumed by this generation's audio output line. It remains available after
     * the line reaches EOF or closes; it does not claim that a physical speaker was audible.
     *
     * @return presented audio sample frames
     */
    public synchronized long audioFramesPlayed() {
        Generation g = generation;
        if (g.line != null && g.line.isOpen())
            return Math.max(g.audioFramesPlayed, g.line.getLongFramePosition());
        return g.audioFramesPlayed;
    }

    /**
     * Computes source time without advancing paused or unprepared players.
     *
     *
     * @return seconds
     */
    private double position() {
        return offset + (playing && prepared ? (System.nanoTime() - epoch) / 1_000_000_000d : 0);
    }

    /** Rejects operations on a released player. */
    private void check() {
        if (closed)
            throw new IllegalStateException("Media player closed");
    }

    /**
     * Replaces a generation without holding the player lock during resource cleanup.
     *
     *
     * @param seconds new source offset
     */
    private void restart(double seconds) {
        Generation old, next;
        synchronized (this) {
            check();
            old = generation;
            next = new Generation(seconds);
            generation = next;
            offset = seconds;
            prepared = false;
            state = State.LOADING;
            failure = null;
            audioFailure = null;
            current = null;
            uploaded = null;
            notifyAll();
        }
        if (old != null) {
            old.scope.close();
            old.frames.clear();
        }
        Thread.ofPlatform().daemon(true).name("Offscreen media decode").start(() -> decode(next));
    }

    /**
     * Tests generation identity before any worker publishes a value.
     *
     *
     * @param g worker's generation
     *
     * @return whether it is current
     */
    private synchronized boolean current(Generation g) {
        return !closed && state != State.FAILED && generation == g;
    }

    /**
     * Publishes first-data readiness once per generation.
     *
     *
     * @param g worker's generation
     */
    private synchronized void ready(Generation g) {
        if (!current(g) || prepared)
            return;
        prepared = true;
        epoch = System.nanoTime();
        state = playing ? State.PLAYING : State.READY;
        notifyAll();
    }

    /**
     * Opens and reads video on its decoding worker.
     *
     *
     * @param g exact generation
     */
    private void decode(Generation g) {
        try {
            MediaDecoder.Session session = g.scope.own(decoder.open(source, kind, options, g.start, g.scope));
            if (!current(g))
                return;
            InputStream audio = session.audio();
            g.audioDone = audio == null;
            if (audio != null)
                Thread.ofPlatform().daemon(true).name("Offscreen media audio")
                        .start(() -> audio(g, audio, session.audioFormat()));
            if (session.hasVideo()) {
                MediaDecoder.Frame frame;
                while (current(g) && (frame = session.nextFrame()) != null) {
                    if (frame.image() == null || !Double.isFinite(frame.seconds()) || frame.seconds() < 0)
                        throw new IOException("Decoder returned an invalid frame");
                    if (frame.image().getWidth() > 4096 || frame.image().getHeight() > 4096)
                        throw new IOException("Decoder frame exceeds output limit");
                    while (current(g) && !g.frames.offer(frame, 100, TimeUnit.MILLISECONDS))
                        g.scope.check();
                    ready(g);
                }
            }
        } catch (Throwable error) {
            if (current(g))
                fail(g, error);
        } finally {
            g.videoDone = true;
            if (!current(g))
                g.frames.clear();
        }
    }

    /**
     * Plays bounded chunks of signed 16-bit little-endian PCM on an audio worker.
     *
     *
     * @param g exact generation
     *
     * @param stream PCM stream
     *
     * @param format PCM layout
     */
    private void audio(Generation g, InputStream stream, AudioFormat format) {
        try {
            if (format == null || format.getSampleSizeInBits() != 16 || format.isBigEndian()
                    || !AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding()))
                throw new IOException("Decoder must supply signed little-endian 16-bit PCM");
            byte[] bytes = stream.readNBytes(4096);
            if (bytes.length == 0)
                return;
            SourceDataLine line = g.scope.own(AudioSystem.getSourceDataLine(format));
            g.line = line;
            line.open(format,
                    Math.max(format.getFrameSize() * 1024, (int) (format.getFrameRate() * format.getFrameSize() / 10)));
            while (current(g) && bytes.length > 0) {
                if (bytes.length % format.getFrameSize() != 0)
                    throw new EOFException("Truncated PCM audio frame");
                ready(g);
                synchronized (this) {
                    while (current(g) && !playing) {
                        line.stop();
                        wait(100);
                    }
                    if (!current(g))
                        return;
                }
                line.start();
                double gain;
                synchronized (this) {
                    gain = muted ? 0 : volume;
                }
                for (int i = 0; i < bytes.length; i += 2) {
                    int sample = (short) ((bytes[i] & 255) | (bytes[i + 1] << 8));
                    sample = (int) Math.round(sample * gain);
                    bytes[i] = (byte) sample;
                    bytes[i + 1] = (byte) (sample >> 8);
                }
                int sent = 0;
                while (current(g) && sent < bytes.length)
                    sent += line.write(bytes, sent, bytes.length - sent);
                g.audioFramesPlayed = Math.max(g.audioFramesPlayed, line.getLongFramePosition());
                bytes = stream.readNBytes(4096);
            }
            if (current(g)) {
                line.drain();
                g.audioFramesPlayed = Math.max(g.audioFramesPlayed, line.getLongFramePosition());
            }
        } catch (Throwable error) {
            if (current(g)) {
                if (kind == MediaSource.Kind.AUDIO)
                    fail(g, error);
                else
                    synchronized (this) {
                        audioFailure = error;
                    }
            }
        } finally {
            g.audioDone = true;
            if (g.line != null)
                g.line.close();
        }
    }

    /**
     * Retains a fatal error and closes only its generation, suppressing late frames.
     *
     *
     * @param g failed generation
     *
     * @param error retained failure
     */
    private void fail(Generation g, Throwable error) {
        synchronized (this) {
            if (!current(g))
                return;
            failure = error;
            offset = position();
            playing = false;
            state = State.FAILED;
            notifyAll();
        }
        g.scope.close();
        g.frames.clear();
    }

    /**
     * Advances CPU presentation and end/loop handling. Call from the client tick/render callback, including audio-only
     * players.
     */
    public void update() {
        boolean repeat = false;
        synchronized (this) {
            if (closed || state == State.FAILED)
                return;
            Generation g = generation;
            double time = position();
            MediaDecoder.Frame frame;
            while ((frame = g.frames.peek()) != null && (current == null || frame.seconds() <= time)) {
                current = g.frames.poll();
            }
            if (g.videoDone && g.audioDone && g.frames.isEmpty() && state != State.ENDED && (playing || current == null)
                    && (current == null || kind != MediaSource.Kind.VIDEO
                            || time >= current.seconds() + 1d / options.fps())) {
                offset = position();
                playing = false;
                state = State.ENDED;
                repeat = options.loop();
                if (repeat)
                    playing = true;
            }
        }
        if (repeat)
            restart(0);
    }

    /**
     * Uploads changed frames and draws into the caller's existing GUI projection. It can be drawn inside an
     * AnimatedElement.
     *
     *
     * @param x GUI left
     *
     * @param y GUI top
     *
     * @param width drawn width
     *
     * @param height drawn height
     *
     * @param opacity alpha multiplier from zero to one
     *
     * @return false before a frame exists or after a fatal failure/closure
     */
    public boolean draw(double x, double y, double width, double height, float opacity) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)
                || width <= 0 || height <= 0 || !Float.isFinite(opacity) || opacity < 0 || opacity > 1)
            throw new IllegalArgumentException("Invalid media drawing rectangle/opacity");
        update();
        MediaDecoder.Frame frame;
        synchronized (this) {
            if (closed || state == State.FAILED || current == null)
                return false;
            frame = current;
        }
        try {
            if (uploaded != frame) {
                image.upload(frame.image());
                uploaded = frame;
            }
            image.draw(x, y, width, height, 1, 1, 1, opacity);
            return true;
        } catch (Throwable error) {
            fail(generation, error);
            return false;
        }
    }

    /** Cancels workers/processes/output and deletes this player's GPU image. Call on the client render thread. */
    @Override
    public void close() {
        Generation g;
        synchronized (this) {
            if (closed)
                return;
            offset = position();
            closed = true;
            playing = false;
            state = State.CLOSED;
            g = generation;
            current = uploaded = null;
            notifyAll();
        }
        try {
            g.scope.close();
        } finally {
            g.frames.clear();
            image.close();
        }
    }
    /** One replaceable decoder generation and its bounded frame queue. */
    private static final class Generation {
        /** Seek offset owned by this generation. */
        private final double start;
        /** Partial-setup and native-resource cleanup scope. */
        private final MediaCancellation scope = new MediaCancellation();
        /** Bounded producer/consumer queue of immutable decoded frames. */
        private final ArrayBlockingQueue<MediaDecoder.Frame> frames = new ArrayBlockingQueue<>(3);
        /** Independent worker EOF flags published to the client presentation thread. */
        private volatile boolean videoDone, audioDone;
        /** Audio output line, shared only for pause and scope teardown. */
        private volatile SourceDataLine line;
        /** Last observed output sample-frame position, retained after the audio device closes. */
        private volatile long audioFramesPlayed;
        /**
         * Creates independent seek/retry state.
         *
         *
         * @param start source offset
         */
        Generation(double start) {
            this.start = start;
        }
    }
}
