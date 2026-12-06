package com.sbancuz.offscreen.window;

import com.sbancuz.offscreen.api.OffscreenAPI;
import com.sbancuz.offscreen.api.WindowChrome;
import com.sbancuz.offscreen.core.Driver;
import com.sbancuz.offscreen.window.input.FrameEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;

import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_HitTest;
import org.lwjgl.sdl.SDL_Point;

/** Owns one optional custom caption and its native drag/resize callback. */
final class CustomTitleBar implements AutoCloseable {
    /** Caption height in hosted GUI units, separate from the screen's own layout. */
    static final int HEIGHT = 24;
    /** Width of each independently present control in hosted GUI units. */
    private static final int BUTTON = 26;
    /** Native owner and its stable pointer while the caption is installed. */
    private final Window owner;
    /** SDL window address, never exposed to scripts. */
    private final long nativeWindow;
    /** Strong ownership prevents callback collection while SDL holds its pointer. */
    private final SDL_HitTest hitTest;
    /** Current immutable presentation options. */
    private WindowChrome options;
    /** Most recently rendered geometry, also used by native hit testing. */
    private int guiWidth = Window.DEFAULT_WIDTH, fullHeight = Window.DEFAULT_HEIGHT;
    /** Native logical size, distinct from high-DPI framebuffer pixels. */
    private int logicalWidth = Window.DEFAULT_WIDTH, logicalHeight = Window.DEFAULT_HEIGHT;
    /** A caption press must not leak its eventual release into the hosted screen. */
    private int captionButton = -1;
    /** Control pressed on mouse-down, or -1 for empty caption/none. */
    private int pressed = -1;
    /** Prevents releasing callback memory twice. */
    private boolean closed;

    /** Lazily uploaded custom-caption icon, released with this caption. */
    private net.minecraft.client.renderer.texture.DynamicTexture iconTexture;
    /** Exact CPU copy corresponding to the uploaded texture. */
    private java.awt.image.BufferedImage uploadedIcon;

    /**
     * Installs one native hit-test callback; callers restore native chrome on failure.
     *
     * @param owner exact window owner
     * @param nativeWindow SDL address
     * @param options initial immutable options
     */
    CustomTitleBar(Window owner, long nativeWindow, WindowChrome options) {
        this.owner = owner;
        this.nativeWindow = nativeWindow;
        this.options = options;
        hitTest = SDL_HitTest
                .create((window, area, data) -> hit(SDL_Point.create(area).x(), SDL_Point.create(area).y()));
        if (!SDLVideo.SDL_SetWindowHitTest(nativeWindow, hitTest, 0)) {
            hitTest.free();
            throw new IllegalStateException("Custom title bar hit testing is unavailable: " + Window.sdlError());
        }
    }

    /**
     * Returns current immutable options.
     *
     * @return current immutable options
     */
    WindowChrome options() {
        return options;
    }

    /**
     * Updates the caption options.
     *
     * @param options replacement options, already validated
     */
    void options(WindowChrome options) {
        this.options = options;
    }

    /**
     * Returns reserved height, or zero for a hidden caption.
     *
     * @return reserved height, or zero for a hidden caption
     */
    int height() {
        return options.visible() ? HEIGHT : 0;
    }

    /**
     * Publishes the current scale before input routing and drawing.
     *
     * @param width full GUI width
     * @param height full GUI height
     * @param logicalWidth native logical width
     * @param logicalHeight native logical height
     */
    void geometry(int width, int height, int logicalWidth, int logicalHeight) {
        guiWidth = width;
        fullHeight = height;
        this.logicalWidth = logicalWidth;
        this.logicalHeight = logicalHeight;
    }

    /**
     * Returns count of controls occupying the right side.
     *
     * @return count of controls occupying the right side
     */
    private int count() {
        return (options.minimize() ? 1 : 0) + (options.middle() ? 1 : 0) + (options.close() ? 1 : 0);
    }

    /**
     * Finds an enabled-by-configuration control without assuming all three are present.
     *
     * @param x GUI x coordinate
     * @return zero/minimize, one/middle, two/close, or -1
     */
    private int control(int x) {
        int left = guiWidth - count() * BUTTON;
        if (x < left || x >= guiWidth)
            return -1;
        int index = (x - left) / BUTTON;
        for (int control = 0; control < 3; control++) {
            boolean visible = control == 0 ? options.minimize() : control == 1 ? options.middle() : options.close();
            if (visible && index-- == 0)
                return control;
        }
        return -1;
    }

    /**
     * Returns SDL's native resize/drag region; control buttons remain ordinary client input.
     *
     * @param x native logical x
     * @param y native logical y
     * @return SDL hit-test region
     */
    private int hit(int x, int y) {
        long flags = SDLVideo.SDL_GetWindowFlags(nativeWindow);
        if (options.resizable() && (flags & (SDLVideo.SDL_WINDOW_FULLSCREEN | SDLVideo.SDL_WINDOW_MAXIMIZED)) == 0) {
            boolean l = x < 5, r = x >= logicalWidth - 5, t = y < 5, b = y >= logicalHeight - 5;
            if (t)
                return l
                        ? SDLVideo.SDL_HITTEST_RESIZE_TOPLEFT
                        : r ? SDLVideo.SDL_HITTEST_RESIZE_TOPRIGHT : SDLVideo.SDL_HITTEST_RESIZE_TOP;
            if (b)
                return l
                        ? SDLVideo.SDL_HITTEST_RESIZE_BOTTOMLEFT
                        : r ? SDLVideo.SDL_HITTEST_RESIZE_BOTTOMRIGHT : SDLVideo.SDL_HITTEST_RESIZE_BOTTOM;
            if (l)
                return SDLVideo.SDL_HITTEST_RESIZE_LEFT;
            if (r)
                return SDLVideo.SDL_HITTEST_RESIZE_RIGHT;
        }
        int gx = x * guiWidth / Math.max(1, logicalWidth), gy = y * fullHeight / Math.max(1, logicalHeight);
        return options.visible() && gy < HEIGHT && control(gx) < 0
                ? SDLVideo.SDL_HITTEST_DRAGGABLE
                : SDLVideo.SDL_HITTEST_NORMAL;
    }

    /**
     * Consumes caption pointer gestures before translating content coordinates.
     *
     * @param event current reusable frame input
     */
    void input(FrameEvent event) {
        boolean inBar = options.visible() && event.mouseY >= 0 && event.mouseY < HEIGHT;
        boolean pressInBar = options.visible() && event.pressedY() >= 0 && event.pressedY() < HEIGHT;
        boolean releaseInBar = options.visible() && event.releasedY() >= 0 && event.releasedY() < HEIGHT;
        if (event.isButtonPressed()) {
            captionButton = pressInBar ? event.pressButton : -1;
            pressed = pressInBar && captionButton == 0 ? control(event.pressedX()) : -1;
            if (pressInBar)
                event.clearButtonPressed();
        }
        if (captionButton >= 0 && event.releaseButton == captionButton) {
            int released = releaseInBar ? control(event.releasedX()) : -1;
            if (pressed >= 0 && released == pressed) {
                int action = pressed;
                Driver.INSTANCE.defer(() -> activate(action));
            }
            captionButton = -1;
            pressed = -1;
            event.clearButtonReleased();
        }
        if (inBar) {
            event.wheelDelta = 0;
        }
        if (pressInBar)
            event.clearButtonPressed();
        if (event.pressY != Integer.MIN_VALUE)
            event.pressY -= height();
        if (event.releaseY != Integer.MIN_VALUE)
            event.releaseY -= height();
        event.mouseY -= height();
    }

    /**
     * Performs a native action after all borrowed input/render scopes have returned.
     *
     * @param action control identity
     */
    private void activate(int action) {
        if (closed || !owner.isOpen() || owner.getChrome() != options)
            return;
        if (action == 0 && !options.minimize() || action == 1 && !options.middle() || action == 2 && !options.close())
            return;
        if (action == 0)
            SDLVideo.SDL_MinimizeWindow(nativeWindow);
        else if (action == 2)
            OffscreenAPI.close(owner);
        else if (options.fullscreen())
            owner.setFullscreen(!owner.isFullscreen());
        else if (options.resizable()) {
            if ((SDLVideo.SDL_GetWindowFlags(nativeWindow) & SDLVideo.SDL_WINDOW_MAXIMIZED) != 0)
                SDLVideo.SDL_RestoreWindow(nativeWindow);
            else
                SDLVideo.SDL_MaximizeWindow(nativeWindow);
        }
    }

    /**
     * Draws the caption into its reserved region, including independent per-pixel alpha.
     *
     * @param mc active client
     * @param mouseX full-window GUI pointer x
     * @param mouseY content-relative pointer y
     */
    void draw(Minecraft mc, int mouseX, int mouseY) {
        if (!options.visible())
            return;
        int alpha = Math.round(((options.background() >>> 24) & 255) * options.opacity());
        GlStateManager.colorMask(true, true, true, true);
        GlStateManager.disableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.color(((options.background() >> 16) & 255) / 255f, ((options.background() >> 8) & 255) / 255f,
                (options.background() & 255) / 255f, alpha / 255f);
        var tess = net.minecraft.client.renderer.Tessellator.getInstance();
        var buffer = tess.getBuffer();
        buffer.begin(7, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION);
        buffer.pos(0, HEIGHT, 0).endVertex();
        buffer.pos(guiWidth, HEIGHT, 0).endVertex();
        buffer.pos(guiWidth, 0, 0).endVertex();
        buffer.pos(0, 0, 0).endVertex();
        tess.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1, 1, 1, 1);
        // A zero-alpha bar is fully invisible, including its text and controls.
        if (options.opacity() > 0) {
            int foreground = (Math.max(1, Math.round(255 * options.opacity())) << 24)
                    | (options.foreground() & 0xFFFFFF);
            int titleX = 8;
            if (owner.iconImage() != null) {
                if (uploadedIcon != owner.iconImage()) {
                    if (iconTexture != null)
                        iconTexture.deleteGlTexture();
                    uploadedIcon = owner.iconImage();
                    iconTexture = new net.minecraft.client.renderer.texture.DynamicTexture(uploadedIcon);
                }
                GlStateManager.bindTexture(iconTexture.getGlTextureId());
                GlStateManager.enableBlend();
                GlStateManager.color(1, 1, 1, options.opacity());
                Gui.drawScaledCustomSizeModalRect(6, 4, 0, 0, uploadedIcon.getWidth(), uploadedIcon.getHeight(), 16, 16,
                        uploadedIcon.getWidth(), uploadedIcon.getHeight());
                GlStateManager.color(1, 1, 1, 1);
                titleX = 28;
            }
            drawLabel(com.sbancuz.offscreen.api.client.CaptionRenderer.Role.TITLE, owner.captionTitle(), titleX,
                    guiWidth - count() * BUTTON - 8, foreground, false);
            int left = guiWidth - count() * BUTTON;
            for (int control = 0; control < 3; control++) {
                boolean visible = control == 0 ? options.minimize() : control == 1 ? options.middle() : options.close();
                if (!visible)
                    continue;
                if (mouseY + height() >= 0 && mouseY + height() < height() && mouseX >= left
                        && mouseX < left + BUTTON) {
                    int hover = (Math.max(1, Math.round(70 * options.opacity())) << 24)
                            | (options.foreground() & 0xFFFFFF);
                    Gui.drawRect(left, 0, left + BUTTON, HEIGHT, hover);
                }
                String glyph = owner.captionLabel(control);
                int background = options.background();
                if (mouseY + height() >= 0 && mouseY + height() < height() && mouseX >= left
                        && mouseX < left + BUTTON) {
                    int mixed = 0;
                    for (int shift = 0; shift <= 16; shift += 8)
                        mixed |= (Math.round(((background >>> shift) & 255) * 185 / 255f
                                + ((options.foreground() >>> shift) & 255) * 70 / 255f) & 255) << shift;
                    background = mixed;
                }
                int color = (foreground & 0xFF000000) | WindowChrome.contrastingColor(background);
                var role = control == 0
                        ? com.sbancuz.offscreen.api.client.CaptionRenderer.Role.MINIMIZE
                        : control == 1
                                ? com.sbancuz.offscreen.api.client.CaptionRenderer.Role.MIDDLE
                                : com.sbancuz.offscreen.api.client.CaptionRenderer.Role.CLOSE;
                drawLabel(role, glyph, left, left + BUTTON, color, true);
                left += BUTTON;
            }
        }
        GlStateManager.colorMask(true, true, true, false);
    }

    /**
     * Draws a full formatted label through a geometrically clipped generic font bridge.
     *
     * @param role semantic caption element
     * @param text full string
     * @param left clip left
     * @param right clip right
     * @param color default/contrasting ARGB
     * @param centered center controls, left-align titles
     */
    private void drawLabel(com.sbancuz.offscreen.api.client.CaptionRenderer.Role role, String text, int left, int right,
            int color, boolean centered) {
        var font = owner.captionRenderer();
        try (RenderGuard guard = new RenderGuard()) {
            int[] viewport = new int[4];
            org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_VIEWPORT, viewport);
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
            int px = viewport[0] + Math.max(0, left) * viewport[2] / Math.max(1, guiWidth),
                    end = viewport[0] + Math.max(left, right) * viewport[2] / Math.max(1, guiWidth);
            int top = viewport[1] + viewport[3], bottom = top - HEIGHT * viewport[3] / Math.max(1, fullHeight);
            org.lwjgl.opengl.GL11.glScissor(px, bottom, Math.max(0, end - px), Math.max(0, top - bottom));
            int width = Math.max(0, font.width(role, text)), height = Math.max(1, font.height(role));
            font.draw(role, text, centered ? left + (right - left - width) / 2 : left, (HEIGHT - height) / 2, color);
        } catch (Throwable failure) {
            owner.captionFailure(font, failure);
            if (font != com.sbancuz.offscreen.api.client.CaptionRenderer.vanilla())
                drawLabel(role, text, left, right, color, centered);
        }
    }

    /** Detaches the native callback before freeing its executable memory. */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            try {
                SDLVideo.SDL_SetWindowHitTest(nativeWindow, null, 0);
            } finally {
                try {
                    hitTest.free();
                } finally {
                    if (iconTexture != null) {
                        iconTexture.deleteGlTexture();
                        iconTexture = null;
                    }
                    uploadedIcon = null;
                }
            }
        }
    }
}
