package com.sbancuz.offscreen.integration.mui2;

import java.io.IOException;
import java.util.List;

import com.sbancuz.offscreen.api.OffscreenAPI;
import com.sbancuz.offscreen.api.WindowStatus;
import com.sbancuz.offscreen.core.Driver;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.input.Keyboard;

/** Local-only waiting/error screen. It never owns server values, slots or a container. */
final class SyncedStatusScreen extends GuiScreen {
    /** Native window retained for Close and exact-owner retry checks. */
    private final Window owner;
    /** Null while loading, otherwise the already released attempt's cause. */
    private final WindowStatus.FailureReason failure;
    /** Queues a new attempt after input scopes have been restored. */
    private final Runnable retry;
    /** Wrapped explanation recomputed at every resize. */
    private List<String> lines = java.util.Collections.emptyList();
    /** Keyboard-selected button, preserved across resizing. */
    private int selected;
    /** Retry remains disabled until its queued action has run. */
    private boolean retryQueued;
    /** First visible wrapped line when a small window needs scrolling. */
    private int scroll;

    /** Frozen pixels only: the preceding screen receives no input, ticks or server actions. */
    private com.sbancuz.offscreen.api.client.FrameImage background;

    /**
     * Takes ownership of the preceding screen's independent image while waiting.
     *
     * @param image owned snapshot; released on attachment, failure or window disposal
     */
    void loadingBackground(com.sbancuz.offscreen.api.client.FrameImage image) {
        if (failure != null) {
            image.close();
            return;
        }
        if (background != null)
            background.close();
        background = image;
    }

    /** Releases frozen GPU pixels when this status screen is replaced or closed. */
    @Override
    public void onGuiClosed() {
        if (background != null) {
            background.close();
            background = null;
        }
    }

    /**
     * Creates local feedback for one native owner.
     *
     * @param owner native window
     * @param failure null for waiting, or a released attempt's failure
     * @param retry action creating a fresh attempt
     */
    SyncedStatusScreen(Window owner, WindowStatus.FailureReason failure, Runnable retry) {
        this.owner = owner;
        this.failure = failure;
        this.retry = retry;
    }

    /**
     * Resolves an actionable, localized failure explanation without exposing exception text.
     *
     * @param reason stable failure cause
     * @return localized explanation
     */
    static String message(WindowStatus.FailureReason reason) {
        return StatusMessages.text("offscreen.status.failure." + reason.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Rebuilds wrapped text and controls for the current hosted GUI dimensions. */
    @Override
    public void initGui() {
        buttonList.clear();
        String text = failure == null ? StatusMessages.text("offscreen.status.wait.detail") : message(failure);
        if (failure == WindowStatus.FailureReason.TIMEOUT)
            text += " " + StatusMessages.text("offscreen.status.timeout.help");
        lines = fontRenderer.listFormattedStringToWidth(text, Math.max(40, width - 32));
        int y = Math.max(56, height - 30);
        int buttonWidth = Math.max(30, Math.min(100, (width - 36) / 2));
        if (failure != null)
            buttonList.add(new GuiButton(0, width / 2 - buttonWidth - 4, y, buttonWidth, 20,
                    StatusMessages.text("offscreen.status.retry")));
        buttonList.add(new GuiButton(1, failure == null ? (width - buttonWidth) / 2 : width / 2 + 4, y, buttonWidth, 20,
                StatusMessages.text("offscreen.status.close")));
        selected = Math.min(selected, buttonList.size() - 1);
    }

    /** Refreshes retry availability without sending requests automatically. */
    @Override
    public void updateScreen() {
        if (failure != null && !buttonList.isEmpty()) {
            buttonList.get(0).enabled = !retryQueued && MuiSyncedSession.findOpening() == null;
        }
    }

    /**
     * Draws opaque feedback with wrapped text and a visible keyboard focus outline.
     *
     * @param mouseX hosted pointer x
     * @param mouseY hosted pointer y
     * @param partialTicks fractional client tick
     */
    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (failure == null) {
            if (background != null)
                background.drawReplace(0, 0, width, height);
            else
                drawRect(0, 0, width, height, 0xFF18232D);
            drawSpinner();
            return;
        }
        drawRect(0, 0, width, height, 0xFF18232D);
        drawCenteredString(fontRenderer,
                StatusMessages.text(failure == null ? "offscreen.status.wait" : "offscreen.status.failed"), width / 2,
                16, 0xFFFFFF);
        var displayed = new java.util.ArrayList<>(lines);
        if (failure != null && MuiSyncedSession.findOpening() != null)
            displayed.addAll(fontRenderer.listFormattedStringToWidth(StatusMessages.text("offscreen.status.busy"),
                    Math.max(40, width - 32)));
        int available = Math.max(1, (buttonList.get(0).y - 54) / fontRenderer.FONT_HEIGHT);
        scroll = Math.min(scroll, Math.max(0, displayed.size() - available));
        int y = 36;
        for (int i = scroll; i < Math.min(displayed.size(), scroll + available); i++) {
            fontRenderer.drawString(displayed.get(i), 16, y, 0xE8EDF2);
            y += fontRenderer.FONT_HEIGHT;
        }
        if (displayed.size() > available)
            fontRenderer.drawString(StatusMessages.text("offscreen.status.scroll"), 16, buttonList.get(0).y - 12,
                    0xFFD77A);
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (!buttonList.isEmpty()) {
            GuiButton button = buttonList.get(selected);
            drawRect(button.x - 2, button.y - 2, button.x + button.width + 2, button.y - 1, 0xFFFFFFFF);
            drawRect(button.x - 2, button.y + button.height + 1, button.x + button.width + 2,
                    button.y + button.height + 2, 0xFFFFFFFF);
        }
    }

    /** Draws twelve fading spokes, driven by monotonic time rather than server ticks. */
    private void drawSpinner() {
        int cx = Math.max(14, width - 18), cy = 18;
        drawRect(cx - 13, cy - 13, cx + 14, cy + 14, 0xC018232D);
        int phase = (int) ((System.nanoTime() / 80_000_000L) % 12);
        for (int spoke = 0; spoke < 12; spoke++) {
            double angle = spoke * Math.PI / 6;
            int alpha = 55 + 200 * (11 - Math.floorMod(phase - spoke, 12)) / 11;
            int color = alpha << 24 | 0xFFFFFF;
            for (int radius = 6; radius <= 10; radius++) {
                int x = cx + (int) Math.round(Math.sin(angle) * radius);
                int y = cy - (int) Math.round(Math.cos(angle) * radius);
                drawRect(x, y, x + 2, y + 2, color);
            }
        }
    }

    /**
     * Defers replacement until the current input scope has finished.
     *
     * @param button clicked or keyboard-activated control
     */
    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled)
            return;
        if (button.id == 1)
            OffscreenAPI.close(owner);
        else if (!retryQueued) {
            retryQueued = true;
            button.enabled = false;
            Driver.INSTANCE.defer(() -> {
                if (owner.isOpen() && owner.getCurrentUI() != null && owner.getCurrentUI().getGuiScreen() == this)
                    retry.run();
            });
        }
    }

    /**
     * Supports Tab/Shift-Tab, Enter/Space and Escape without changing Minecraft's main screen.
     *
     * @param typedChar typed character
     * @param keyCode legacy physical key
     * @throws IOException inherited vanilla signature
     */
    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_UP || keyCode == Keyboard.KEY_PRIOR)
            scroll = Math.max(0, scroll - 1);
        else if (keyCode == Keyboard.KEY_DOWN || keyCode == Keyboard.KEY_NEXT)
            scroll++;
        else if (keyCode == Keyboard.KEY_ESCAPE)
            OffscreenAPI.close(owner);
        else if (keyCode == Keyboard.KEY_TAB)
            selected = Math.floorMod(selected + (isShiftKeyDown() ? -1 : 1), buttonList.size());
        else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER || keyCode == Keyboard.KEY_SPACE)
            actionPerformed(buttonList.get(selected));
    }

    /**
     * Returns false so local feedback never pauses integrated-server progress.
     *
     * @return false so local feedback never pauses integrated-server progress
     */
    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
