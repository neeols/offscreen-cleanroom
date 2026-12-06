package com.sbancuz.offscreen.api;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.sbancuz.offscreen.window.GlStateSnapshot;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.init.SoundEvents;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Builds buttons and adds pop-out actions without imposing an appearance or GUI framework.
 *
 * <pre>{@code
 * // Keep an existing GuiButton's drawing, subclass and normal action:
 * OffscreenButtons.popOut(myButton, MyScreen::new);
 *
 * // Or create a vanilla-looking button with its action already connected:
 * var button = OffscreenButtons.button("Open")
 *         .opens(MyScreen::new)
 *         .tooltip("Open in a separate window")
 *         .build(42, x, y, 100, 20);
 *
 * // A framework with its own button class can use just the action:
 * Runnable click = OffscreenButtons.popOut(MyScreen::new);
 * }</pre>
 *
 * <p>
 * Call on Minecraft's client thread. Screen suppliers create fresh client-only screens on each click, not at button
 * construction. Server containers need their synchronized factory instead. All optional styling, images, framework
 * adaptation and custom painting live in this helper and its nested types. Creating ordinary buttons needs neither a
 * native window nor ModularUI. Registering a button does not add it to a GUI's layout automatically.
 */
public final class OffscreenButtons {

    /** Identity-based weak slots also work with custom subclasses overriding equals/hashCode. */
    private static final List<Attachment> ACTIONS = new ArrayList<>();

    /** Ensures the attachment event listener is registered only once. */
    private static boolean listening;

    /** Keeps operations on the static entry points. */
    private OffscreenButtons() {}

    /**
     * Appends a pop-out action to an existing vanilla button without changing any of its visuals or subclass. The
     * callback runs after the screen's normal button action. Calling again replaces this helper's previous attachment
     * rather than adding another window per click. The caller must add the button to its screen normally.
     *
     * @param <B> existing GuiButton subclass
     *
     * @param button button whose enabled, visible and native hit-testing behavior is retained
     *
     * @param screen fresh local screen supplier, invoked once per accepted click
     *
     * @return the exact supplied button for fluent layout code
     *
     * @throws NullPointerException if either argument is null
     */
    public static <B extends GuiButton> B popOut(B button, Supplier<?> screen) {
        return attach(button, popOut(screen));
    }

    /**
     * Attaches an arbitrary action to a vanilla button while retaining its normal screen action and drawing.
     *
     * @param <B> existing button subclass
     *
     * @param button existing button; not copied or restyled
     *
     * @param action extra client-thread action after a successful native button action
     *
     * @return the same button
     *
     * @throws NullPointerException if an argument is null
     */
    public static <B extends GuiButton> B attach(B button, Runnable action) {
        Objects.requireNonNull(button, "button");
        Objects.requireNonNull(action, "action");
        if (!listening) {
            MinecraftForge.EVENT_BUS.register(new Attachments());
            listening = true;
        }
        ACTIONS.removeIf(entry -> entry.button.get() == null || entry.button.get() == button);
        ACTIONS.add(new Attachment(new WeakReference<>(button), action));
        return button;
    }

    /**
     * Removes only this helper's extra action; the button and its original screen behavior remain intact.
     *
     * @param button attached button, or null
     *
     * @return true when an attachment was removed
     */
    public static boolean detach(GuiButton button) {
        boolean found = attached(button) != null;
        ACTIONS.removeIf(entry -> entry.button.get() == null || entry.button.get() == button);
        return found;
    }

    /**
     * Removes an attachment only if this exact callback is still installed, preserving a later owner's replacement.
     *
     * @param button button to inspect, or null
     * @param action exact previously attached action
     * @return true if that action was still current and was removed
     */
    public static boolean detach(GuiButton button, Runnable action) {
        if (attached(button) != action || action == null)
            return false;
        detach(button);
        return true;
    }

    /**
     * Finds an exact button attachment while dropping collected weak slots. A callback that itself captures a button
     * can retain that button; the helper cannot undo references deliberately retained by caller code.
     *
     * @param button exact instance, or null
     * @return current callback or null
     */
    private static Runnable attached(GuiButton button) {
        ACTIONS.removeIf(entry -> entry.button.get() == null);
        for (Attachment entry : ACTIONS)
            if (entry.button.get() == button)
                return entry.action;
        return null;
    }

    /**
     * One identity-owned weak button slot.
     *
     * @param button weak control instance
     * @param action caller's current extra action
     */
    private record Attachment(WeakReference<GuiButton> button, Runnable action) {
    }

    /**
     * Makes a callback for any custom button or GUI framework. Styling and input stay with that framework.
     *
     * @param screen supplier of a fresh, local, supported screen for each click
     *
     * @return reusable action that opens one window each time it runs
     *
     * @throws NullPointerException if screen is null
     */
    public static Runnable popOut(Supplier<?> screen) {
        Objects.requireNonNull(screen, "screen");
        return () -> OffscreenAPI.open(screen);
    }

    /**
     * Makes an action for an addon that installs its own adapter or navigation stack in the new window. An empty,
     * closed or failed installation is cleaned up, including when the callback throws.
     *
     * @param title desktop title
     *
     * @param install callback that must install a root UI in the supplied new window
     *
     * @return reusable client-thread pop-out action
     *
     * @throws NullPointerException if an argument is null
     */
    public static Runnable popOut(String title, Consumer<Window> install) {
        return popOut(title, install, Runnable::run);
    }

    /**
     * Creates a pop-out action for a framework that installs its screen after a deferred client callback.
     *
     * <p>
     * The installer may enqueue its own screen setup. The supplied scheduler must execute the completion callback
     * exactly once on the client thread, after that setup has completed. A failed or empty installation closes only the
     * newly created window. Do not use a background executor: native window operations require the client context. For
     * synchronous factories, use the simpler two-argument overload.
     *
     * @param title native desktop title
     * @param install framework installer receiving its exact new window
     * @param afterInstall client scheduler that runs its argument after the installer's deferred setup
     * @return reusable pop-out action, allocating one owned window per invocation
     * @throws NullPointerException if an argument is null
     */
    public static Runnable popOut(String title, Consumer<Window> install, Consumer<Runnable> afterInstall) {
        Objects.requireNonNull(title, "title");
        return popOutWindow(() -> new Window(title), install, afterInstall);
    }

    /**
     * Creates a pop-out with caller-selected native presentation, such as transparent custom chrome. The factory runs
     * once per click on the client thread. Offscreen owns cleanup if installation fails; the deferred check still
     * closes windows whose screen was never installed.
     *
     * @param factory creates a fresh, open window for this click
     * @param install installs the screen in that exact window
     * @param afterInstall schedules the readiness check after deferred screen setup
     * @return reusable button action
     * @throws NullPointerException if a callback or its new window is null
     */
    public static Runnable popOutWindow(Supplier<Window> factory, Consumer<Window> install,
            Consumer<Runnable> afterInstall) {
        return popOutWindow(factory, install, afterInstall, window -> {});
    }

    /**
     * Creates a native pop-out and shows it after its first screen is installed. Use the shown callback to close the
     * original screen if it is still active. All callbacks run on the client thread.
     *
     * @param title native title
     * @param transparent whether the content can use per-pixel transparency
     * @param install installer receiving the hidden window
     * @param afterInstall scheduler that runs after deferred screen setup
     * @param shown action called only after the desktop window is successfully shown
     * @return reusable pop-out action
     */
    public static Runnable popOutHidden(String title, boolean transparent, Consumer<Window> install,
            Consumer<Runnable> afterInstall, Runnable shown) {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(shown, "shown");
        return popOutWindow(() -> Window.hidden(title, transparent), install, afterInstall, window -> {
            if (window.show())
                shown.run();
            else
                OffscreenAPI.close(window);
        });
    }

    /**
     * Shares installation checks and cleanup for desktop actions.
     *
     * @param factory new window factory
     * @param install screen installer
     * @param afterInstall client scheduler for deferred installation
     * @param ready action after the first screen is installed
     * @return reusable desktop action
     */
    private static Runnable popOutWindow(Supplier<Window> factory, Consumer<Window> install,
            Consumer<Runnable> afterInstall, Consumer<Window> ready) {
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(install, "install");
        Objects.requireNonNull(afterInstall, "afterInstall");
        return () -> {
            Window window = Objects.requireNonNull(factory.get(), "Window factory returned null");
            try {
                install.accept(window);
                afterInstall.accept(() -> {
                    // Closing the new OS window before deferred setup is a normal cancellation.
                    if (!window.isOpen())
                        return;
                    if (window.getCurrentUI() == null) {
                        OffscreenAPI.close(window);
                        throw new IllegalStateException("Pop-out action did not install a screen");
                    }
                    ready.accept(window);
                });
            } catch (RuntimeException | Error failure) {
                try {
                    OffscreenAPI.close(window);
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        };
    }

    /**
     * Opens and configures a local window, closing partial output if configuration fails.
     *
     * @param screen fresh local screen supplier
     *
     * @param title desktop title
     *
     * @param width positive native window width
     *
     * @param height positive native window height
     *
     * @return actual open window
     *
     * @throws IllegalArgumentException if a dimension is not positive
     *
     * @throws IllegalStateException if no usable window is created
     *
     * @throws NullPointerException if screen or title is null
     */
    public static Window open(Supplier<?> screen, String title, int width, int height) {
        Objects.requireNonNull(screen, "screen");
        Objects.requireNonNull(title, "title");
        if (width <= 0 || height <= 0)
            throw new IllegalArgumentException("Window dimensions must be positive");
        Window window = OffscreenAPI.open(screen);
        if (window == null || !window.isOpen()) {
            OffscreenAPI.close(window);
            throw new IllegalStateException("Screen could not be opened in a desktop window");
        }
        try {
            OffscreenAPI.setTitle(window, title);
            OffscreenAPI.resize(window, width, height);
            return window;
        } catch (RuntimeException | Error failure) {
            OffscreenAPI.close(window);
            throw failure;
        }
    }

    /**
     * Starts a vanilla-looking button; all customization is optional.
     *
     * @param text initial label, including an empty label for an image-only button
     *
     * @return independently configurable button description
     *
     * @throws NullPointerException if text is null
     */
    public static Builder button(String text) {
        Objects.requireNonNull(text, "text");
        return new Builder(() -> text);
    }

    /**
     * Starts a button with a live label, evaluated during each draw.
     *
     * @param text non-null label supplier; its results must also be non-null
     *
     * @return independently configurable button description
     *
     * @throws NullPointerException if text is null
     */
    public static Builder button(Supplier<String> text) {
        return new Builder(text);
    }

    /** Interaction state used to choose a skin or to draw a completely custom control. */
    public enum State {
        /** Enabled button without focus or hover. */
        NORMAL,
        /** Pointer is inside an enabled button. */
        HOVERED,
        /** Left mouse button is held over the control. */
        PRESSED,
        /** Activation is disabled. */
        DISABLED,
        /** Keyboard focus is explicitly assigned by the owning GUI. */
        FOCUSED
    }

    /**
     * Flat-button colors and border thickness. Colors use packed ARGB, including transparent fills.
     *
     * @param fill background ARGB
     *
     * @param border border ARGB
     *
     * @param text text ARGB
     *
     * @param borderWidth nonnegative border thickness in GUI pixels
     */
    public record Skin(int fill, int border, int text, int borderWidth) {
        /**
         * Rejects negative geometry before drawing.
         *
         * @param fill background ARGB
         *
         * @param border border ARGB
         *
         * @param text text ARGB
         *
         * @param borderWidth nonnegative border thickness
         */
        public Skin {
            if (borderWidth < 0)
                throw new IllegalArgumentException("Border width cannot be negative");
        }
    }

    /**
     * A texture region drawn relative to the button's top-left corner. UV coordinates are normalized from zero to one.
     *
     * @param texture texture resource, borrowed from Minecraft's resource manager
     *
     * @param x relative left edge in GUI pixels
     *
     * @param y relative top edge
     *
     * @param width positive displayed width
     *
     * @param height positive displayed height
     *
     * @param u source left UV
     *
     * @param v source top UV
     *
     * @param uWidth positive source UV width
     *
     * @param vHeight positive source UV height
     *
     * @param tint packed ARGB tint; white preserves the original image
     */
    public record Image(ResourceLocation texture, int x, int y, int width, int height, float u, float v, float uWidth,
            float vHeight, int tint) {
        /**
         * Validates the resource and finite, positive image geometry.
         *
         * @param texture texture resource
         *
         * @param x relative left edge
         *
         * @param y relative top edge
         *
         * @param width positive displayed width
         *
         * @param height positive displayed height
         *
         * @param u source left UV
         *
         * @param v source top UV
         *
         * @param uWidth positive source UV width
         *
         * @param vHeight positive source UV height
         *
         * @param tint packed ARGB tint
         */
        public Image {
            Objects.requireNonNull(texture, "texture");
            if (width <= 0 || height <= 0 || !Float.isFinite(u) || !Float.isFinite(v) || !Float.isFinite(uWidth)
                    || !Float.isFinite(vHeight) || uWidth <= 0 || vHeight <= 0)
                throw new IllegalArgumentException("Image dimensions and UV sizes must be positive and finite");
        }
    }

    /** Fully custom drawing callback; receives live geometry, state and access to the built-in drawing layers. */
    @FunctionalInterface
    public interface Painter {
        /**
         * Paints within the helper's saved graphics state. Do not retain the context or change the framebuffer.
         *
         * @param draw current button context in GUI coordinates
         */
        void paint(Draw draw);
    }

    /**
     * One button draw. Both vanilla and ModularUI adapters supply the same geometry and interaction information.
     *
     * @param minecraft current client
     *
     * @param x left edge
     *
     * @param y top edge
     *
     * @param width button width
     *
     * @param height button height
     *
     * @param state current visual state
     *
     * @param options retained live button options
     */
    public record Draw(Minecraft minecraft, int x, int y, int width, int height, State state, Builder options) {
        /**
         * Reads the live label for use in a fully custom painter.
         *
         * @return non-null current label
         */
        public String label() {
            return Objects.requireNonNull(options.text.get(), "text result");
        }

        /**
         * Reads the configured renderer without changing the caller's font.
         *
         * @return non-null live label font
         */
        public FontRenderer font() {
            return Objects.requireNonNull(options.font.get(), "font result");
        }

        /**
         * Reads configured colors and border geometry for the current state.
         *
         * @return current state skin
         */
        public Skin skin() {
            return options.skins.get(state);
        }

        /** Draws the configured vanilla or flat background, useful inside a custom painter. */
        public void background() {
            options.drawBackground(this);
        }

        /** Draws the configured image and label, useful inside a custom painter. */
        public void content() {
            options.drawContent(this);
        }
    }

    /**
     * Fluent live button configuration. Keep one builder per independently styled control. Suppliers and painters are
     * borrowed, not copied; later edits affect controls built from this object. Every method runs on the client thread.
     */
    public static final class Builder {
        /** Live non-null label. */
        private Supplier<String> text;
        /** Click action; initially does nothing. */
        private Runnable action = () -> {};
        /** Current activation policy. */
        private BooleanSupplier enabled = () -> true;
        /** Current visibility policy. */
        private BooleanSupplier visible = () -> true;
        /** Tooltip lines; empty means no tooltip. */
        private Supplier<List<String>> tooltip = List::of;
        /** Per-state flat colors. */
        private final EnumMap<State, Skin> skins = new EnumMap<>(State.class);
        /** Whether to use Minecraft's resource-pack-aware widget background. */
        private boolean vanilla = true;
        /** Whether native text has a shadow. */
        private boolean shadow = true;
        /** Whether activation plays the native UI click sound. */
        private boolean sound = true;
        /** Inset used when trimming text to the button. */
        private int padding = 3;
        /** Label scale relative to the supplied font. */
        private float textScale = 1;
        /** Horizontal label anchor, from left zero to right one. */
        private float alignX = 0.5f;
        /** Vertical label anchor, from top zero to bottom one. */
        private float alignY = 0.5f;
        /** Additional horizontal label displacement. */
        private int offsetX;
        /** Additional vertical label displacement. */
        private int offsetY;
        /** Font supplier, preserving Minecraft or a caller's resource-aware renderer. */
        private Supplier<FontRenderer> font = () -> Minecraft.getMinecraft().fontRenderer;
        /** Optional texture region; null omits the image. */
        private Image image;
        /** Complete replacement painter; null uses the standard layers. */
        private Painter painter;
        /** Optional replacement background painter. */
        private Painter background;
        /** Optional replacement content painter. */
        private Painter content;
        /** Optional decoration painted last. */
        private Painter overlay;
        /** Standard vanilla background renderer; its label is always empty. */
        private final GuiButton nativeButton = new GuiButton(0, 0, 0, "");
        /** Java GL-state cache saved alongside real driver attributes. */
        private final GlStateSnapshot saved = new GlStateSnapshot();

        /**
         * Starts an independent button description without opening a window or touching GL.
         *
         * @param text live label supplier
         */
        private Builder(Supplier<String> text) {
            this.text = Objects.requireNonNull(text, "text");
            skins.put(State.NORMAL, new Skin(0xFF30465F, 0xFF8296AF, 0xFFE0E0E0, 1));
            skins.put(State.HOVERED, new Skin(0xFF466483, 0xFFB5D2EF, 0xFFFFFFA0, 1));
            skins.put(State.PRESSED, new Skin(0xFF243245, 0xFFB5D2EF, 0xFFFFFFFF, 1));
            skins.put(State.DISABLED, new Skin(0xFF243245, 0xFF45566B, 0xFFA0A0A0, 1));
            skins.put(State.FOCUSED, new Skin(0xFF30465F, 0xFFFFFFFF, 0xFFFFFFFF, 2));
        }

        /**
         * Sets the action run by a successful activation.
         *
         * @param action activation action
         * @return this builder
         */
        public Builder action(Runnable action) {
            this.action = Objects.requireNonNull(action);
            return this;
        }

        /**
         * Connects this button to a fresh local desktop screen.
         *
         * @param screen fresh local screen supplier
         * @return this builder with a pop-out action
         */
        public Builder opens(Supplier<?> screen) {
            return action(popOut(screen));
        }

        /**
         * Connects this button to a fresh local desktop screen.
         *
         * @param screen fresh screen supplier
         * @param title window title
         * @param width native width
         * @param height native height
         * @return this builder
         */
        public Builder opens(Supplier<?> screen, String title, int width, int height) {
            Objects.requireNonNull(screen);
            Objects.requireNonNull(title);
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Window dimensions must be positive");
            return action(() -> open(screen, title, width, height));
        }

        /**
         * Sets a label that is evaluated on each draw.
         *
         * @param text live label supplier
         * @return this builder
         */
        public Builder text(Supplier<String> text) {
            this.text = Objects.requireNonNull(text);
            return this;
        }

        /**
         * Controls whether the button accepts activation.
         *
         * @param enabled live activation policy
         * @return this builder
         */
        public Builder enabled(BooleanSupplier enabled) {
            this.enabled = Objects.requireNonNull(enabled);
            return this;
        }

        /**
         * Controls whether the button draws or accepts input.
         *
         * @param visible live visibility policy
         * @return this builder
         */
        public Builder visible(BooleanSupplier visible) {
            this.visible = Objects.requireNonNull(visible);
            return this;
        }

        /**
         * Sets the help text displayed above other GUI contents.
         *
         * @param lines tooltip lines, copied immediately
         * @return this builder
         */
        public Builder tooltip(String... lines) {
            List<String> copy = List.of(lines);
            tooltip = () -> copy;
            return this;
        }

        /**
         * Sets the help text displayed above other GUI contents.
         *
         * @param lines live non-null tooltip supplier
         * @return this builder
         */
        public Builder tooltip(Supplier<List<String>> lines) {
            tooltip = Objects.requireNonNull(lines);
            return this;
        }

        /**
         * Uses Minecraft's resource-pack-aware widget background.
         *
         * @return this builder using Minecraft's widget texture and hover treatment
         */
        public Builder vanilla() {
            vanilla = true;
            return this;
        }

        /**
         * Uses configured colors and borders for each interaction state.
         *
         * @return this builder using the configurable flat skins
         */
        public Builder flat() {
            vanilla = false;
            return this;
        }

        /**
         * Sets a state's flat colors and border thickness.
         *
         * @param state visual state
         * @param skin colors and border thickness
         * @return this builder using flat skins
         */
        public Builder skin(State state, Skin skin) {
            skins.put(Objects.requireNonNull(state), Objects.requireNonNull(skin));
            vanilla = false;
            return this;
        }

        /**
         * Chooses whether the label casts a native text shadow.
         *
         * @param shadow whether text casts the native shadow
         * @return this builder
         */
        public Builder shadow(boolean shadow) {
            this.shadow = shadow;
            return this;
        }

        /**
         * Chooses whether activation plays Minecraft's click sound.
         *
         * @param sound whether activation plays a UI click
         * @return this builder
         */
        public Builder sound(boolean sound) {
            this.sound = sound;
            return this;
        }

        /**
         * Sets the inset used for label alignment and trimming.
         *
         * @param pixels nonnegative label inset
         * @return this builder
         * @throws IllegalArgumentException if negative
         */
        public Builder padding(int pixels) {
            if (pixels < 0)
                throw new IllegalArgumentException("Padding cannot be negative");
            padding = pixels;
            return this;
        }

        /**
         * Selects the renderer used for the label and tooltip.
         *
         * @param font live native or custom font supplier
         * @return this builder
         */
        public Builder font(Supplier<FontRenderer> font) {
            this.font = Objects.requireNonNull(font);
            return this;
        }

        /**
         * Scales the label independently of button geometry.
         *
         * @param scale positive finite label scale
         * @return this builder
         * @throws IllegalArgumentException if invalid
         */
        public Builder textScale(float scale) {
            if (!Float.isFinite(scale) || scale <= 0)
                throw new IllegalArgumentException("Text scale must be positive and finite");
            textScale = scale;
            return this;
        }

        /**
         * Selects a whole-number label enlargement, avoiding fractional bitmap glyphs. The label remains independent of
         * button dimensions; GUI scale still applies.
         *
         * @param scale positive finite requested enlargement, rounded to at least one
         * @return this builder
         * @throws IllegalArgumentException if invalid
         */
        public Builder pixelTextScale(float scale) {
            if (!Float.isFinite(scale) || scale <= 0)
                throw new IllegalArgumentException("Text scale must be positive and finite");
            return textScale(Math.max(1, Math.round(scale)));
        }

        /**
         * Aligns the label within the padded content area.
         *
         * @param x horizontal anchor from zero to one
         * @param y vertical anchor from zero to one
         * @return this builder
         * @throws IllegalArgumentException if invalid
         */
        public Builder align(float x, float y) {
            if (!Float.isFinite(x) || !Float.isFinite(y) || x < 0 || x > 1 || y < 0 || y > 1)
                throw new IllegalArgumentException("Alignment must be between zero and one");
            alignX = x;
            alignY = y;
            return this;
        }

        /**
         * Moves the label relative to its aligned position.
         *
         * @param x horizontal label offset
         * @param y vertical label offset
         * @return this builder
         */
        public Builder textOffset(int x, int y) {
            offsetX = x;
            offsetY = y;
            return this;
        }

        /**
         * Sets an atlas image without restricting labels or custom painters.
         *
         * @param image image region, or null to remove it
         * @return this builder
         */
        public Builder image(Image image) {
            this.image = image;
            return this;
        }

        /**
         * Adds a complete image without requiring atlas coordinates or a tint.
         *
         * @param texture resource-manager texture
         * @param x left offset relative to the button
         * @param y top offset relative to the button
         * @param width displayed image width
         * @param height displayed image height
         * @return this builder
         */
        public Builder image(ResourceLocation texture, int x, int y, int width, int height) {
            return image(new Image(texture, x, y, width, height, 0, 0, 1, 1, -1));
        }

        /**
         * Replaces all default drawing; the callback may reuse individual built-in layers.
         *
         * @param painter complete replacement painter, or null for built-in drawing
         * @return this builder
         */
        public Builder paint(Painter painter) {
            this.painter = painter;
            return this;
        }

        /**
         * Replaces only the background drawing layer.
         *
         * @param painter background replacement, or null for built-in background
         * @return this builder
         */
        public Builder background(Painter painter) {
            background = painter;
            return this;
        }

        /**
         * Replaces only the image and text drawing layer.
         *
         * @param painter content replacement, or null for built-in label and image
         * @return this builder
         */
        public Builder content(Painter painter) {
            content = painter;
            return this;
        }

        /**
         * Adds decoration after other drawing layers.
         *
         * @param painter final decoration, or null to remove it
         * @return this builder
         */
        public Builder overlay(Painter painter) {
            overlay = painter;
            return this;
        }

        /**
         * Builds a vanilla-compatible control with its action connected; add it to the GUI's ordinary button list.
         *
         * @param id button ID
         * @param x left edge
         * @param y top edge
         * @param width positive width
         * @param height positive height
         *
         * @return new control retaining this live configuration
         *
         * @throws IllegalArgumentException if dimensions are not positive
         */
        public Button build(int id, int x, int y, int width, int height) {
            if (width <= 0 || height <= 0)
                throw new IllegalArgumentException("Button dimensions must be positive");
            return new Button(this, id, x, y, width, height);
        }

        /**
         * Adapts this same style and action to ModularUI without requiring it for ordinary GuiScreen buttons. Assign
         * the result to a ButtonWidget variable; continue using its normal position, size and tooltip methods.
         *
         * @param <T> ModularUI ButtonWidget target type
         *
         * @return a new ModularUI ButtonWidget
         *
         * @throws IllegalStateException if ModularUI is not installed
         */
        @SuppressWarnings("unchecked")
        public <T> T modular() {
            if (!Loader.isModLoaded("modularui"))
                throw new IllegalStateException("ModularUI is not installed");
            return (T) Modular.create(this);
        }

        /**
         * Paints this configuration at framework-supplied coordinates, supporting custom frameworks without adapters.
         * The helper restores driver attributes, matrices and Minecraft's GL cache, including when a painter throws.
         * Custom painters must not switch the framebuffer or GL context.
         *
         * @param x left edge
         * @param y top edge
         * @param width width
         * @param height height
         * @param state current visual state
         */
        public void draw(int x, int y, int width, int height, State state) {
            if (!visible.getAsBoolean())
                return;
            saved.capture();
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPushMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();
            try {
                Draw draw = new Draw(Minecraft.getMinecraft(), x, y, width, height, Objects.requireNonNull(state),
                        this);
                if (painter != null)
                    painter.paint(draw);
                else {
                    if (background == null)
                        draw.background();
                    else
                        background.paint(draw);
                    if (content == null)
                        draw.content();
                    else
                        content.paint(draw);
                }
                if (overlay != null)
                    overlay.paint(draw);
            } finally {
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPopMatrix();
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glPopMatrix();
                GL11.glPopAttrib();
                saved.restore();
            }
        }

        /**
         * Draws the standard background layer without invoking custom callbacks recursively.
         *
         * @param draw current geometry and state
         */
        private void drawBackground(Draw draw) {
            if (vanilla) {
                nativeButton.x = draw.x;
                nativeButton.y = draw.y;
                nativeButton.width = draw.width;
                nativeButton.height = draw.height;
                nativeButton.enabled = draw.state != State.DISABLED;
                boolean hover = draw.state == State.HOVERED || draw.state == State.PRESSED
                        || draw.state == State.FOCUSED;
                nativeButton.drawButton(draw.minecraft, hover ? draw.x : draw.x - 1, hover ? draw.y : draw.y - 1, 0);
            } else {
                Skin skin = skins.get(draw.state);
                int border = Math.min(skin.borderWidth, Math.min(draw.width, draw.height) / 2);
                Gui.drawRect(draw.x, draw.y, draw.x + draw.width, draw.y + draw.height, skin.border);
                Gui.drawRect(draw.x + border, draw.y + border, draw.x + draw.width - border,
                        draw.y + draw.height - border, skin.fill);
            }
        }

        /**
         * Draws a configurable atlas image followed by a scaled, aligned and trimmed label.
         *
         * @param draw current geometry and state
         */
        private void drawContent(Draw draw) {
            if (image != null) {
                draw.minecraft.getTextureManager().bindTexture(image.texture);
                net.minecraft.client.renderer.GlStateManager.enableBlend();
                net.minecraft.client.renderer.GlStateManager.color((image.tint >> 16 & 255) / 255f,
                        (image.tint >> 8 & 255) / 255f, (image.tint & 255) / 255f, (image.tint >>> 24) / 255f);
                Gui.drawScaledCustomSizeModalRect(draw.x + image.x, draw.y + image.y, image.u / image.uWidth,
                        image.v / image.vHeight, 1, 1, image.width, image.height, 1 / image.uWidth, 1 / image.vHeight);
            }
            FontRenderer renderer = Objects.requireNonNull(font.get(), "font result");
            String value = renderer.trimStringToWidth(Objects.requireNonNull(text.get(), "text result"),
                    Math.max(0, (int) ((draw.width - padding * 2) / textScale)));
            float x = draw.x + padding
                    + (draw.width - padding * 2 - renderer.getStringWidth(value) * textScale) * alignX + offsetX;
            float y = draw.y + padding + (draw.height - padding * 2 - renderer.FONT_HEIGHT * textScale) * alignY
                    + offsetY;
            // Bitmap labels at integral scales need whole-pixel origins. Centering an odd-height
            // font inside an even-height button otherwise lands between rows at native GUI scale.
            if (textScale == Math.rint(textScale)) {
                x = Math.round(x);
                y = Math.round(y);
            }
            net.minecraft.client.renderer.GlStateManager.pushMatrix();
            try {
                net.minecraft.client.renderer.GlStateManager.translate(x, y, 0);
                net.minecraft.client.renderer.GlStateManager.scale(textScale, textScale, 1);
                renderer.drawString(value, 0, 0, skins.get(draw.state).text, shadow);
            } finally {
                net.minecraft.client.renderer.GlStateManager.popMatrix();
            }
        }
    }

    /** Vanilla GuiButton retaining its configured action, drawing, tooltip and explicit keyboard focus. */
    public static final class Button extends GuiButton {
        /** Live configuration owned by the caller. */
        private final Builder options;
        /** Keyboard focus supplied by the owning GUI. */
        private boolean focused;
        /**
         * Constructs an unregistered control; no action or GL operation occurs here.
         *
         * @param options live configuration
         * @param id button ID
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         */
        private Button(Builder options, int id, int x, int y, int width, int height) {
            super(id, x, y, width, height, "");
            this.options = options;
        }

        /**
         * Assigns keyboard focus without changing input ownership for the containing GUI.
         *
         * @param focused keyboard focus
         * @return this exact button
         */
        public Button focused(boolean focused) {
            this.focused = focused;
            return this;
        }

        /**
         * Handles Enter/Space only when explicitly focused and currently enabled and visible.
         *
         * @param key LWJGL key code
         * @return true when this button consumed activation
         */
        public boolean keyPressed(int key) {
            if (!focused || key != Keyboard.KEY_RETURN && key != Keyboard.KEY_NUMPADENTER && key != Keyboard.KEY_SPACE)
                return false;
            if (!activate())
                return false;
            if (options.sound)
                playPressSound(Minecraft.getMinecraft().getSoundHandler());
            return true;
        }

        /**
         * Runs the action only when native and supplied activation policies allow it.
         *
         * @return true when an enabled, visible button ran its current action
         */
        public boolean activate() {
            if (!visible || !enabled || !options.visible.getAsBoolean() || !options.enabled.getAsBoolean())
                return false;
            options.action.run();
            return true;
        }

        /**
         * Draws the configured style while retaining ordinary native hit-testing coordinates.
         *
         * @param mc current client
         * @param mouseX pointer x
         * @param mouseY pointer y
         * @param partialTicks frame fraction
         */
        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY, float partialTicks) {
            if (!visible || !options.visible.getAsBoolean())
                return;
            hovered = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
            State state = !enabled || !options.enabled.getAsBoolean()
                    ? State.DISABLED
                    : hovered
                            ? (Mouse.isButtonDown(0) ? State.PRESSED : State.HOVERED)
                            : focused ? State.FOCUSED : State.NORMAL;
            displayString = options.text.get();
            options.draw(x, y, width, height, state);
        }

        /**
         * Runs the connected action once on an accepted native press; the GUI may still receive actionPerformed.
         *
         * @param mc current client
         * @param mouseX pointer x
         * @param mouseY pointer y
         * @return accepted click
         */
        @Override
        public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
            return super.mousePressed(mc, mouseX, mouseY) && activate();
        }

        /**
         * Plays the configured native click sound; the owning GUI invokes this on mouse activation.
         *
         * @param handler client sound handler
         */
        @Override
        public void playPressSound(net.minecraft.client.audio.SoundHandler handler) {
            if (options.sound)
                handler.playSound(PositionedSoundRecord.getMasterRecord(SoundEvents.UI_BUTTON_CLICK, 1));
        }

        /**
         * Draws optional tooltip lines. Call after all ordinary GUI drawing so the tooltip stays above other controls.
         *
         * @param mouseX pointer x
         * @param mouseY pointer y
         * @param screenWidth GUI width
         * @param screenHeight GUI height
         */
        public void tooltip(int mouseX, int mouseY, int screenWidth, int screenHeight) {
            if (visible && options.visible.getAsBoolean() && mouseX >= x && mouseY >= y && mouseX < x + width
                    && mouseY < y + height)
                net.minecraftforge.fml.client.config.GuiUtils.drawHoveringText(options.tooltip.get(), mouseX, mouseY,
                        screenWidth, screenHeight, -1, options.font.get());
        }
    }

    /** Event bridge for existing GuiButton subclasses; isolated from styling and window allocation. */
    private static final class Attachments {
        /** Creates one client-thread listener. */
        private Attachments() {}

        /**
         * Runs an attached action after native GUI dispatch, provided the button is still enabled and visible.
         *
         * @param event completed GUI action
         */
        @SubscribeEvent
        public void click(GuiScreenEvent.ActionPerformedEvent.Post event) {
            GuiButton button = event.getButton();
            Runnable action = attached(button);
            if (action != null && button.enabled && button.visible)
                action.run();
        }
    }

    /** Optional ModularUI linkage is confined to this nested adapter, leaving base clients independent. */
    private static final class Modular {
        /** Static adapter utility. */
        private Modular() {}

        /**
         * Builds a framework control that retains the shared custom painter and action.
         *
         * @param options shared configuration
         * @return ModularUI ButtonWidget without leaking its type into base methods
         */
        private static Object create(Builder options) {
            var button = new com.cleanroommc.modularui.widgets.ButtonWidget<>();
            button.background(com.cleanroommc.modularui.api.drawable.IDrawable.EMPTY)
                    .hoverBackground(com.cleanroommc.modularui.api.drawable.IDrawable.EMPTY)
                    .overlay((context, x, y, width, height, theme) -> options.draw(x, y, width, height,
                            !button.isEnabled() || !options.enabled.getAsBoolean()
                                    ? State.DISABLED
                                    : button.isHovering()
                                            ? (Mouse.isButtonDown(0) ? State.PRESSED : State.HOVERED)
                                            : State.NORMAL))
                    .onMousePressed(mouse -> {
                        if (mouse != 0 || !options.enabled.getAsBoolean() || !options.visible.getAsBoolean())
                            return false;
                        options.action.run();
                        return true;
                    }).playClickSound(options.sound)
                    .tooltip(tooltip -> options.tooltip.get().forEach(tooltip::addLine));
            return button;
        }
    }
}
