package com.sbancuz.offscreen.api.widgets;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.sbancuz.offscreen.api.WindowState;

/**
 * Screen-owned input and layout state. This class has no Minecraft, OpenGL or scripting dependency. Coordinates passed
 * to its pointer methods are scaled GUI coordinates. A caller supplies drawing and clipboard services only from a live
 * client callback.
 */
public final class WidgetTree implements AutoCloseable {
    /**
     * Editing/navigation commands, independent of native key-code conventions.
     */
    public enum Command {
        /**
         * Move the caret one code point left.
         */
        LEFT,
        /**
         * Move the caret one code point right.
         */
        RIGHT,
        /**
         * Move to the beginning of the text.
         */
        HOME,
        /**
         * End.
         */
        END,
        /**
         * Remove the selected text or the preceding code point.
         */
        BACKSPACE,
        /**
         * Remove the selected text or the following code point.
         */
        DELETE,
        /**
         * S e l e c t_ a l l.
         */
        SELECT_ALL,
        /**
         * Copy selected text to the supplied clipboard.
         */
        COPY,
        /**
         * Cut.
         */
        CUT,
        /**
         * Insert clipboard text through the current validator.
         */
        PASTE,
        /**
         * Tab.
         */
        TAB,
        /**
         * Activate the focused control.
         */
        ENTER,
        /**
         * Up.
         */
        UP,
        /**
         * Move the list selection downward.
         */
        DOWN
    }

    /**
     * Rectangle used for ancestor clipping and pointer hit testing.
     *
     * @param x horizontal GUI coordinate
     * @param y vertical GUI coordinate
     * @param width width in the coordinate units of this declaration
     * @param height height in the coordinate units of this declaration
     */
    public record Rect(int x, int y, int width, int height) {
        /**
         * Tests whether this declaration contains the given child.
         *
         * @param px pointer x
         * @param py pointer y
         * @return whether the point is inside
         */
        public boolean contains(int px, int py) {
            return px >= x && py >= y && px < x + width && py < y + height;
        }

        /**
         * Computes the shared area of two clipping rectangles.
         *
         * @param other clipping boundary
         * @return intersection, possibly empty
         */
        public Rect intersect(Rect other) {
            int left = Math.max(x, other.x), top = Math.max(y, other.y);
            return new Rect(left, top, Math.max(0, Math.min(x + width, other.x + other.width) - left),
                    Math.max(0, Math.min(y + height, other.y + other.height) - top));
        }
    }

    /**
     * Caller-owned clipboard service.
     */
    public interface Clipboard {
        /**
         * Reads the current value from this exact retained owner.
         *
         * @return clipboard text, never null
         */
        String get();

        /**
         * Replaces a value through its existing type and lifecycle checks.
         *
         * @param text copied text
         */
        void set(String text);
    }

    /**
     * Drawing callback; the client bridge clips every call to the supplied rectangle.
     */
    @FunctionalInterface
    public interface Painter {
        /**
         * Sets the replacement drawing callback.
         *
         * @param widget live widget
         * @param bounds screen-space geometry
         * @param clip ancestor clip
         */
        void draw(Widget widget, Rect bounds, Rect clip);
    }

    /**
     * Window-owned typed scalar values.
     */
    private final WindowState state;
    /** Values of unbound controls belong to this screen, even when another screen reuses the same IDs. */
    private final WindowState localValues = new WindowState();
    /**
     * Root widget instances in drawing order.
     */
    private final List<Widget> roots = new ArrayList<>();
    /**
     * Live instances indexed by stable ID.
     */
    private final Map<String, Widget> widgets = new LinkedHashMap<>();
    /**
     * Currently focused widget, or null.
     */
    private Widget focus;
    /**
     * Active pointer drag target, or null.
     */
    private Widget dragging;
    /**
     * One-way disposal guard.
     */
    private boolean closed;
    /**
     * Height in the coordinate units of this declaration.
     */
    private int width = 1, height = 1;

    /**
     * Creates independent widget instances and checks all identities before initializing bindings.
     *
     * @param state window-owned values, not closed when this screen is removed
     * @param declarations immutable root declarations
     */
    public WidgetTree(WindowState state, List<WidgetSpec> declarations) {
        this.state = Objects.requireNonNull(state);
        for (WidgetSpec spec : List.copyOf(declarations))
            roots.add(create(spec, null));
        // Validate all defaults against a temporary copy first, avoiding partially initialized state.
        try (WindowState draft = new WindowState(); WindowState local = new WindowState()) {
            draft.initialize(state);
            for (Widget widget : widgets.values())
                (widget.spec.binding == null ? local : draft).initial(widget.key(), widget.spec.initial);
            state.initialize(draft);
            localValues.initialize(local);
        }
    }

    /**
     * Borrows this screen's window-owned store. Live widget references still expire with their screen.
     *
     * @return typed store shared by navigation entries in this exact window
     */
    public WindowState state() {
        check();
        return state;
    }

    /**
     * Creates one screen-local instance and checks its initial binding before installation.
     *
     * @param spec declaration
     * @param parent containing scroll panel
     * @return fresh instance
     */
    private Widget create(WidgetSpec spec, Widget parent) {
        if (widgets.containsKey(spec.id))
            throw new IllegalArgumentException("Duplicate widget ID: " + spec.id);
        Widget widget = new Widget(spec, parent);
        widgets.put(spec.id, widget);
        for (WidgetSpec child : spec.children)
            widget.children.add(create(child, widget));
        return widget;
    }

    /**
     * Checks this exact owner and its current lifecycle constraints.
     *
     * @return whether both this screen and its owning window are live
     */
    public boolean isOpen() {
        return !closed && state.isOpen();
    }

    /**
     * Rejects stale screen references before accessing their bindings.
     */
    private void check() {
        if (!isOpen())
            throw new IllegalStateException("Widget screen is disposed");
    }

    /**
     * Reads live widget bound to this exact screen.
     *
     * @param id stable identity
     * @return exact live widget
     * @throws IllegalArgumentException if absent
     */
    public Widget widget(String id) {
        check();
        Widget value = widgets.get(id);
        if (value == null)
            throw new IllegalArgumentException("Unknown widget: " + id);
        return value;
    }

    /**
     * Tests or returns this screen’s current keyboard focus.
     *
     * @return live focused widget, or null
     */
    public Widget focused() {
        check();
        return focus;
    }

    /**
     * Sets the callback for scaled layout dimensions.
     *
     * @param width scaled width
     * @param height scaled height
     */
    public void resize(int width, int height) {
        check();
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }

    /**
     * Reads live instances indexed by stable ID.
     *
     * @return detached list in authored focus order
     */
    public List<Widget> widgets() {
        check();
        return List.copyOf(widgets.values());
    }

    /**
     * Sets the replacement drawing callback.
     *
     * @param painter synchronous drawing callback
     */
    public void draw(Painter painter) {
        check();
        for (Widget widget : List.copyOf(widgets.values())) {
            if (!isOpen())
                return;
            if (widget.animation != null)
                widget.animation.update();
        }
        if (!isOpen())
            return;
        for (Widget root : roots)
            draw(root, painter);
    }

    /**
     * Sets the replacement drawing callback.
     *
     * @param widget subtree root
     * @param painter synchronous drawing callback
     */
    private void draw(Widget widget, Painter painter) {
        if (!widget.visible() || widget.effectiveOpacity() <= 0)
            return;
        Rect clip = widget.clip().intersect(widget.bounds());
        if (clip.width <= 0 || clip.height <= 0)
            return;
        painter.draw(widget, widget.bounds(), clip);
        for (Widget child : widget.children)
            draw(child, painter);
    }

    /**
     * Finds the topmost enabled control under a point, respecting ancestor clipping.
     *
     * @param x pointer x
     * @param y pointer y
     * @return topmost interactive widget or null
     */
    private Widget hit(int x, int y) {
        Widget found = null;
        for (Widget widget : widgets.values())
            if (widget.visible() && widget.enabled() && widget.effectiveOpacity() > 0 && widget.bounds().contains(x, y)
                    && widget.clip().contains(x, y))
                found = widget;
        return found;
    }

    /**
     * Focuses and activates one control. Left press is button zero.
     *
     * @param x pointer x
     * @param y pointer y
     * @param button legacy button index
     * @return whether a widget consumed the press
     */
    public boolean click(int x, int y, int button) {
        check();
        if (button != 0)
            return false;
        Widget target = hit(x, y);
        focus = target;
        dragging = null;
        if (target == null)
            return false;
        switch (target.spec.kind) {
            case CHECKBOX -> target.checked(!target.checked());
            case SLIDER -> {
                dragging = target;
                target.dragTo(x);
            }
            case TEXT_FIELD -> {
                target.cursor = target.text().length();
                target.anchor = target.cursor;
                dragging = target;
            }
            case LIST -> {
                int index = (y - target.bounds().y) / 16 + target.listOffset;
                if (index >= 0 && index < target.spec.choices.size())
                    target.selection(target.spec.choices.get(index));
            }
            case SCROLL -> {
            }
        }
        return true;
    }

    /**
     * Places the text cursor using the caller's actual font metrics, never an estimated fixed-width font.
     *
     * @param x pointer x
     * @param shift whether to retain the selection anchor
     * @param measure width of a complete text prefix
     */
    public void placeCursor(int x, boolean shift, java.util.function.ToIntFunction<String> measure) {
        check();
        if (focus == null || focus.spec.kind != WidgetSpec.Kind.TEXT_FIELD)
            return;
        String text = focus.text();
        int local = x - focus.bounds().x - 4, position = 0;
        while (position < text.length()) {
            int next = text.offsetByCodePoints(position, 1);
            int midpoint = (measure.applyAsInt(text.substring(0, position))
                    + measure.applyAsInt(text.substring(0, next))) / 2;
            if (local < midpoint)
                break;
            position = next;
        }
        focus.cursor = position;
        if (!shift)
            focus.anchor = position;
    }

    /**
     * Continues a slider or text-selection drag owned by this screen.
     *
     * @param x pointer x
     * @param y pointer y
     * @return whether an active control consumed dragging
     */
    public boolean drag(int x, int y) {
        check();
        if (dragging == null || !dragging.enabled() || !dragging.visible()) {
            dragging = null;
            return false;
        }
        if (dragging.spec.kind == WidgetSpec.Kind.SLIDER)
            dragging.dragTo(x);
        return true;
    }

    /**
     * Releases only resources still owned by this contribution.
     *
     * @return whether a widget had captured the press
     */
    public boolean release() {
        check();
        boolean captured = dragging != null;
        dragging = null;
        return captured;
    }

    /**
     * Reads signed wheel direction.
     *
     * @param x pointer x
     * @param y pointer y
     * @param steps signed wheel steps
     * @return whether consumed
     */
    public boolean scroll(int x, int y, int steps) {
        check();
        Widget target = hit(x, y);
        while (target != null) {
            if (target.spec.kind == WidgetSpec.Kind.LIST) {
                int max = Math.max(0, target.spec.choices.size() - Math.max(1, target.bounds().height / 16));
                target.listOffset = Math.max(0, Math.min(max, target.listOffset - steps));
                return true;
            }
            if (target.spec.kind == WidgetSpec.Kind.SCROLL) {
                target.number(target.number() - steps * 16d);
                return true;
            }
            target = target.parent;
        }
        return false;
    }

    /**
     * Inserts complete Unicode text into the focused field after applying its validation rule.
     *
     * @param value decoded Unicode text
     * @return whether the focused text field consumed it
     */
    public boolean text(String value) {
        check();
        if (focus == null || !focus.enabled() || !focus.visible() || focus.spec.kind != WidgetSpec.Kind.TEXT_FIELD)
            return false;
        focus.insert(Objects.requireNonNull(value));
        return true;
    }

    /**
     * Applies editing or focus navigation, preserving complete Unicode code points.
     *
     * @param command logical operation
     * @param shift whether selection extends from its anchor
     * @param clipboard client service
     * @return whether consumed
     */
    public boolean key(Command command, boolean shift, Clipboard clipboard) {
        check();
        if (command == Command.TAB) {
            List<Widget> order = widgets.values().stream()
                    .filter(w -> w.visible() && w.enabled() && w.spec.kind != WidgetSpec.Kind.SCROLL).toList();
            if (order.isEmpty())
                return false;
            int previous = order.indexOf(focus);
            int next = previous < 0
                    ? (shift ? order.size() - 1 : 0)
                    : Math.floorMod(previous + (shift ? -1 : 1), order.size());
            focus = order.get(next);
            revealFocus();
            return true;
        }
        Widget widget = focus;
        if (widget == null || !widget.enabled() || !widget.visible())
            return false;
        if (widget.spec.kind == WidgetSpec.Kind.CHECKBOX && command == Command.ENTER) {
            widget.checked(!widget.checked());
            return true;
        }
        if (widget.spec.kind == WidgetSpec.Kind.SLIDER && (command == Command.LEFT || command == Command.RIGHT)) {
            widget.number(widget.number() + (command == Command.LEFT ? -widget.spec.step : widget.spec.step));
            return true;
        }
        if (widget.spec.kind == WidgetSpec.Kind.LIST && (command == Command.UP || command == Command.DOWN)) {
            if (widget.spec.choices.isEmpty())
                return true;
            int i = widget.spec.choices.indexOf(widget.selection());
            i = Math.max(0, Math.min(widget.spec.choices.size() - 1, i + (command == Command.UP ? -1 : 1)));
            widget.selection(widget.spec.choices.get(i));
            return true;
        }
        if (widget.spec.kind != WidgetSpec.Kind.TEXT_FIELD)
            return false;
        String text = widget.text();
        widget.normalizeSelection();
        int low = Math.min(widget.cursor, widget.anchor), high = Math.max(widget.cursor, widget.anchor);
        switch (command) {
            case SELECT_ALL -> {
                widget.anchor = 0;
                widget.cursor = text.length();
            }
            case COPY -> clipboard.set(text.substring(low, high));
            case CUT -> {
                clipboard.set(text.substring(low, high));
                widget.insert("");
            }
            case PASTE -> widget.insert(clipboard.get());
            case LEFT, RIGHT, HOME, END -> {
                if (command == Command.HOME)
                    widget.cursor = 0;
                else if (command == Command.END)
                    widget.cursor = text.length();
                else if (!shift && low != high)
                    widget.cursor = command == Command.LEFT ? low : high;
                else if (command == Command.LEFT && widget.cursor > 0)
                    widget.cursor = text.offsetByCodePoints(widget.cursor, -1);
                else if (command == Command.RIGHT && widget.cursor < text.length())
                    widget.cursor = text.offsetByCodePoints(widget.cursor, 1);
                if (!shift)
                    widget.anchor = widget.cursor;
            }
            case BACKSPACE, DELETE -> {
                if (low == high) {
                    if (command == Command.BACKSPACE && low > 0)
                        widget.anchor = text.offsetByCodePoints(low, -1);
                    if (command == Command.DELETE && high < text.length())
                        widget.anchor = text.offsetByCodePoints(high, 1);
                }
                widget.insert("");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Scrolls containing panels only when keyboard traversal selects a control outside their viewport. */
    private void revealFocus() {
        if (focus == null)
            return;
        for (Widget parent = focus.parent; parent != null; parent = parent.parent) {
            if (parent.spec.kind != WidgetSpec.Kind.SCROLL)
                continue;
            Rect target = focus.bounds(), viewport = parent.bounds();
            int delta = target.y < viewport.y
                    ? target.y - viewport.y
                    : Math.max(0, target.y + target.height - viewport.y - viewport.height);
            if (delta != 0)
                parent.number(parent.number() + delta);
            if (!isOpen())
                return;
        }
    }

    /**
     * Expires every runtime widget while retaining the owning window's values.
     */
    @Override
    public void close() {
        if (closed)
            return;
        for (Widget widget : List.copyOf(widgets.values()))
            if (widget.animation != null)
                widget.animation.close();
        closed = true;
        focus = null;
        dragging = null;
        localValues.close();
    }

    /**
     * One screen's live control. Holding this object after screen disposal is an error.
     */
    public final class Widget {
        /**
         * Tests this exact screen's lifetime without borrowing a value or throwing during teardown.
         *
         * @return whether this widget still belongs to a live screen and window
         */
        public boolean isOpen() {
            return WidgetTree.this.isOpen();
        }

        /**
         * Immutable declaration from which this live instance was created.
         */
        private final WidgetSpec spec;
        /**
         * Containing scroll panel, or null.
         */
        private final Widget parent;
        /**
         * Relative child declarations.
         */
        private final List<Widget> children = new ArrayList<>();
        /**
         * Local enable and visibility flags; effective state also includes ancestors.
         */
        private boolean enabled = true, visible = true;
        /**
         * UTF-16 cursor/selection positions and the first visible list row.
         */
        private int cursor, anchor, listOffset;
        /** Independent live geometry; reusable declarations remain immutable. */
        private double visualX, visualY, visualWidth, visualHeight, visualOpacity = 1, red = 255, green = 255,
                blue = 255;
        /** Lazy independent per-element timeline owner. */
        private com.sbancuz.offscreen.api.animation.Animator animation;
        /**
         * Returns this exact element's animation owner, including scroll panels and nested children.
         *
         * @return screen-instance-owned animator, invalidated on disposal
         */
        public com.sbancuz.offscreen.api.animation.Animator animations() {
            check();
            if (animation == null)
                animation = new com.sbancuz.offscreen.api.animation.Animator(
                        new com.sbancuz.offscreen.api.animation.AnimationTarget() {
                            @Override
                            public boolean alive() {
                                return isOpen();
                            }

                            @Override
                            public boolean supports(com.sbancuz.offscreen.api.animation.Channel channel) {
                                return channel != com.sbancuz.offscreen.api.animation.Channel.EFFECT_PROGRESS
                                        && channel != com.sbancuz.offscreen.api.animation.Channel.ROTATION
                                        && channel != com.sbancuz.offscreen.api.animation.Channel.SCALE_X
                                        && channel != com.sbancuz.offscreen.api.animation.Channel.SCALE_Y;
                            }

                            @Override
                            public double read(com.sbancuz.offscreen.api.animation.Channel channel) {
                                check();
                                return switch (channel) {
                                    case X -> visualX;
                                    case Y -> visualY;
                                    case WIDTH -> visualWidth;
                                    case HEIGHT -> visualHeight;
                                    case OPACITY -> visualOpacity;
                                    case RED -> red;
                                    case GREEN -> green;
                                    case BLUE -> blue;
                                    case EFFECT_PROGRESS, ROTATION, SCALE_X, SCALE_Y ->
                                        throw new IllegalArgumentException(
                                                "Use an AnimatedElement render layer for per-element shader effects");
                                };
                            }

                            @Override
                            public void write(com.sbancuz.offscreen.api.animation.Channel channel, double value) {
                                check();
                                if (!Double.isFinite(value))
                                    throw new IllegalArgumentException("Widget animation value is non-finite");
                                switch (channel) {
                                    case X -> visualX = value;
                                    case Y -> visualY = value;
                                    case WIDTH -> visualWidth = Math.max(1, value);
                                    case HEIGHT -> visualHeight = Math.max(1, value);
                                    case OPACITY -> visualOpacity = Math.max(0, Math.min(1, value));
                                    case RED -> red = Math.max(0, Math.min(255, value));
                                    case GREEN -> green = Math.max(0, Math.min(255, value));
                                    case BLUE -> blue = Math.max(0, Math.min(255, value));
                                    case EFFECT_PROGRESS, ROTATION, SCALE_X, SCALE_Y ->
                                        throw new IllegalArgumentException(
                                                "Use an AnimatedElement render layer for per-element shader effects");
                                }
                            }
                        });
            return animation;
        }

        /**
         * Computes inherited opacity without sharing live values between windows.
         *
         * @return combined visibility opacity of this element and its ancestors
         */
        public double effectiveOpacity() {
            check();
            return visualOpacity * (parent == null ? 1 : parent.effectiveOpacity());
        }

        /**
         * Applies independent element/ancestor tint and opacity to an existing painter's color.
         *
         * @param argb original control color
         * @return modulated ARGB; zero opacity means the draw is skipped by the tree
         */
        public int paintColor(int argb) {
            check();
            double r = (argb >>> 16) & 255, g = (argb >>> 8) & 255, b = argb & 255,
                    a = ((argb >>> 24) & 255) * effectiveOpacity();
            for (Widget widget = this; widget != null; widget = widget.parent) {
                r *= widget.red / 255;
                g *= widget.green / 255;
                b *= widget.blue / 255;
            }
            return (Math.max(a > 0 ? 1 : 0, (int) Math.round(a)) << 24) | ((int) Math.round(r) << 16)
                    | ((int) Math.round(g) << 8) | (int) Math.round(b);
        }

        /**
         * Retains the exact live widget belonging to its screen.
         *
         * @param spec declaration
         * @param parent containing panel
         */
        private Widget(WidgetSpec spec, Widget parent) {
            this.spec = spec;
            this.parent = parent;
            visualX = spec.x;
            visualY = spec.y;
            visualWidth = spec.width;
            visualHeight = spec.height;
        }

        /**
         * Reads stable identifier.
         *
         * @return stable screen-local identity
         */
        public String id() {
            check();
            return spec.id;
        }

        /**
         * Returns the immutable declaration for this instance.
         *
         * @return immutable declaration
         */
        public WidgetSpec spec() {
            check();
            return spec;
        }

        /**
         * Resolves the value key within the selected scalar store.
         *
         * @return explicit binding or stable ID
         */
        private String key() {
            return spec.binding == null ? spec.id : spec.binding;
        }

        /**
         * Selects screen-local storage unless the declaration explicitly binds a window-owned value.
         *
         * @return exact scalar store for this control's value
         */
        private WindowState values() {
            return spec.binding == null ? localValues : state;
        }

        /**
         * Reads window-owned typed scalar values.
         *
         * @return window-owned state
         */
        public WindowState state() {
            check();
            return state;
        }

        /**
         * Tests or returns this screen’s current keyboard focus.
         *
         * @return whether this instance owns keyboard focus
         */
        public boolean focused() {
            check();
            return focus == this;
        }

        /**
         * Controls whether this instance accepts input.
         *
         * @return whether this control and all ancestors accept input
         */
        public boolean enabled() {
            check();
            return enabled && (parent == null || parent.enabled());
        }

        /**
         * Controls whether this instance accepts input.
         *
         * @param value new local enabled state
         */
        public void enabled(boolean value) {
            check();
            enabled = value;
            if (!value && focus != null && !focus.enabled())
                focus = null;
            if (!value && dragging != null && !dragging.enabled())
                dragging = null;
        }

        /**
         * Controls whether this instance draws or accepts input.
         *
         * @return whether this control and its ancestors are visible
         */
        public boolean visible() {
            check();
            return visible && (parent == null || parent.visible());
        }

        /**
         * Controls whether this instance draws or accepts input.
         *
         * @param value new local visibility
         */
        public void visible(boolean value) {
            check();
            visible = value;
            if (!value && focus != null && !focus.visible())
                focus = null;
            if (!value && dragging != null && !dragging.visible())
                dragging = null;
        }

        /**
         * Reads this screen’s current editable text.
         *
         * @return current text
         */
        public String text() {
            check();
            return values().text(key());
        }

        /**
         * Applies complete text only when its length and validator accept it.
         *
         * @param value new text
         * @return whether accepted
         */
        public boolean text(String value) {
            check();
            Objects.requireNonNull(value);
            if (spec.kind != WidgetSpec.Kind.TEXT_FIELD)
                throw new IllegalStateException("Not a text field");
            if (value.codePointCount(0, value.length()) > spec.maxLength || !spec.validator.test(value))
                return false;
            String before = text();
            values().text(key(), value);
            normalizeSelection();
            if (!before.equals(value))
                spec.changed.accept(this);
            return true;
        }

        /**
         * Reads this instance’s current checkbox value.
         *
         * @return checkbox value
         */
        public boolean checked() {
            check();
            return values().flag(key());
        }

        /**
         * Sets this checkbox’s bound value and sends its change callback.
         *
         * @param value checkbox value
         */
        public void checked(boolean value) {
            check();
            boolean before = checked();
            values().flag(key(), value);
            if (before != value)
                spec.changed.accept(this);
        }

        /**
         * Reads this instance’s current slider or scroll value.
         *
         * @return numeric slider or scroll value
         */
        public double number() {
            check();
            return values().number(key());
        }

        /**
         * Sets a slider value or scroll offset, then notifies its callback only if the value changed.
         *
         * @param value finite numeric value, clamped to control bounds
         */
        public void number(double value) {
            check();
            if (!Double.isFinite(value))
                throw new IllegalArgumentException("Widget value must be finite");
            if (spec.kind == WidgetSpec.Kind.SLIDER) {
                value = Math.max(spec.minimum, Math.min(spec.maximum, value));
                double steps = (value - spec.minimum) / spec.step;
                // A step smaller than the current floating-point resolution must not turn into infinity.
                if (Double.isFinite(steps))
                    value = Math.max(spec.minimum, Math.min(spec.maximum, spec.minimum + Math.rint(steps) * spec.step));
            } else if (spec.kind == WidgetSpec.Kind.SCROLL) {
                int bottom = children.stream().mapToInt(w -> (int) Math.round(w.visualY + w.visualHeight)).max()
                        .orElse(0);
                value = Math.max(0, Math.min(Math.max(0, bottom - visualHeight), value));
            } else
                throw new IllegalStateException("Not a numeric control");
            double before = number();
            values().number(key(), value);
            if (before != value)
                spec.changed.accept(this);
        }

        /**
         * Reads this instance’s selected list choice.
         *
         * @return selected stable list value, or empty text
         */
        public String selection() {
            check();
            return values().text(key());
        }

        /**
         * Selects an existing list choice and sends its change callback.
         *
         * @param value list choice or empty text
         */
        public void selection(String value) {
            check();
            if (!value.isEmpty() && !spec.choices.contains(value))
                throw new IllegalArgumentException("Unknown list value");
            String before = selection();
            values().text(key(), value);
            int selected = spec.choices.indexOf(value);
            if (selected >= 0) {
                int rows = Math.max(1, bounds().height / 12);
                listOffset = Math.max(0, Math.min(Math.max(0, spec.choices.size() - rows),
                        selected < listOffset ? selected : Math.max(listOffset, selected - rows + 1)));
            }
            if (!before.equals(value))
                spec.changed.accept(this);
        }

        /**
         * Returns the first list row currently inside its viewport.
         *
         * @return first displayed list entry
         */
        public int listOffset() {
            check();
            return listOffset;
        }

        /**
         * Returns the insertion position after repairing externally changed text.
         *
         * @return UTF-16 cursor position, never inside a surrogate pair
         */
        public int cursor() {
            check();
            normalizeSelection();
            return cursor;
        }

        /**
         * Returns the other end of this field’s text selection.
         *
         * @return UTF-16 selection anchor
         */
        public int anchor() {
            check();
            normalizeSelection();
            return anchor;
        }

        /**
         * Reads screen-space widget rectangle.
         *
         * @return absolute screen-space geometry after ancestor scrolling
         */
        public Rect bounds() {
            check();
            if (parent == null)
                return new Rect((int) Math.round(visualX), (int) Math.round(visualY), (int) Math.round(visualWidth),
                        (int) Math.round(visualHeight));
            Rect p = parent.bounds();
            return new Rect(p.x + (int) Math.round(visualX), p.y + (int) Math.round(visualY) - (int) parent.number(),
                    (int) Math.round(visualWidth), (int) Math.round(visualHeight));
        }

        /**
         * Reads ancestor clipping rectangle.
         *
         * @return screen and ancestor clipping boundary
         */
        public Rect clip() {
            check();
            Rect result = new Rect(0, 0, width, height);
            for (Widget p = parent; p != null; p = p.parent)
                result = result.intersect(p.bounds());
            return result;
        }

        /**
         * Converts a horizontal pointer position into a bounded slider value.
         *
         * @param x absolute pointer x
         */
        private void dragTo(int x) {
            Rect r = bounds();
            number(spec.minimum + (spec.maximum - spec.minimum) * (x - r.x) / (double) Math.max(1, r.width - 1));
        }

        /**
         * Repairs cursor positions after an external bound text replacement.
         */
        private void normalizeSelection() {
            String value = text();
            cursor = boundary(value, cursor);
            anchor = boundary(value, anchor);
        }

        /**
         * Moves a UTF-16 insertion position out of a surrogate pair.
         *
         * @param text complete input
         * @param position raw position
         * @return preceding code-point boundary
         */
        private int boundary(String text, int position) {
            position = Math.max(0, Math.min(text.length(), position));
            if (position > 0 && position < text.length() && Character.isLowSurrogate(text.charAt(position))
                    && Character.isHighSurrogate(text.charAt(position - 1)))
                position--;
            return position;
        }

        /**
         * Updates insert.
         *
         * @param addition decoded replacement for the current selection
         */
        private void insert(String addition) {
            normalizeSelection();
            String current = text();
            int start = Math.min(cursor, anchor), end = Math.max(cursor, anchor);
            // Text fields are single-line; ignore control characters, preserve complete Unicode code points.
            addition = addition.codePoints().filter(c -> !Character.isISOControl(c))
                    .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
            String next = current.substring(0, start) + addition + current.substring(end);
            if (text(next)) {
                cursor = start + addition.length();
                anchor = cursor;
            }
        }
    }
}
