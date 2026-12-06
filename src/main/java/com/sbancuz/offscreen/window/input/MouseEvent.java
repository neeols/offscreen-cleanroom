package com.sbancuz.offscreen.window.input;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * Small mutable compatibility carrier for a GUI pointer and button transitions.
 *
 * <p>
 * Lombok supplies an all-field constructor, fluent getters/setters, equality, and a diagnostic string. This carrier
 * performs no coordinate conversion or input dispatch. Current frame dispatch uses {@link FrameEvent}; this public type
 * remains available to callers using the original API.
 */
@Getter
@Setter
@Accessors(fluent = true)
@EqualsAndHashCode
@ToString
@AllArgsConstructor
public final class MouseEvent {

    /**
     * Pointer X supplied by the caller, normally in GUI units.
     *
     * -- GETTER --
     *
     * Returns the caller-supplied pointer X.
     *
     * @return pointer X supplied by the caller, normally in GUI units.
     *
     * -- SETTER --
     *
     * Sets pointer X without converting its units.
     *
     * @param mouseX pointer X supplied by the caller, normally in GUI units.
     * @return this event for chained updates
     */
    private int mouseX;
    /**
     * Pointer Y supplied by the caller, normally in GUI units from the top.
     *
     * -- GETTER --
     *
     * Returns the caller-supplied pointer Y.
     *
     * @return pointer Y supplied by the caller, normally in GUI units from the top.
     *
     * -- SETTER --
     *
     * Sets pointer Y without converting its units.
     *
     * @param mouseY pointer Y supplied by the caller, normally in GUI units from the top.
     * @return this event for chained updates
     */
    private int mouseY;
    /**
     * Caller-supplied pressed-button index; callers define the absent-event sentinel.
     *
     * -- GETTER --
     *
     * Returns the caller-supplied pressed-button index.
     *
     * @return caller-supplied pressed-button index; callers define the absent-event sentinel.
     *
     * -- SETTER --
     *
     * Stores a pressed-button index without changing held-button state.
     *
     * @param pressedButton caller-supplied pressed-button index; callers define the absent-event sentinel.
     * @return this event for chained updates
     */
    private int pressedButton;
    /**
     * Caller-supplied released-button index; no held-state bookkeeping occurs here.
     *
     * -- GETTER --
     *
     * Returns the caller-supplied released-button index.
     *
     * @return caller-supplied released-button index; no held-state bookkeeping occurs here.
     *
     * -- SETTER --
     *
     * Stores a released-button index without changing held-button state.
     *
     * @param releasedButton caller-supplied released-button index; no held-state bookkeeping occurs here.
     * @return this event for chained updates
     */
    private int releasedButton;
}
