package com.sbancuz.offscreen.integration.mui2;

import javax.annotation.Nullable;

import com.cleanroommc.modularui.api.IGuiHolder;
import com.cleanroommc.modularui.factory.GuiData;
import com.cleanroommc.modularui.factory.SimpleGuiFactory;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.sbancuz.offscreen.api.OffscreenAPI;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.PacketBuffer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * A {@link SimpleGuiFactory} that opens a server-synchronized GUI in a desktop window.
 *
 * <p>
 * Construct the same named factory during common initialization on both client and server. Its constructor registers it
 * with ModularUI. The panel builder runs on both sides: create the same sync-handler layout and keep client-only
 * drawing classes out of the common builder path. Call {@link #openOffscreen()} on the client thread with a world and
 * player available. The returned window shows local waiting feedback while the server's answer is in flight; use
 * {@link OffscreenAPI#isReady} to check readiness.
 *
 * <p>
 * For a complete registration and opening example, follow the
 * <a href="../../api/doc-files/integrations.html#integrations-factory">factory creation walkthrough</a>.
 *
 * <p>
 * Minecraft still owns one active slot container per player. Opening another synchronized offscreen factory closes an
 * existing session; it does not create independent server inventories for every desktop window. Use
 * {@link OffscreenAPI#close} for ordinary closure and the session will handle the handshake. A request identifier
 * carried in GuiData separates late replies from newer opens.
 */
public class OffscreenSimpleFactory extends SimpleGuiFactory {

    /**
     * Registers a named factory through ModularUI's SimpleGuiFactory constructor.
     *
     * @param name factory name of at most 32 characters, identical on both sides and unique to this registration
     * @param modId owning mod ID used when creating the client screen
     * @param builder common-side panel/sync-handler builder
     * @throws IllegalArgumentException if the name exceeds 32 characters or is already registered with ModularUI
     */
    public OffscreenSimpleFactory(final String name, final String modId, final PanelBuilder builder) {
        super(name, holder(modId, builder));
    }

    /**
     * Requests a synchronized screen and returns its window without blocking for the reply. Repeating the same
     * factory's in-flight open returns that pending window. Another factory's pending request prevents a new open until
     * it resolves.
     *
     * @return created or already pending window, or null if the world or player is missing, another factory is opening,
     * or native setup cannot retain a window
     * @throws IllegalStateException if native window creation fails
     */
    @SideOnly(Side.CLIENT)
    public @Nullable Window openOffscreen() {
        return openOffscreen(null);
    }

    /**
     * Opens the synchronized panel with optional custom chrome from native creation onward. A repeated in-flight open
     * returns its existing window without changing that window's appearance. Requests made inside a hosted screen
     * callback retain a frozen image of that screen with a loading spinner until the server screen attaches.
     *
     * @param chrome custom title bar, or null to keep native Windows/OS chrome
     * @return pending/new native owner, or null when another factory is pending or no player exists
     */
    @SideOnly(Side.CLIENT)
    public @Nullable Window openOffscreen(@Nullable com.sbancuz.offscreen.api.WindowChrome chrome) {
        return openAnimated(chrome, null, null);
    }

    /**
     * Configures visual entrance and exit before showing a synchronized window. Entrance begins while the local waiting
     * screen is visible; it does not indicate server readiness. Existing pending windows are returned unchanged.
     *
     * @param chrome custom caption, or null for native chrome
     * @param entrance finite entrance plan, or null
     * @param exit finite visual exit plan, or null
     * @return pending/new window, or null when a competing request or absent player prevents opening
     */
    @SideOnly(Side.CLIENT)
    public @Nullable Window openAnimated(@Nullable com.sbancuz.offscreen.api.WindowChrome chrome,
            @Nullable com.sbancuz.offscreen.api.animation.Timeline entrance,
            @Nullable com.sbancuz.offscreen.api.animation.Timeline exit) {
        final Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null)
            return null;
        final MuiSyncedSession opening = MuiSyncedSession.findOpening();
        if (opening != null)
            return MuiSyncedSession.findActive(this) == opening ? opening.window() : null;
        // A request from a hosted callback carries only its previous pixels into loading.
        // Resolve by exact screen identity; unrelated desktop windows are never selected.
        Window previous = null;
        for (Window candidate : OffscreenAPI.getWindows())
            if (candidate.hasFrame() && candidate.getCurrentUI() != null
                    && candidate.getCurrentUI().getGuiScreen() == mc.currentScreen) {
                previous = candidate;
                break;
            }
        com.sbancuz.offscreen.api.client.FrameImage frozen = previous == null ? null : previous.snapshot();
        Window window = null;
        try {
            var previousBounds = previous == null ? null : previous.desktopBounds();
            MuiSyncedSession.closeExisting();
            window = Window.hidden(getFactoryName(), chrome, true);
            if (!window.isOpen())
                return null;
            if (previousBounds != null) {
                window.resize((int) previousBounds.width(), (int) previousBounds.height());
                window.position((int) previousBounds.x(), (int) previousBounds.y());
            }
            new MuiSyncedSession(window, this, new HostedGuiData(mc.player));
            if (frozen != null && window.getCurrentUI() != null
                    && window.getCurrentUI().getGuiScreen() instanceof SyncedStatusScreen status) {
                status.loadingBackground(frozen);
                frozen = null;
            }
            if (!window.isOpen())
                return null;
            window.exitAnimation(exit);
            if (entrance != null)
                window.animations().play("entrance", entrance);
            window.show();
            return window;
        } catch (RuntimeException | Error failure) {
            if (window != null)
                OffscreenAPI.closeImmediately(window);
            throw failure;
        } finally {
            if (frozen != null)
                frozen.close();
        }
    }

    /**
     * Serializes the request token before ModularUI transports this factory's data. Zero denotes ordinary non-hosted
     * data and must not be diverted to a window.
     *
     * @param data hosted request data, or ordinary GuiData for a zero token
     * @param buffer destination packet buffer
     */
    @Override
    public void writeGuiData(GuiData data, PacketBuffer buffer) {
        buffer.writeLong(data instanceof HostedGuiData hosted ? hosted.requestId : 0);
    }

    /**
     * Reconstructs player-bound factory data and its request token from the packet.
     *
     * @param player player on the receiving logical side
     * @param buffer source containing the long written by writeGuiData
     * @return hosted data retaining the original request token
     */
    @Override
    public GuiData readGuiData(EntityPlayer player, PacketBuffer buffer) {
        HostedGuiData data = new HostedGuiData(player);
        data.requestId = buffer.readLong();
        return data;
    }

    /** Player context plus a token correlating asynchronous server opens to client sessions. */
    static final class HostedGuiData extends GuiData {
        /** Nonzero session request token, or zero before a hosted request is armed. */
        long requestId;
        /**
         * Retains the player while leaving the request token unset.
         *
         * @param player player for this GUI on the current logical side
         */
        HostedGuiData(EntityPlayer player) {
            super(player);
        }
    }

    /**
     * Closes this factory's active screen, or opens one if it has no active session.
     *
     * <p>
     * If the session is still waiting for the server's panel, returns that pending window instead of closing it.
     * Opening follows the same rules as {@link #openOffscreen()}, including null results and propagated exceptions.
     *
     * @return pending or newly opened window, or null after closure or an unsuccessful open
     * @throws IllegalStateException if opening a new native window fails
     */
    @SideOnly(Side.CLIENT)
    public @Nullable Window toggleOffscreen() {
        final MuiSyncedSession existing = MuiSyncedSession.findActive(this);
        if (existing != null) {
            // While the open is still in flight the window shows waiting feedback; key repeats from holding
            // the toggle key would otherwise open and instantly dispose it (flicker + close).
            if (existing.isOpening())
                return existing.window();
            existing.dispose();
            return null;
        }
        return openOffscreen();
    }

    /** Builds the main panel on both sides; no client-only references. */
    @FunctionalInterface
    public interface PanelBuilder {

        /**
         * Constructs the same panel/synchronization layout on client and server. Register authoritative values/actions
         * through the supplied manager rather than assuming a client widget can directly mutate server state.
         *
         * @param data player/context data supplied by the factory
         * @param syncManager manager for registering this panel's synchronized handlers
         * @param settings framework UI settings to configure consistently
         * @return non-null main panel
         */
        ModularPanel build(GuiData data, PanelSyncManager syncManager, UISettings settings);
    }

    /**
     * Bridges the concise panel builder to ModularUI's holder interface.
     *
     * @param modId owner ID for client screen construction
     * @param builder common panel builder retained by the returned holder
     * @return holder separating common panel construction from client screen wrapping
     */
    private static IGuiHolder<GuiData> holder(final String modId, final PanelBuilder builder) {
        return new IGuiHolder<>() {

            /**
             * Wraps a built panel in a client-only framework screen.
             *
             * @param data player/context data; the panel already contains its bound handlers
             * @param mainPanel previously constructed main panel
             * @return client screen owned by the arriving synchronized GUI
             */
            @Override
            @SideOnly(Side.CLIENT)
            public ModularScreen createScreen(final GuiData data, final ModularPanel mainPanel) {
                return new ModularScreen(modId, mainPanel);
            }

            /**
             * Delegates common panel construction on either logical side.
             *
             * @param data player/context data
             * @param syncManager panel synchronization manager
             * @param settings mutable framework settings
             * @return panel supplied by the addon builder
             */
            @Override
            public ModularPanel buildUI(final GuiData data, final PanelSyncManager syncManager,
                    final UISettings settings) {
                return builder.build(data, syncManager, settings);
            }
        };
    }
}
