package com.sbancuz.offscreen.api.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Describes a control's initial values and callbacks without creating a live screen.
 *
 * <p>
 * Reuse a declaration to open several screens with independent controls. Each screen creates fresh live instances from
 * it. The declaration itself cannot be changed in place, but mutable data captured by callbacks remains shared unless
 * your code separates it.
 */
public final class WidgetSpec {
    /**
     * Supported controls. All geometry is in Minecraft GUI units.
     */
    public enum Kind {
        /**
         * T e x t_ f i e l d.
         */
        TEXT_FIELD,
        /**
         * Bounded numeric value.
         */
        SLIDER,
        /**
         * Boolean on/off control.
         */
        CHECKBOX,
        /**
         * Selectable list of named values.
         */
        LIST,
        /**
         * Mouse-wheel movement or a scroll container.
         */
        SCROLL
    }
    /**
     * Stable widget identity within a screen.
     */
    public final String id;
    /**
     * Optional window-state binding; null keeps the value local to each screen instance.
     */
    public final String binding;
    /**
     * Control category.
     */
    public final Kind kind;
    /**
     * Geometry relative to the containing panel.
     */
    public final int x, y, width, height;
    /**
     * Initial scalar value.
     */
    public final Object initial;
    /**
     * Slider bounds and positive step.
     */
    public final double minimum, maximum, step;
    /**
     * Text length limit in Unicode code points.
     */
    public final int maxLength;
    /**
     * Visible label or hint.
     */
    public final String label;
    /**
     * Detached list choices, also used as stable selection values.
     */
    public final List<String> choices;
    /**
     * Scroll panel children, with relative positions.
     */
    public final List<WidgetSpec> children;
    /**
     * Text acceptance rule.
     */
    public final Predicate<String> validator;
    /**
     * Synchronous client-thread change callback.
     */
    public final Consumer<WidgetTree.Widget> changed;

    /**
     * Freezes a validated builder.
     *
     * @param builder complete declaration
     */
    private WidgetSpec(Builder builder) {
        id = builder.id;
        binding = builder.binding;
        kind = builder.kind;
        x = builder.x;
        y = builder.y;
        width = builder.width;
        height = builder.height;
        initial = builder.initial;
        minimum = builder.minimum;
        maximum = builder.maximum;
        step = builder.step;
        maxLength = builder.maxLength;
        label = builder.label;
        choices = List.copyOf(builder.choices);
        children = List.copyOf(builder.children);
        validator = builder.validator;
        changed = builder.changed;
    }

    /**
     * Starts a declaration without allocating a screen, Minecraft classes or native resources.
     *
     * @param kind control category
     * @param id nonblank stable identity
     * @param x left edge
     * @param y top edge
     * @param width positive width
     * @param height positive height
     * @return reusable authoring builder
     */
    public static Builder widget(Kind kind, String id, int x, int y, int width, int height) {
        return new Builder(kind, id, x, y, width, height);
    }

    /**
     * Mutable authoring options. Building creates a detached immutable declaration.
     */
    public static final class Builder {
        /**
         * Control or event category.
         */
        private final Kind kind;
        /**
         * Stable identifier.
         */
        private final String id;
        /**
         * Height in the coordinate units of this declaration.
         */
        private final int x, y, width, height;
        /**
         * Stable scalar or action binding.
         */
        private String binding;
        /**
         * Initial scalar value.
         */
        private Object initial;
        /**
         * Positive slider increment.
         */
        private double minimum = 0, maximum = 1, step = 0.01;
        /**
         * Text length limit in Unicode code points.
         */
        private int maxLength = 256;
        /**
         * Authored label, or empty when absent.
         */
        private String label = "";
        /**
         * Immutable selectable values.
         */
        private List<String> choices = List.of();
        /**
         * Relative child declarations.
         */
        private List<WidgetSpec> children = List.of();
        /**
         * Text acceptance rule.
         */
        private Predicate<String> validator = value -> true;
        /**
         * Accepted-change callback, or null.
         */
        private Consumer<WidgetTree.Widget> changed = value -> {};

        /**
         * Retains geometry and chooses a type-correct default value.
         *
         * @param kind category
         * @param id stable identity
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         */
        private Builder(Kind kind, String id, int x, int y, int width, int height) {
            this.kind = Objects.requireNonNull(kind);
            this.id = Objects.requireNonNull(id);
            if (id.isBlank() || width <= 0 || height <= 0)
                throw new IllegalArgumentException("Widget identity and dimensions are required");
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            initial = switch (kind) {
                case TEXT_FIELD, LIST -> "";
                case CHECKBOX -> false;
                case SLIDER, SCROLL -> 0d;
            };
        }

        /**
         * Connects this control to a named value in its own window.
         *
         * @param key explicit shared state key
         * @return this builder
         */
        public Builder bind(String key) {
            binding = Objects.requireNonNull(key);
            return this;
        }

        /**
         * Chooses the default value used when this binding is first created.
         *
         * @param value initial scalar value
         * @return this builder
         */
        public Builder initial(Object value) {
            initial = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Sets the visible label or hint.
         *
         * @param value visible label or text hint
         * @return this builder
         */
        public Builder label(String value) {
            label = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Reads immutable selectable values.
         *
         * @param values detached list choices
         * @return this builder
         */
        public Builder choices(List<String> values) {
            choices = List.copyOf(values);
            return this;
        }

        /**
         * Reads relative child declarations.
         *
         * @param values immutable child declarations
         * @return this builder
         */
        public Builder children(List<WidgetSpec> values) {
            children = List.copyOf(values);
            return this;
        }

        /**
         * Limits editable text by complete Unicode code points.
         *
         * @param value maximum code-point length
         * @return this builder
         */
        public Builder maxLength(int value) {
            if (value < 0)
                throw new IllegalArgumentException("Negative text limit");
            maxLength = value;
            return this;
        }

        /**
         * Sets the acceptance rule checked before text changes.
         *
         * @param predicate synchronous acceptance rule
         * @return this builder
         */
        public Builder validate(Predicate<String> predicate) {
            validator = Objects.requireNonNull(predicate);
            return this;
        }

        /**
         * Sets the callback for accepted value changes.
         *
         * @param callback synchronous live-instance callback
         * @return this builder
         */
        public Builder changed(Consumer<WidgetTree.Widget> callback) {
            changed = Objects.requireNonNull(callback);
            return this;
        }

        /**
         * Sets numeric slider bounds; out-of-range interaction is clamped.
         *
         * @param minimum finite lower bound
         * @param maximum finite upper bound, greater than minimum
         * @param step finite positive increment
         * @return this builder
         */
        public Builder range(double minimum, double maximum, double step) {
            if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || !Double.isFinite(maximum - minimum)
                    || !Double.isFinite(step) || maximum <= minimum || step <= 0)
                throw new IllegalArgumentException("Invalid slider range");
            this.minimum = minimum;
            this.maximum = maximum;
            this.step = step;
            return this;
        }

        /**
         * Validates type-specific defaults and takes an immutable snapshot.
         *
         * @return declaration safe to reuse for several windows
         */
        public WidgetSpec build() {
            boolean valid = switch (kind) {
                case TEXT_FIELD -> initial instanceof String text && text.codePointCount(0, text.length()) <= maxLength
                        && validator.test(text);
                case LIST -> initial instanceof String text && (text.isEmpty() || choices.contains(text));
                case CHECKBOX -> initial instanceof Boolean;
                case SLIDER -> initial instanceof Double number && Double.isFinite(number) && number >= minimum
                        && number <= maximum;
                case SCROLL -> initial instanceof Double number && Double.isFinite(number) && number >= 0;
            };
            if (!valid || (kind != Kind.SCROLL && !children.isEmpty()))
                throw new IllegalArgumentException("Invalid default or children for " + id);
            if (choices.stream().distinct().count() != choices.size())
                throw new IllegalArgumentException("List values must be unique");
            return new WidgetSpec(this);
        }
    }
}
