package com.sbancuz.offscreen.scope;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.compat.ModCompat;

/**
 * Enters several scopes in order and restores them in reverse order.
 *
 * <p>
 * Think of layers put on a stack: remove the newest layer first. If a later scope fails to enter, the pipeline attempts
 * to restore every earlier successful entry. Restoration failures are logged without skipping the remaining entries.
 * This pipeline is client-thread-only and not reentrant on the same instance.
 */
public final class ScopePipeline implements Scope {

    /** Ordered scope objects, owned by the pipeline after construction. */
    private final Scope[] scopes;
    /** Successful entries still requiring restoration; zero outside an action. */
    private int enteredCount;

    /**
     * Stores a builder-created array in entry order.
     *
     * @param scopes non-null array of non-null scope objects
     */
    private ScopePipeline(final Scope[] scopes) {
        this.scopes = scopes;
    }

    /**
     * Starts assembling an ordered scope list.
     *
     * @return new empty builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Enters each scope and records only fully successful entries.
     *
     * @throws RuntimeException when entry fails, after unwinding prior scopes; non-RuntimeException throwables are
     *     wrapped
     */
    @Override
    public void enter() {
        int i = 0;
        try {
            for (; i < scopes.length; i++) {
                scopes[i].enter();
            }
            enteredCount = scopes.length;
        } catch (final Throwable enterFailure) {
            // Scope i did not finish entering. It owns its own partial-entry cleanup.
            enteredCount = i;
            unwind(enterFailure);
            throw (enterFailure instanceof RuntimeException)
                    ? (RuntimeException) enterFailure
                    : new RuntimeException(enterFailure);
        }
    }

    /** Restores successful entries once, newest first; logs and continues past failures. */
    @Override
    public void restore() {
        unwind(null);
    }

    /**
     * Restores pending state, then disposes each scope in original order. Unlike restoration, a disposal exception
     * propagates and stops later disposals.
     */
    @Override
    public void dispose() {
        restore();
        for (Scope scope : scopes)
            scope.dispose();
    }

    /**
     * Attempts to restore every successfully entered scope and resets the entry count. Restoration failures are logged;
     * failed scopes are not retried by a later restore call.
     *
     * @param enterFailureOrNull entry error to log, or null for ordinary restoration
     */
    private void unwind(final @Nullable Throwable enterFailureOrNull) {
        if (enterFailureOrNull != null) {
            Offscreen.LOG.error("[Offscreen] scope enter() failed; unwinding already-entered scopes",
                    enterFailureOrNull);
        }
        for (int i = enteredCount - 1; i >= 0; i--) {
            try {
                scopes[i].restore();
            } catch (final Throwable restoreFailure) {
                Offscreen.LOG.error("[Offscreen] scope restore() failed during unwind; continuing with the rest",
                        restoreFailure);
            }
        }
        enteredCount = 0;
    }

    /** Mutable assembly helper; building copies the list, but shares its scope objects. */
    public static final class Builder {
        /** Creates an empty ordered scope builder. */
        public Builder() {}

        /** Requested scopes in the order they must enter. */
        private final List<Scope> scopes = new ArrayList<>();

        /**
         * Appends a scope unconditionally.
         *
         * @param scope non-null scope to include
         * @return this builder
         */
        public Builder always(final Scope scope) {
            scopes.add(scope);
            return this;
        }

        /**
         * Appends an already constructed scope when a condition is true. The caller has already evaluated the scope
         * argument; use {@link #ifMod} for lazy construction involving optional classes.
         *
         * @param condition whether to include the scope
         * @param scope non-null scope when included
         * @return this builder
         */
        public Builder when(final boolean condition, final Scope scope) {
            if (condition) {
                scopes.add(scope);
            }
            return this;
        }

        /**
         * Constructs and appends a scope only when the optional mod is loaded. Lazy construction keeps absent
         * integration implementations off this path.
         *
         * @param mod compatibility gate to inspect
         * @param scopeFactory supplier invoked once when the gate passes
         * @return this builder
         */
        public Builder ifMod(final ModCompat mod, final Supplier<Scope> scopeFactory) {
            if (mod.isLoaded()) {
                scopes.add(scopeFactory.get());
            }
            return this;
        }

        /**
         * Copies the current ordered list into a pipeline. Do not concurrently enter pipelines that share the same
         * scope instances.
         *
         * <p>
         * Building again reuses the same scope objects. Disposing either pipeline also disposes those shared scopes.
         * Use fresh scope instances for pipelines that need independent lifetimes.
         *
         * @return pipeline with independent entry bookkeeping
         */
        public ScopePipeline build() {
            return new ScopePipeline(scopes.toArray(new Scope[0]));
        }
    }
}
