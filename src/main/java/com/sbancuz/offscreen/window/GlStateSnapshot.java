package com.sbancuz.offscreen.window;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.renderer.GlStateManager;

/**
 * Saves and restores Minecraft's Java-side {@link GlStateManager} cache.
 *
 * <p>
 * Minecraft remembers values such as the current blend mode to avoid redundant OpenGL calls. Restoring driver state
 * with glPopAttrib does not update those Java fields. This companion snapshot puts the remembered values back too,
 * preventing later game rendering from skipping a needed state change.
 *
 * <p>
 * This class does not query or restore the OpenGL driver itself. The renderer handles that separately. Capture and
 * restore on the same client thread around one action; each instance holds only one saved set of values.
 */
public final class GlStateSnapshot {
    /** Allocates saved-value slots for the already-discovered Java GL cache fields. */
    public GlStateSnapshot() {}

    /**
     * A mutable primitive cache field and the object that contains it.
     *
     * @param owner containing nested cache object, or null for a static field
     * @param field accessible field discovered during class initialization
     */
    private record Slot(Object owner, Field field) {
    }
    /** Stable field layout collected once from Minecraft's cache object graph. */
    private static final List<Slot> SLOTS = collect();
    /** Boxed primitive values captured for this renderer's current frame. */
    private final Object[] values = new Object[SLOTS.size()];

    /**
     * Discovers the cache layout beginning with GlStateManager's static fields.
     *
     * @return immutable ordered list whose indices match snapshot value arrays
     */
    private static List<Slot> collect() {
        List<Slot> slots = new ArrayList<>();
        collect(slots, null, GlStateManager.class);
        return List.copyOf(slots);
    }

    /**
     * Visits mutable primitives in the known nested GlStateManager cache classes. It deliberately does not traverse
     * arbitrary foreign objects or primitive arrays. The known cache layout is expected to be acyclic and to retain its
     * object identities.
     *
     * @param slots destination list in discovery order
     * @param owner nested cache instance, or null for static root fields
     * @param type class whose declared fields should be inspected
     * @throws IllegalStateException if a discovered field cannot be read
     */
    private static void collect(List<Slot> slots, Object owner, Class<?> type) {
        for (Field field : type.getDeclaredFields()) {
            // At the root inspect static fields; within a cache object inspect instance fields.
            if (Modifier.isStatic(field.getModifiers()) != (owner == null))
                continue;
            field.setAccessible(true);
            try {
                if (field.getType().isPrimitive() && !Modifier.isFinal(field.getModifiers()))
                    slots.add(new Slot(owner, field));
                else {
                    Object child = field.get(owner);
                    if (child == null)
                        continue;
                    // Texture-unit caches are arrays of nested cache objects. Follow
                    // their entries, while leaving unrelated objects and constants alone.
                    if (child.getClass().isArray() && !child.getClass().getComponentType().isPrimitive()) {
                        for (int i = 0; i < Array.getLength(child); i++) {
                            Object value = Array.get(child, i);
                            if (value != null && value.getClass().getEnclosingClass() == GlStateManager.class)
                                collect(slots, value, value.getClass());
                        }
                    } else if (child.getClass().getEnclosingClass() == GlStateManager.class)
                        collect(slots, child, child.getClass());
                }
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException(failure);
            }
        }
    }

    /**
     * Copies current primitive cache values into this snapshot, replacing any old values.
     *
     * @throws IllegalStateException if reflective field access fails
     */
    public void capture() {
        try {
            for (int i = 0; i < values.length; i++)
                values[i] = SLOTS.get(i).field().get(SLOTS.get(i).owner());
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * Writes the last captured values back without making any OpenGL calls. Must follow capture; restoring an
     * uninitialized snapshot is invalid.
     *
     * @throws IllegalStateException if reflective field access fails
     */
    public void restore() {
        try {
            for (int i = 0; i < values.length; i++)
                SLOTS.get(i).field().set(SLOTS.get(i).owner(), values[i]);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
