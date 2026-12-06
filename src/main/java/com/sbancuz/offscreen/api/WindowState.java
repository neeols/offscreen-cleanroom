package com.sbancuz.offscreen.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Stores named values for one window, such as a counter, selected tab, or text field value.
 *
 * <p>
 * Each new window receives its own copy of the defaults. Navigation within that window keeps these values until the
 * window closes. Use this store on the client thread; attempts to use it after closure fail. It stores simple values
 * that cannot be changed in place. Mutable objects captured separately by a script are still shared script data and are
 * not protected by this store.
 */
public final class WindowState implements AutoCloseable {
    /**
     * Values retain their declared Java type until this state is closed.
     */
    private final Map<String, Object> values = new LinkedHashMap<>();
    /**
     * One-way lifetime guard.
     */
    private boolean closed;

    /**
     * Creates an empty, independent state.
     */
    public WindowState() {}

    /**
     * Checks this exact owner and its current lifecycle constraints.
     *
     * @return whether this owner still accepts reads and changes
     */
    public boolean isOpen() {
        return !closed;
    }

    /**
     * Rejects retained references after owner teardown.
     */
    private void check() {
        if (closed)
            throw new IllegalStateException("Window state is closed");
    }

    /**
     * Declares a typed initial value, retaining an existing value with the same type.
     *
     * @param key nonblank binding name
     * @param value immutable String, Boolean, Integer, Long or finite Double
     * @return this state
     */
    public WindowState initial(String key, Object value) {
        check();
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (key.isBlank())
            throw new IllegalArgumentException("State key must not be blank");
        if (!(value instanceof String || value instanceof Boolean || value instanceof Integer || value instanceof Long
                || value instanceof Double))
            throw new IllegalArgumentException("Window state accepts immutable scalar values only");
        if (value instanceof Double number && !Double.isFinite(number))
            throw new IllegalArgumentException("State number must be finite");
        Object previous = values.get(key);
        if (previous != null && previous.getClass() != value.getClass())
            throw new IllegalArgumentException("State type differs for " + key);
        values.putIfAbsent(key, value);
        return this;
    }

    /**
     * Reads a declared value with an exact type check.
     *
     * @param key binding name
     * @param type declared scalar type
     * @param <T> scalar type
     * @return current value
     */
    private <T> T read(String key, Class<T> type) {
        check();
        Object value = values.get(key);
        if (!type.isInstance(value))
            throw new IllegalArgumentException("Missing or differently typed state: " + key);
        return type.cast(value);
    }

    /**
     * Replaces a value without silently changing its type.
     *
     * @param key existing or new binding name
     * @param value immutable scalar value
     */
    private void write(String key, Object value) {
        initial(key, value);
        values.put(key, value);
    }

    /**
     * Declares text or updates its existing typed binding.
     *
     * @param key binding name
     * @return current text
     */
    public String text(String key) {
        return read(key, String.class);
    }

    /**
     * Declares text or updates its existing typed binding.
     *
     * @param key binding name
     * @param value new text
     */
    public void text(String key, String value) {
        write(key, value);
    }

    /**
     * Declares or updates a boolean binding.
     *
     * @param key binding name
     * @return current boolean
     */
    public boolean flag(String key) {
        return read(key, Boolean.class);
    }

    /**
     * Declares or updates a boolean binding.
     *
     * @param key binding name
     * @param value new boolean
     */
    public void flag(String key, boolean value) {
        write(key, value);
    }

    /**
     * Reads or writes a named integer without changing its declared type.
     *
     * @param key binding name
     * @return current integer
     */
    public int integer(String key) {
        return read(key, Integer.class);
    }

    /**
     * Reads or writes a named integer without changing its declared type.
     *
     * @param key binding name
     * @param value new integer
     */
    public void integer(String key, int value) {
        write(key, value);
    }

    /**
     * Reads or writes a named long integer without changing its declared type.
     *
     * @param key binding name
     * @return current long integer
     */
    public long longValue(String key) {
        return read(key, Long.class);
    }

    /**
     * Reads or writes a named long integer without changing its declared type.
     *
     * @param key binding name
     * @param value new long integer
     */
    public void longValue(String key, long value) {
        write(key, value);
    }

    /**
     * Declares a bounded number or updates its existing typed binding.
     *
     * @param key binding name
     * @return current finite number
     */
    public double number(String key) {
        return read(key, Double.class);
    }

    /**
     * Declares a bounded number or updates its existing typed binding.
     *
     * @param key binding name
     * @param value finite number
     */
    public void number(String key, double value) {
        write(key, value);
    }

    /**
     * Copies defaults into an owner, retaining already initialized values.
     *
     * @param defaults prototype, left unchanged
     */
    public void initialize(WindowState defaults) {
        defaults.check();
        defaults.values.forEach(this::initial);
    }

    /**
     * Takes a detached immutable snapshot suitable for diagnostics or explicit persistence.
     *
     * @return immutable values, without any native window reference
     */
    public Map<String, Object> snapshot() {
        check();
        return Map.copyOf(values);
    }

    /**
     * Clears retained values and expires the state. Repeated closure is harmless.
     */
    @Override
    public void close() {
        closed = true;
        values.clear();
    }
}
