package com.sbancuz.offscreen.scope;

/**
 * Borrows shared game/framework state for one hosted action, then restores it.
 *
 * <p>
 * For example, a screen scope temporarily tells Minecraft that a detached GUI is the current screen. Restoration puts
 * the original screen back. Pair every successful {@link #enter()} with {@link #restore()} in a finally block so a
 * drawing/input exception does not leave Minecraft pointing at the wrong GUI.
 *
 * <p>
 * Scopes run on the client thread. Unless explicitly documented otherwise, a scope instance stores only one saved
 * state: do not enter the same instance again before restoring it. Separate instances may be nested; restore them in
 * reverse entry order.
 */
public interface Scope {

    /** Shared no-op scope for adapters that do not borrow global state. */
    Scope NOP = new Scope() {

        /** {@inheritDoc} No state needs to be saved. */
        @Override
        public void enter() {}

        /** {@inheritDoc} No state was changed. */
        @Override
        public void restore() {}
    };

    /**
     * Saves the current state and installs the hosted state. If entry fails after partial mutation, the implementation
     * must undo that mutation itself; a pipeline only restores scopes whose entry completed successfully.
     */
    void enter();

    /** Restores the state saved by the matching successful entry. */
    void restore();

    /** Releases resources retained across actions; the default owns none. */
    default void dispose() {}
}
