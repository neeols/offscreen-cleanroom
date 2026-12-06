package com.sbancuz.offscreen.compat;

/**
 * Tags secondary-context rendering for an optional Demonica/Angelica state-manager mixin.
 *
 * <p>
 * Presence is checked as a class resource without linking against shader-mod types. The tag describes the current
 * thread's context; it does not switch GL contexts itself. Window lifecycle code updates it immediately after real
 * context changes so the optional mixin can distinguish native presentation from game drawing.
 */
public final class DemonicaContexts {
    /** Whether the optional state-manager class exists in this runtime's classloader. */
    private static final boolean PRESENT = DemonicaContexts.class.getClassLoader()
            .getResource("com/gtnewhorizons/angelica/glsm/GLStateManager.class") != null;
    /** Per-thread secondary-context tag; defaults to primary. */
    private static final ThreadLocal<Boolean> SECONDARY = ThreadLocal.withInitial(() -> false);

    /** Static optional integration helper. */
    private DemonicaContexts() {}

    /** Marks this thread as using a detached context when the optional runtime exists. */
    public static void secondaryCurrent() {
        if (PRESENT)
            SECONDARY.set(true);
    }

    /** Clears the thread's tag after restoring Minecraft's primary context. */
    public static void primaryCurrent() {
        if (PRESENT)
            SECONDARY.remove();
    }

    /**
     * Tests the tag without requiring the shader mod to be installed.
     *
     * @return true only when the optional runtime is present and this thread is tagged
     */
    public static boolean isSecondaryCurrent() {
        return PRESENT && SECONDARY.get();
    }
}
