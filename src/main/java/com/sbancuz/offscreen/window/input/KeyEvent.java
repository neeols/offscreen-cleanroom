package com.sbancuz.offscreen.window.input;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * Mutable key transition carrying both legacy LWJGL and native SDL identities.
 *
 * <p>
 * Physical key presses are separate from Unicode text input. The character is normally zero except for legacy shortcut
 * delivery; text arrives in FrameEvent.text. Instances are pooled by the frame buffer, so callers must not retain one
 * across frames or use a changing instance as a hash-map key. Lombok supplies fluent accessors, all-field/no-argument
 * constructors, and value-based equality.
 */
@Getter
@Setter
@Accessors(fluent = true)
@EqualsAndHashCode
@ToString
@AllArgsConstructor
public class KeyEvent {
    /** Creates a reusable event with zero codes/character/modifiers and no pressed key. */
    @lombok.Generated
    public KeyEvent() {}

    /**
     * Keeps Lombok's equality participation rule explicit and documented for subclasses.
     *
     * @param other object whose equality is being considered
     * @return true when the other object is a KeyEvent or one of its subclasses
     */
    @lombok.Generated
    protected boolean canEqual(final Object other) {
        return other instanceof KeyEvent;
    }

    /**
     * LWJGL2-compatible key code used by Minecraft's legacy GUI callbacks.
     *
     * -- GETTER --
     *
     * Returns the LWJGL2-compatible key code.
     *
     * @return LWJGL2-compatible key code used by Minecraft's legacy GUI callbacks.
     *
     * -- SETTER --
     *
     * Sets the LWJGL2-compatible key code.
     *
     * @param keyCode LWJGL2-compatible key code used by Minecraft's legacy GUI callbacks.
     * @return this event for chained updates
     */
    int keyCode;
    /**
     * Legacy character, possibly zero; not the full composed Unicode text.
     *
     * -- GETTER --
     *
     * Returns the legacy character carried by this transition.
     *
     * @return legacy character, possibly zero; not the full composed Unicode text.
     *
     * -- SETTER --
     *
     * Sets the legacy character; composed Unicode text is delivered separately.
     *
     * @param character legacy character, possibly zero; not the full composed Unicode text.
     * @return this event for chained updates
     */
    char character;
    /**
     * True for key down, false for key up.
     *
     * -- GETTER --
     *
     * Reports whether this transition is a key press.
     *
     * @return true for key down, false for key up.
     *
     * -- SETTER --
     *
     * Sets whether this transition is a press or a release.
     *
     * @param pressed true for key down, false for key up.
     * @return this event for chained updates
     */
    boolean pressed;
    /**
     * SDL layout-dependent key symbol associated with the transition.
     *
     * -- GETTER --
     *
     * Returns the layout-dependent SDL key symbol.
     *
     * @return SDL layout-dependent key symbol associated with the transition.
     *
     * -- SETTER --
     *
     * Sets the layout-dependent SDL key symbol.
     *
     * @param sdlKeyCode SDL layout-dependent key symbol associated with the transition.
     * @return this event for chained updates
     */
    int sdlKeyCode;
    /**
     * SDL layout-independent physical-key scancode.
     *
     * -- GETTER --
     *
     * Returns the physical SDL scancode.
     *
     * @return SDL layout-independent physical-key scancode.
     *
     * -- SETTER --
     *
     * Sets the physical SDL scancode.
     *
     * @param sdlScanCode SDL layout-independent physical-key scancode.
     * @return this event for chained updates
     */
    int sdlScanCode;
    /**
     * SDL modifier-bit snapshot captured at the time of the transition.
     *
     * -- GETTER --
     *
     * Returns the SDL modifier-bit snapshot.
     *
     * @return SDL modifier-bit snapshot captured at the time of the transition.
     *
     * -- SETTER --
     *
     * Sets the SDL modifier-bit snapshot.
     *
     * @param sdlMod SDL modifier-bit snapshot captured at the time of the transition.
     * @return this event for chained updates
     */
    int sdlMod;

    /**
     * Reuses this object for the legacy half of a new transition. Native fields are intentionally untouched until
     * {@link #setSdl} follows.
     *
     * @param keyCode LWJGL2-compatible code
     * @param character legacy shortcut character, or zero
     * @param pressed true for down, false for up
     * @return this mutable event for chained population
     */
    public KeyEvent set(final int keyCode, final char character, final boolean pressed) {
        this.keyCode = keyCode;
        this.character = character;
        this.pressed = pressed;
        return this;
    }

    /**
     * Reuses this object for the native half of a transition.
     *
     * @param sdlKeyCode SDL key symbol
     * @param sdlScanCode physical SDL scancode
     * @param sdlMods modifier bits as stored by SDL's keyboard event
     * @return this mutable event
     */
    public KeyEvent setSdl(final int sdlKeyCode, final int sdlScanCode, final short sdlMods) {
        this.sdlKeyCode = sdlKeyCode;
        this.sdlScanCode = sdlScanCode;
        this.sdlMod = sdlMods;
        return this;
    }
}
