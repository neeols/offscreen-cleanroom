package com.sbancuz.offscreen.api.widgets;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.api.OffscreenAPI;
import com.sbancuz.offscreen.integration.vanilla.VanillaUI;
import com.sbancuz.offscreen.window.Window;
import com.sbancuz.offscreen.window.input.KeyEvent;

import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.opengl.GL11;

/**
 * Client-only bridge from shared widget instances to Minecraft's font, clipboard and hosted input.
 */
public class WidgetScreen extends GuiScreen {
    /**
     * Exact owner of this contribution.
     */
    private final Window owner;
    /**
     * Live instances indexed by stable ID.
     */
    private final WidgetTree widgets;
    /**
     * Text offsets.
     */
    private final Map<WidgetTree.Widget, Integer> textOffsets = new IdentityHashMap<>();
    /**
     * One-way callback lifetime guard.
     */
    private boolean disposed;

    /**
     * Constructs a fresh screen sharing only its owner's named state.
     *
     * @param owner exact containing window
     * @param declarations immutable widget declarations
     */
    public WidgetScreen(Window owner, List<WidgetSpec> declarations) {
        this(owner, owner.getState(), declarations);
    }

    /**
     * Uses a supplied owner state for a specialized hosted adapter.
     *
     * @param owner containing window, or null for a specialized adapter without a native owner
     * @param values independent owner values
     * @param declarations immutable root controls
     */
    protected WidgetScreen(Window owner, com.sbancuz.offscreen.api.WindowState values, List<WidgetSpec> declarations) {
        this.owner = owner;
        widgets = new WidgetTree(values, declarations);
    }

    /**
     * Reads live instances indexed by stable ID.
     *
     * @return this screen's live widget instances
     */
    public WidgetTree widgets() {
        return widgets;
    }

    /**
     * Creates the client adapter that routes native input to this screen’s live widgets.
     *
     * @return adapter delivering complete Unicode text and physical input
     */
    public HostUI adapter() {
        return new Adapter(this);
    }

    /**
     * Opens a widget screen and cleans partial native output if installation fails.
     *
     * @param title desktop title
     * @param width positive logical width
     * @param height positive logical height
     * @param declarations reusable widget declarations
     * @return caller-owned native window
     */
    public static Window open(String title, int width, int height, List<WidgetSpec> declarations) {
        if (width <= 0 || height <= 0)
            throw new IllegalArgumentException("Window dimensions must be positive");
        Window window = new Window(java.util.Objects.requireNonNull(title));
        try {
            WidgetScreen screen = new WidgetScreen(window, declarations);
            window.setUI(screen.adapter());
            window.resize(width, height);
            return window;
        } catch (RuntimeException | Error failure) {
            OffscreenAPI.close(window);
            throw failure;
        }
    }

    /**
     * Restores layout without recreating text, focus or scroll state.
     */
    @Override
    public void initGui() {
        widgets.resize(width, height);
    }

    /**
     * Draws the screen's controls with resource-pack-aware text and clipping.
     *
     * @param x pointer x
     * @param y pointer y
     * @param partial interpolation fraction
     */
    @Override
    public void drawScreen(int x, int y, float partial) {
        widgets.draw(this::paint);
        super.drawScreen(x, y, partial);
    }

    /**
     * Paints one control inside both ancestor and previously installed scissor boundaries.
     *
     * @param widget live control
     * @param bounds absolute control geometry
     * @param clip ancestor clipping
     */
    private void paint(WidgetTree.Widget widget, WidgetTree.Rect bounds, WidgetTree.Rect clip) {
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        double sx = viewport[2] / (double) Math.max(1, width), sy = viewport[3] / (double) Math.max(1, height);
        int left = viewport[0] + (int) Math.floor(clip.x() * sx),
                bottom = viewport[1] + viewport[3] - (int) Math.ceil((clip.y() + clip.height()) * sy);
        int right = viewport[0] + (int) Math.ceil((clip.x() + clip.width()) * sx),
                top = viewport[1] + viewport[3] - (int) Math.floor(clip.y() * sy);
        if (GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)) {
            int[] previous = new int[4];
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, previous);
            left = Math.max(left, previous[0]);
            bottom = Math.max(bottom, previous[1]);
            right = Math.min(right, previous[0] + previous[2]);
            top = Math.min(top, previous[1] + previous[3]);
        }
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        try {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(left, bottom, Math.max(0, right - left), Math.max(0, top - bottom));
            int x = bounds.x(), y = bounds.y(), w = bounds.width(), h = bounds.height();
            int edge = widget.focused() ? widget.paintColor(0xFF82C8FF) : widget.paintColor(0xFF526274),
                    ink = widget.enabled() ? widget.paintColor(0xFFFFFFFF) : widget.paintColor(0xFF87909C);
            drawRect(x, y, x + w, y + h, edge);
            drawRect(x + 1, y + 1, x + w - 1, y + h - 1, widget.paintColor(0xFF18202B));
            switch (widget.spec().kind) {
                case TEXT_FIELD -> {
                    String text = widget.text();
                    int cursor = widget.cursor();
                    int offset = textOffsets.getOrDefault(widget, 0),
                            caret = fontRenderer.getStringWidth(text.substring(0, cursor));
                    if (widget.focused())
                        offset = Math.max(0, Math.min(Math.max(offset, caret - w + 10), caret));
                    textOffsets.put(widget, offset);
                    // Further clip text/caret to the actual input's interior.
                    int innerLeft = Math.max(left, viewport[0] + (int) Math.ceil((x + 3) * sx));
                    int innerRight = Math.min(right, viewport[0] + (int) Math.floor((x + w - 3) * sx));
                    GL11.glScissor(innerLeft, bottom, Math.max(0, innerRight - innerLeft), Math.max(0, top - bottom));
                    int low = Math.min(cursor, widget.anchor()), high = Math.max(cursor, widget.anchor());
                    if (widget.focused() && low != high) {
                        int a = fontRenderer.getStringWidth(text.substring(0, low)),
                                b = fontRenderer.getStringWidth(text.substring(0, high));
                        drawRect(x + 4 + a - offset, y + 3, x + 4 + b - offset, y + h - 3,
                                widget.paintColor(0xAA367ABC));
                    }
                    fontRenderer.drawString(text.isEmpty() ? widget.spec().label : text, x + 4 - offset,
                            y + (h - fontRenderer.FONT_HEIGHT) / 2,
                            text.isEmpty() ? widget.paintColor(0xFF87909C) : ink, false);
                    if (widget.focused())
                        drawRect(x + 4 + caret - offset, y + 3, x + 5 + caret - offset, y + h - 3, ink);
                }
                case CHECKBOX -> {
                    int size = Math.min(h - 4, 12);
                    drawRect(x + 3, y + 3, x + 3 + size, y + 3 + size,
                            widget.checked() ? widget.paintColor(0xFF5FC680) : widget.paintColor(0xFF526274));
                    fontRenderer.drawString(widget.spec().label, x + size + 8, y + (h - fontRenderer.FONT_HEIGHT) / 2,
                            ink, false);
                }
                case SLIDER -> {
                    double fraction = Math.max(0, Math.min(1, (widget.number() - widget.spec().minimum)
                            / (widget.spec().maximum - widget.spec().minimum)));
                    int handle = x + 2 + (int) ((w - 6) * fraction);
                    drawRect(handle, y + 2, handle + 3, y + h - 2, widget.paintColor(0xFF82C8FF));
                    fontRenderer.drawString(widget.spec().label + " " + widget.number(), x + 4,
                            y + (h - fontRenderer.FONT_HEIGHT) / 2, ink, false);
                }
                case LIST -> {
                    for (int index = widget.listOffset(); index < widget.spec().choices.size()
                            && (index - widget.listOffset()) * 16 < h; index++) {
                        String choice = widget.spec().choices.get(index);
                        int row = y + (index - widget.listOffset()) * 16;
                        if (choice.equals(widget.selection()))
                            drawRect(x + 1, row + 1, x + w - 1, Math.min(y + h - 1, row + 16),
                                    widget.paintColor(0xFF315677));
                        fontRenderer.drawString(choice, x + 4, row + 4, ink, false);
                    }
                }
                case SCROLL -> {
                }
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    /**
     * Uses the displayed horizontal text offset when positioning a cursor.
     *
     * @param x absolute pointer x
     * @param extend whether to retain the selection anchor
     */
    public void placeCursor(int x, boolean extend) {
        WidgetTree.Widget focused = widgets.focused();
        int offset = focused == null ? 0 : textOffsets.getOrDefault(focused, 0);
        widgets.placeCursor(x + offset, extend, fontRenderer::getStringWidth);
    }

    /**
     * Releases local state exactly once without closing the containing window's shared values.
     */
    @Override
    public void onGuiClosed() {
        if (!disposed) {
            disposed = true;
            widgets.close();
            textOffsets.clear();
        }
    }

    /**
     * Maps a physical key transition to the shared editing engine.
     *
     * @param tree live screen tree
     * @param key physical key snapshot
     * @return whether editing/navigation consumed the transition
     */
    public static boolean key(WidgetTree tree, KeyEvent key) {
        if (!key.pressed())
            return false;
        boolean control = (key.sdlMod() & 0x00C0) != 0, shift = (key.sdlMod() & 3) != 0;
        WidgetTree.Command command = control ? switch (key.keyCode()) {
            case 30 -> WidgetTree.Command.SELECT_ALL;
            case 46 -> WidgetTree.Command.COPY;
            case 45 -> WidgetTree.Command.CUT;
            case 47 -> WidgetTree.Command.PASTE;
            default -> null;
        } : switch (key.keyCode()) {
            case 203 -> WidgetTree.Command.LEFT;
            case 205 -> WidgetTree.Command.RIGHT;
            case 199 -> WidgetTree.Command.HOME;
            case 207 -> WidgetTree.Command.END;
            case 14 -> WidgetTree.Command.BACKSPACE;
            case 211 -> WidgetTree.Command.DELETE;
            case 15 -> WidgetTree.Command.TAB;
            case 28, 156 -> WidgetTree.Command.ENTER;
            case 200 -> WidgetTree.Command.UP;
            case 208 -> WidgetTree.Command.DOWN;
            default -> null;
        };
        return command != null && tree.key(command, shift, new WidgetTree.Clipboard() {
            @Override
            public String get() {
                return GuiScreen.getClipboardString();
            }

            @Override
            public void set(String text) {
                GuiScreen.setClipboardString(text);
            }
        });
    }

    /**
     * Hosted adapter sharing the existing vanilla scope and resource lifecycle.
     */
    private static final class Adapter extends VanillaUI {
        /**
         * Fresh backing Minecraft screen.
         */
        private final WidgetScreen screen;
        /**
         * Captures the backing screen and restoration scope.
         *
         * @param screen newly created backing screen
         */
        private Adapter(WidgetScreen screen) {
            super(screen);
            this.screen = screen;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onKeyPressed(KeyEvent key) {
            if (WidgetScreen.key(screen.widgets, key))
                return;
            if (key.pressed() && key.keyCode() == 1) {
                if (!screen.owner.pop())
                    OffscreenAPI.close(screen.owner);
                return;
            }
            super.onKeyPressed(key);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onTextInput(String text) {
            if (!screen.widgets.text(text))
                super.onTextInput(text);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseClicked(int x, int y, int button) {
            if (screen.widgets.click(x, y, button)) {
                if (screen.widgets.isOpen())
                    screen.placeCursor(x, GuiScreen.isShiftKeyDown());
                return;
            }
            super.onMouseClicked(x, y, button);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseReleased(int x, int y, int button) {
            if (!screen.widgets.release())
                super.onMouseReleased(x, y, button);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseDrag(int x, int y, int button, long held) {
            if (screen.widgets.drag(x, y)) {
                if (screen.widgets.isOpen())
                    screen.placeCursor(x, true);
                return;
            }
            super.onMouseDrag(x, y, button, held);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void onMouseScroll(int x, int y, int steps) {
            if (!screen.widgets.scroll(x, y, steps))
                super.onMouseScroll(x, y, steps);
        }
    }
}
