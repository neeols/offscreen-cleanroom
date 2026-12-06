package com.sbancuz.offscreen.api.script;

/** Generic visual/font callbacks; optional providers are never referenced or required by Offscreen. */
public final class OffscreenVisuals {
    /** Static bridge only. */
    private OffscreenVisuals() {}

    /** Detached desktop or monitor geometry, measured in logical desktop units. */

    public static final class Bounds {
        /** Immutable common geometry. */
        private final com.sbancuz.offscreen.api.animation.MotionBounds value;
        /**
         * Copies an immutable native geometry sample.
         *
         * @param value exact sample
         */
        Bounds(com.sbancuz.offscreen.api.animation.MotionBounds value) {
            this.value = value;
        }

        /**
         * Returns the left coordinate.
         *
         * @return logical desktop x
         */

        public double x() {
            return value.x();
        }

        /**
         * Returns the top coordinate.
         *
         * @return logical desktop y
         */

        public double y() {
            return value.y();
        }

        /**
         * Returns the width.
         *
         * @return logical desktop width
         */

        public double width() {
            return value.width();
        }

        /**
         * Returns the height.
         *
         * @return logical desktop height
         */

        public double height() {
            return value.height();
        }
    }

    /**
     * Registers an arbitrary formatted-font bridge for caption text and controls.
     *
     * @param window native facade
     * @param measure width callback
     * @param draw font callback
     * @param height positive line height
     * @return identity receipt
     */
    static Caption captionFont(OffscreenWindows.Window window, CaptionMeasure measure, CaptionDraw draw, int height) {
        OffscreenWindows.checkClient();
        if (height <= 0)
            throw new IllegalArgumentException("Caption height must be positive");
        return new Caption(Client.caption(window, measure, draw, height));
    }

    /**
     * Registers client rendering owned by this exact window.
     *
     * @param window native facade
     * @param stage stage name
     * @param draw addon callback
     * @param cleanup owned cleanup
     * @return identity receipt
     */
    static RenderHandle render(OffscreenWindows.Window window, String stage, RenderAction draw,
            OffscreenWindows.Action cleanup) {
        OffscreenWindows.checkClient();
        return new RenderHandle(Client.render(window, stage, draw, cleanup));
    }
    /** Individually animated render layer, owned by the window that created it. */

    public static final class Element {
        /** Opaque client resource, never initialized on a dedicated server. */
        private final Object value;
        /**
         * Retains this exact client render layer.
         *
         * @param value native layer
         */
        Element(Object value) {
            this.value = value;
        }

        /**
         * Starts an owner-specific animation through the shared timeline engine.
         *
         * @param name element-local identity
         * @param animation immutable declaration
         * @return independent receipt
         */

        public OffscreenAnimations.Handle animate(String name, OffscreenAnimations.Animation animation) {
            OffscreenWindows.checkClient();
            return Client.animate(value, name, animation);
        }

        /**
         * Performs inverse-transformed, clipped hit testing.
         *
         * @param x parent x
         * @param y parent y
         * @return transformed/clipped hit test
         */

        public boolean contains(double x, double y) {
            OffscreenWindows.checkClient();
            return Client.contains(value, x, y);
        }

        /**
         * Paints the local element subtree and composites its transform.
         *
         * @param x parent pointer x
         * @param y parent pointer y
         * @param partial interpolation
         * @param paint borrowed local callback
         * @return success; a failed layer is disposed independently
         */

        public boolean draw(double x, double y, float partial, ElementDraw paint) {
            OffscreenWindows.checkClient();
            return Client.draw(value, x, y, partial, paint);
        }

        /** Releases this layer and its animation/resources once. */

        public void close() {
            OffscreenWindows.checkClient();
            Client.closeElement(value);
        }
    }

    /** Borrowed local draw canvas for a single element. */

    public static final class Canvas {
        /** Opaque expiring client context. */
        private final Object context;
        /**
         * Borrows a local drawing canvas.
         *
         * @param context borrowed context
         */
        private Canvas(Object context) {
            this.context = context;
        }

        /**
         * Returns local width.
         *
         * @return local width
         */

        public double width() {
            return Client.canvasNumber(context, 0);
        }

        /**
         * Returns local height.
         *
         * @return local height
         */

        public double height() {
            return Client.canvasNumber(context, 1);
        }

        /**
         * Returns inverse-transformed pointer x.
         *
         * @return inverse-transformed pointer x
         */

        public double mouseX() {
            return Client.canvasNumber(context, 2);
        }

        /**
         * Returns inverse-transformed pointer y.
         *
         * @return inverse-transformed pointer y
         */

        public double mouseY() {
            return Client.canvasNumber(context, 3);
        }

        /**
         * Returns pointer inside this element.
         *
         * @return pointer inside this element
         */

        public boolean hovered() {
            return Client.canvasHovered(context);
        }

        /**
         * Draws a rectangle in the borrowed element canvas.
         *
         * @param x local left
         * @param y local top
         * @param width width
         * @param height height
         * @param argb color
         */

        public void rect(int x, int y, int width, int height, int argb) {
            Client.rect(context, x, y, width, height, argb);
        }

        /**
         * Draws formatted text in the borrowed element canvas.
         *
         * @param text complete formatted text
         * @param x local x
         * @param y local y
         * @param argb base color
         */

        public void text(String text, int x, int y, int argb) {
            Client.text(context, text, x, y, argb);
        }
    }

    /** Observable generic caption renderer registration. */

    public static final class Caption {
        /** Opaque client receipt. */
        private final Object value;
        /**
         * Retains a generic caption renderer registration.
         *
         * @param value receipt
         */
        private Caption(Object value) {
            this.value = value;
        }

        /**
         * Returns retained failure or empty string.
         *
         * @return retained failure or empty string
         */

        public String error() {
            return Client.captionError(value);
        }

        /** Removes only this exact font contribution. */

        public void close() {
            Client.closeCaption(value);
        }
    }

    /** Borrowed text/control callback. Role and base ink are generic, not font-mod specific. */

    public static final class CaptionText {
        /** Immutable callback values. */
        private final String role, text;
        /** Geometry/color metadata. */
        private final int x, y, color;
        /** Borrow guard. */
        private boolean active = true;
        /**
         * Retains text metadata for one expiring caption callback.
         *
         * @param role role
         * @param text full text
         * @param x GUI x
         * @param y GUI y
         * @param color base ARGB
         */
        private CaptionText(String role, String text, int x, int y, int color) {
            this.role = role;
            this.text = text;
            this.x = x;
            this.y = y;
            this.color = color;
        }

        /** Enforces callback expiry. */
        private void check() {
            if (!active)
                throw new IllegalStateException("Caption context expired");
        }

        /**
         * Returns TITLE, MINIMIZE, MIDDLE or CLOSE.
         *
         * @return TITLE, MINIMIZE, MIDDLE or CLOSE
         */

        public String role() {
            check();
            return role;
        }

        /**
         * Returns complete possibly formatted text.
         *
         * @return complete possibly formatted text
         */

        public String text() {
            check();
            return text;
        }

        /**
         * Returns GUI x.
         *
         * @return GUI x
         */

        public int x() {
            check();
            return x;
        }

        /**
         * Returns GUI y.
         *
         * @return GUI y
         */

        public int y() {
            check();
            return y;
        }

        /**
         * Returns automatic contrasting/default ARGB.
         *
         * @return automatic contrasting/default ARGB
         */

        public int color() {
            check();
            return color;
        }

        /** Draws with Minecraft's current font, including any independently installed font mixins. */

        public void vanilla() {
            check();
            Client.captionVanilla(this);
        }
    }

    /** Identity-owned renderer attachment. */

    public static final class RenderHandle {
        /** Opaque client receipt. */
        private final Object value;
        /**
         * Retains an owned rendering attachment.
         *
         * @param value receipt
         */
        private RenderHandle(Object value) {
            this.value = value;
        }

        /**
         * Returns retained failure or empty string.
         *
         * @return retained failure or empty string
         */

        public String error() {
            return Client.renderError(value);
        }

        /** Unregisters exactly this callback and releases its owned resources. */

        public void close() {
            Client.closeRender(value);
        }
    }

    /** Borrowed frame metadata that can be passed into any addon-defined rendering API. */

    public static final class RenderFrame {
        /** Opaque expiring context. */
        private final Object value;
        /**
         * Borrows rendering metadata without extending its lifetime.
         *
         * @param value context
         */
        private RenderFrame(Object value) {
            this.value = value;
        }

        /**
         * Returns safe borrowed texture id; zero before a frame exists.
         *
         * @return safe borrowed texture id; zero before a frame exists
         */

        public int texture() {
            return Client.renderNumber(value, 0);
        }

        /**
         * Returns source pixel width.
         *
         * @return source pixel width
         */

        public int width() {
            return Client.renderNumber(value, 1);
        }

        /**
         * Returns source pixel height.
         *
         * @return source pixel height
         */

        public int height() {
            return Client.renderNumber(value, 2);
        }

        /**
         * Returns background, foreground, world or hud.
         *
         * @return background, foreground, world or hud
         */

        public String stage() {
            return Client.renderStage(value);
        }
    }

    /** Arbitrary formatted width provider. */

    @FunctionalInterface
    public interface CaptionMeasure {
        /**
         * Measures complete formatted text without stripping provider-specific codes.
         *
         * @param text complete string
         * @return visible GUI width
         */

        int width(String text);
    }

    /** Arbitrary title/control drawing provider. */

    @FunctionalInterface
    public interface CaptionDraw {
        /**
         * Draws this layer in its borrowed local canvas.
         *
         * @param text borrowed text context
         */

        void draw(CaptionText text);
    }

    /** Local element drawing provider. */

    @FunctionalInterface
    public interface ElementDraw {
        /**
         * Invokes the addon renderer at the registered stage.
         *
         * @param canvas borrowed local canvas
         */

        void draw(Canvas canvas);
    }

    /** Addon rendering bridge. */

    @FunctionalInterface
    public interface RenderAction {
        /**
         * Draws the client layer and expires its canvas on return.
         *
         * @param frame expiring frame metadata
         */

        void draw(RenderFrame frame);
    }

    /** All GUI/GL classes remain confined to this physical-client implementation. */
    private static final class Client {
        /** Utility class. */
        private Client() {}

        /**
         * Creates or resolves an individually animated client element.
         *
         * @param value layer
         * @return validated client layer
         */
        private static com.sbancuz.offscreen.api.client.AnimatedElement element(Object value) {
            OffscreenWindows.checkClient();
            return (com.sbancuz.offscreen.api.client.AnimatedElement) value;
        }

        /**
         * Starts an owner-specific animation through the shared timeline engine.
         *
         * @param value layer
         * @param name local identity
         * @param animation plan
         * @return receipt
         */
        private static OffscreenAnimations.Handle animate(Object value, String name,
                OffscreenAnimations.Animation animation) {
            return new OffscreenAnimations.Handle(element(value).animations().play(name, animation.value));
        }

        /**
         * Performs inverse-transformed, clipped hit testing.
         *
         * @param value layer
         * @param x parent x
         * @param y parent y
         * @return hit result
         */
        private static boolean contains(Object value, double x, double y) {
            return element(value).contains(x, y);
        }

        /**
         * Draws complete text through the selected renderer.
         *
         * @param value layer
         * @param x pointer x
         * @param y pointer y
         * @param partial interpolation
         * @param draw callback
         * @return success
         */
        private static boolean draw(Object value, double x, double y, float partial, ElementDraw draw) {
            return element(value).render(x, y, partial, c -> draw.draw(new Canvas(c)));
        }

        /**
         * Disposes only this exact animated layer.
         *
         * @param value layer
         */
        private static void closeElement(Object value) {
            element(value).close();
        }

        /**
         * Checks the client thread and resolves the borrowed drawing context.
         *
         * @param context canvas
         * @return validated native context
         */
        private static com.sbancuz.offscreen.api.client.AnimatedElement.Context canvas(Object context) {
            OffscreenWindows.checkClient();
            return (com.sbancuz.offscreen.api.client.AnimatedElement.Context) context;
        }

        /**
         * Reads local geometry or pointer metadata from a borrowed canvas.
         *
         * @param context canvas
         * @param index component
         * @return value
         */
        private static double canvasNumber(Object context, int index) {
            var c = canvas(context);
            return switch (index) {
                case 0 -> c.width();
                case 1 -> c.height();
                case 2 -> c.mouseX();
                default -> c.mouseY();
            };
        }

        /**
         * Reads the inverse-transformed pointer hit result.
         *
         * @param context canvas
         * @return hover state
         */
        private static boolean canvasHovered(Object context) {
            return canvas(context).hovered();
        }

        /**
         * Draws a rectangle in the borrowed element canvas.
         *
         * @param context canvas
         * @param x left
         * @param y top
         * @param width width
         * @param height height
         * @param argb color
         */
        private static void rect(Object context, int x, int y, int width, int height, int argb) {
            canvas(context).width();
            net.minecraft.client.gui.Gui.drawRect(x, y, x + width, y + height, argb);
        }

        /**
         * Draws formatted text in the borrowed element canvas.
         *
         * @param context canvas
         * @param text full text
         * @param x x
         * @param y y
         * @param argb color
         */
        private static void text(Object context, String text, int x, int y, int argb) {
            canvas(context).width();
            net.minecraft.client.Minecraft.getMinecraft().fontRenderer.drawString(text, x, y, argb);
        }

        /**
         * Registers a generic client caption provider.
         *
         * @param window native facade
         * @param measure width callback
         * @param draw draw callback
         * @param height line height
         * @return native receipt
         */
        private static Object caption(OffscreenWindows.Window window, CaptionMeasure measure, CaptionDraw draw,
                int height) {
            var nativeWindow = (com.sbancuz.offscreen.window.Window) window.animationHandle();
            return nativeWindow.captionRenderer(com.sbancuz.offscreen.api.client.CaptionRenderer.of(measure::width,
                    () -> height, (role, text, x, y, color) -> {
                        CaptionText context = new CaptionText(role.name(), text, x, y, color);
                        try {
                            draw.draw(context);
                        } finally {
                            context.active = false;
                        }
                    }));
        }

        /**
         * Draws through Minecraft’s current font renderer.
         *
         * @param context checked caption
         */
        private static void captionVanilla(CaptionText context) {
            net.minecraft.client.Minecraft.getMinecraft().fontRenderer.drawString(context.text, context.x, context.y,
                    context.color);
        }

        /**
         * Reads the retained caption-provider failure.
         *
         * @param value caption receipt
         * @return retained error
         */
        private static String captionError(Object value) {
            OffscreenWindows.checkClient();
            Throwable failure = ((com.sbancuz.offscreen.api.client.CaptionHandle) value).failure();
            return failure == null ? "" : failure.toString();
        }

        /**
         * Closes only this exact caption provider receipt.
         *
         * @param value caption receipt
         */
        private static void closeCaption(Object value) {
            OffscreenWindows.checkClient();
            ((com.sbancuz.offscreen.api.client.CaptionHandle) value).close();
        }

        /**
         * Registers client rendering owned by this exact window.
         *
         * @param window source
         * @param stage stage name
         * @param draw callback
         * @param cleanup cleanup
         * @return native receipt
         */
        private static Object render(OffscreenWindows.Window window, String stage, RenderAction draw,
                OffscreenWindows.Action cleanup) {
            var nativeWindow = (com.sbancuz.offscreen.window.Window) window.animationHandle();
            return nativeWindow.renderAttachments()
                    .add(com.sbancuz.offscreen.api.client.RenderAttachments.Stage
                            .valueOf(stage.toUpperCase(java.util.Locale.ROOT)), c -> draw.draw(new RenderFrame(c)),
                            () -> cleanup.run(window));
        }

        /**
         * Reads the retained rendering-contribution failure.
         *
         * @param value render receipt
         * @return retained error
         */
        private static String renderError(Object value) {
            OffscreenWindows.checkClient();
            Throwable failure = ((com.sbancuz.offscreen.api.client.RenderAttachments.Receipt) value).failure();
            return failure == null ? "" : failure.toString();
        }

        /**
         * Closes only this exact render attachment receipt.
         *
         * @param value render receipt
         */
        private static void closeRender(Object value) {
            OffscreenWindows.checkClient();
            ((com.sbancuz.offscreen.api.client.RenderAttachments.Receipt) value).close();
        }

        /**
         * Reads borrowed source texture or image dimensions.
         *
         * @param value expiring render context
         * @param index component
         * @return borrowed numeric metadata
         */
        private static int renderNumber(Object value, int index) {
            OffscreenWindows.checkClient();
            var c = (com.sbancuz.offscreen.api.client.RenderAttachments.Context) value;
            return switch (index) {
                case 0 -> c.texture();
                case 1 -> c.width();
                default -> c.height();
            };
        }

        /**
         * Reads the current render stage as a stable lowercase name.
         *
         * @param value render context
         * @return stage name
         */
        private static String renderStage(Object value) {
            OffscreenWindows.checkClient();
            return ((com.sbancuz.offscreen.api.client.RenderAttachments.Context) value).stage().name()
                    .toLowerCase(java.util.Locale.ROOT);
        }
    }
}
