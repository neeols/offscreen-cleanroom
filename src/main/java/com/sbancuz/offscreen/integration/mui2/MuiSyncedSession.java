package com.sbancuz.offscreen.integration.mui2;

import javax.annotation.Nullable;

import com.cleanroommc.modularui.api.IMuiScreen;
import com.cleanroommc.modularui.api.UIFactory;
import com.cleanroommc.modularui.factory.GuiData;
import com.cleanroommc.modularui.factory.GuiManager;
import com.cleanroommc.modularui.network.ModularNetwork;
import com.cleanroommc.modularui.network.NetworkHandler;
import com.cleanroommc.modularui.network.packets.CloseGuiPacket;
import com.cleanroommc.modularui.screen.ModularContainer;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.value.sync.ModularSyncManager;
import com.sbancuz.offscreen.Offscreen;
import com.sbancuz.offscreen.api.HostUI;
import com.sbancuz.offscreen.api.OffscreenAPI;
import com.sbancuz.offscreen.api.Session;
import com.sbancuz.offscreen.api.WindowStatus;
import com.sbancuz.offscreen.compat.ModCompat;
import com.sbancuz.offscreen.compat.NeiCompat;
import com.sbancuz.offscreen.core.SessionRegistry;
import com.sbancuz.offscreen.integration.vanilla.VanillaUI;
import com.sbancuz.offscreen.mixins.late.ModularNetworkAccessor;
import com.sbancuz.offscreen.window.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.network.PacketBuffer;

/**
 * Binds one offscreen {@link Window} to one server-synchronized ModularUI screen. The divert mixin captures the
 * answering screen; it is attached on the next client tick. Lookups run through the {@link SessionRegistry}. The
 * session does not automatically reopen a screen closed by the server.
 *
 * <p>
 * Each request has a monotonically assigned token. A factory match alone is insufficient: an old cancelled reply must
 * not populate a newer window from the same factory. ARRIVING describes the current framework construction callback;
 * pendingArrival transfers a complete screen to tick-time attachment. Lifecycle decisions and requests remain on the
 * client thread.
 */
public final class MuiSyncedSession extends Session {

    /**
     * Immutable routing envelope; the contained framework screen is still mutable.
     *
     * @param factory factory identity that built this response
     * @param screen completed framework screen, or null while construction starts
     * @param networkId ModularUI network binding identifier
     * @param requestId original hosted-open token, zero for a normal main-window open
     */
    private record Arrival(UIFactory<?> factory, @Nullable ModularScreen screen, int networkId, long requestId) {
    }

    /** Latest client-thread request sequence number; zero is reserved for non-hosted opens. */
    private static long lastRequestId;

    /** In-flight arrival; HEAD fills factory, redirect adds the screen. */
    private static final ThreadLocal<Arrival> ARRIVING = new ThreadLocal<>();

    /**
     * Registers ownership and sends the initial open request, disposing on failure.
     *
     * @param window new native window owned by this session
     * @param factory registered factory shared by client and server
     * @param guiData initial player/factory context
     */
    MuiSyncedSession(final Window window, final UIFactory<?> factory, final GuiData guiData) {
        super(window);
        this.factory = factory;
        this.guiData = guiData;
        SessionRegistry.INSTANCE.track(this);
        try {
            request();
        } catch (final Throwable t) {
            Offscreen.LOG.error("[Offscreen] failed to request synced GUI '{}'", factory.getFactoryName(), t);
            fail(WindowStatus.FailureReason.REQUEST_FAILED);
        }
    }

    /**
     * Marks the start of the framework's arriving client screen construction. Peeks at the hosted token without
     * advancing the buffer reader index, leaving normal factory deserialization to read the same bytes afterward.
     *
     * @param factory responding framework factory
     * @param networkId newly assigned network binding ID
     * @param data encoded GUI data at its current read position
     */
    public static void onArriving(final UIFactory<?> factory, final int networkId, final PacketBuffer data) {
        long requestId = factory instanceof OffscreenSimpleFactory ? data.getLong(data.readerIndex()) : 0;
        ARRIVING.set(new Arrival(factory, null, networkId, requestId));
    }

    /**
     * Converts hosted client construction errors into local feedback without affecting another request.
     *
     * @param failure framework construction failure, retained in the technical log
     * @return true for a hosted response, false for an ordinary main-window response
     */
    public static boolean failArrival(Throwable failure) {
        Arrival arrival = ARRIVING.get();
        if (arrival == null || arrival.requestId() == 0)
            return false;
        Offscreen.LOG.error("[Offscreen] synchronized screen construction failed", failure);
        MuiSyncedSession target = findAwaiting(arrival.factory(), arrival.requestId());
        if (target != null) {
            target.sendClose(arrival.networkId());
            target.fail(WindowStatus.FailureReason.ATTACHMENT_FAILED);
        }
        return true;
    }

    /**
     * Ends an arrival construction scope and releases any cancelled/unclaimed hosted reply. If a different container
     * already owns the player, only deactivate this stale binding locally; a stale close packet could otherwise close
     * the replacement.
     */
    public static void clearArrival() {
        Arrival arrival = ARRIVING.get();
        ARRIVING.remove();
        if (arrival != null && arrival.screen() != null) {
            var player = Minecraft.getMinecraft().player;
            if (player != null && player.openContainer == arrival.screen().getContainer()) {
                // Cancelled requests still receive the server's open response.
                ModularNetwork.CLIENT.closeContainer(arrival.networkId(), true, player,
                        arrival.requestId() == lastRequestId);
            } else {
                ((ModularNetworkAccessor) (Object) ModularNetwork.CLIENT).offscreen$deactivate(arrival.networkId(),
                        true);
            }
        }
    }

    /**
     * Diverts a hosted framework screen away from the main Minecraft window. A matching pending session receives the
     * reply. An unmatched nonzero token is still diverted, but retained for cancellation cleanup by clearArrival.
     *
     * @param screen GUI wrapper the framework was about to display normally
     * @return true when this is a hosted response and normal display must be skipped
     */
    public static boolean tryDivert(final GuiScreen screen) {
        final Arrival arrival = ARRIVING.get();
        if (arrival == null || !(screen instanceof IMuiScreen mui))
            return false;
        if (arrival.requestId() == 0)
            return false;
        final MuiSyncedSession target = findAwaiting(arrival.factory(), arrival.requestId());
        Arrival complete = new Arrival(arrival.factory(), mui.getScreen(), arrival.networkId(), arrival.requestId());
        if (target == null) {
            ARRIVING.set(complete);
            return true;
        }
        target.offerArrival(complete);
        return true;
    }

    /**
     * Marks a known network binding as intentionally closed so it will not be healed.
     *
     * @param networkId closing framework binding ID
     */
    public static void markServerClosed(final int networkId) {
        final Session found = SessionRegistry.INSTANCE.find(
                s -> s instanceof MuiSyncedSession session && !session.isClosed() && session.networkId == networkId);
        if (found instanceof MuiSyncedSession session)
            session.serverClosed = true;
    }

    /** Marks every synchronized session as intentionally closed during framework-wide shutdown. */
    public static void markAllServerClosed() {
        SessionRegistry.INSTANCE.find(session -> {
            if (session instanceof MuiSyncedSession synced)
                synced.serverClosed = true;
            return false;
        });
    }

    /**
     * Finds an open session by factory object identity, including one awaiting a reply.
     *
     * @param factory exact registered factory object
     * @return live matching session, or null
     */
    static @Nullable MuiSyncedSession findActive(final UIFactory<?> factory) {
        final Session found = SessionRegistry.INSTANCE
                .find(s -> s instanceof MuiSyncedSession session && !session.isClosed() && session.factory == factory);
        return (MuiSyncedSession) found;
    }

    /**
     * Finds any pending synchronized open, enforcing one in-flight request at a time.
     *
     * @return awaiting session, or null
     */
    static @Nullable MuiSyncedSession findOpening() {
        return (MuiSyncedSession) SessionRegistry.INSTANCE
                .find(session -> session instanceof MuiSyncedSession synced && synced.isOpening());
    }

    /** Disposes all synchronized sessions before a replacement factory claims the player's container. */
    static void closeExisting() {
        SessionRegistry.INSTANCE.find(session -> {
            if (session instanceof MuiSyncedSession)
                session.dispose();
            return false;
        });
    }

    /**
     * Reports whether this session is waiting for a server response. Toggle actions use this to keep repeated key
     * presses from closing the pending window.
     *
     * @return true while a live session still awaits a server response
     */
    public boolean isOpening() {
        return isAwaiting();
    }

    /**
     * Matches both factory identity and request generation before accepting a reply.
     *
     * @param factory response factory
     * @param requestId response's hosted request token
     * @return exact live awaiting session, or null for cancelled/stale/unrelated responses
     */
    private static @Nullable MuiSyncedSession findAwaiting(final UIFactory<?> factory, final long requestId) {
        final Session found = SessionRegistry.INSTANCE
                .find(s -> s instanceof MuiSyncedSession session && !session.isClosed() && session.isAwaiting()
                        && session.factory == factory && session.requestId == requestId);
        return (MuiSyncedSession) found;
    }

    /** Exact registered factory used for requests and identity-based reply matching. */
    private final UIFactory<?> factory;
    /** Retained player/factory data; its hosted token is refreshed for each request. */
    private final GuiData guiData;

    /** Parked off-thread, attached on tick. */
    private volatile Arrival pendingArrival;

    /** Intentional framework/server closure; prevents reopening a deliberately closed GUI. */
    private volatile boolean serverClosed;
    /** Current hosted adapter with a callback into this session's disposal. */
    private SyncedMui2UI host;
    /** Borrowed synchronization manager for health checks, null before attachment/after release. */
    private ModularSyncManager syncManager;
    /** Container identity this session owns; used to avoid closing a replacement. */
    private ModularContainer container;
    /** Current framework network ID, or -1 before attachment/after release. */
    private int networkId = -1;
    /** Token assigned to this session's latest open attempt. */
    private long requestId;

    /**
     * Resets the waiting budget, assigns a fresh token, and asks the server to open the GUI. Used for initial opening
     * and recovery.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void request() {
        if (host != null)
            host.setDisposeHook(() -> {});
        var waiting = new SyncedStatusScreen(window(), null, () -> {});
        if (window().hasFrame())
            waiting.loadingBackground(window().snapshot());
        window().setUI(new VanillaUI(waiting));
        window().setPresentationStatus(WindowStatus.State.WAITING_FOR_SERVER, null,
                StatusMessages.text("offscreen.status.wait"));
        beginAwait();
        requestId = ++lastRequestId;
        if (guiData instanceof OffscreenSimpleFactory.HostedGuiData data)
            data.requestId = requestId;
        GuiManager.openFromClient((UIFactory) factory, guiData);
    }

    /**
     * Parks a complete response for tick-time attachment, or closes it if already disposed. Volatile publication makes
     * the envelope visible to polling; native UI changes are deferred to the client tick rather than performed here.
     *
     * @param arrival response already matched to this request
     */
    void offerArrival(final Arrival arrival) {
        if (arrival.screen() == null)
            return;
        if (isClosed()) {
            releaseBinding(arrival.screen().getContainer(), arrival.networkId());
            return;
        }
        if (pendingArrival != null) {
            if (pendingArrival.networkId() != arrival.networkId())
                releaseBinding(arrival.screen().getContainer(), arrival.networkId());
            return;
        }
        pendingArrival = arrival;
    }

    /** {@inheritDoc} Consumes a parked response once and attaches it on the client tick. */
    @Override
    protected void poll() {
        if (serverClosed) {
            dispose();
            return;
        }
        final Arrival arrival = pendingArrival;
        if (arrival == null)
            return;
        pendingArrival = null;
        attach(arrival);
    }

    /** {@inheritDoc} Requires a live sync manager and the player's exact owned container. */
    @Override
    protected boolean isAlive() {
        final ModularSyncManager msm = syncManager;
        final EntityPlayerSP player = Minecraft.getMinecraft().player;
        return msm != null && !msm.isClosed() && !msm.isDisposed() && player != null
                && player.openContainer == container;
    }

    /**
     * Allows recovery while the player still owns this session's container, no intentional close was recorded, and no
     * ModularUI screen is open in Minecraft's main window.
     *
     * <p>
     * {@inheritDoc}
     */
    @Override
    protected boolean shouldHeal() {
        final Minecraft mc = Minecraft.getMinecraft();
        return !serverClosed && mc.player != null && mc.player.openContainer == container
                && !(mc.currentScreen instanceof IMuiScreen);
    }

    /** {@inheritDoc} Sends a new factory request with a fresh token and waiting budget. */
    @Override
    protected void heal() {
        request();
    }

    /**
     * {@inheritDoc} Releases both attached and parked bindings, then clears retained framework references. The base
     * session closes the native window afterward.
     */
    @Override
    protected void onRelease() {
        final Arrival parked = pendingArrival;
        pendingArrival = null;
        if (host != null)
            host.setDisposeHook(() -> {});
        try {
            releaseBinding(container, networkId);
        } finally {
            try {
                if (parked != null && parked.screen() != null)
                    releaseBinding(parked.screen().getContainer(), parked.networkId());
            } finally {
                host = null;
                syncManager = null;
                container = null;
                networkId = -1;
            }
        }
    }

    /**
     * Releases a failed attempt before showing local feedback in the same native window.
     *
     * @param reason stable cause of this failed attempt
     */
    @Override
    protected void onFailure(WindowStatus.FailureReason reason) {
        if (!releaseKeepingWindow() || !window().isOpen())
            return;
        window().setPresentationStatus(WindowStatus.State.FAILED, reason, SyncedStatusScreen.message(reason));
        window().setUI(new VanillaUI(new SyncedStatusScreen(window(), reason, this::retry)));
        window().setPresentationStatus(WindowStatus.State.FAILED, reason, SyncedStatusScreen.message(reason));
    }

    /** Starts a fresh player-bound attempt only while this exact failed window is still eligible. */
    private void retry() {
        var mc = Minecraft.getMinecraft();
        if (!window().isOpen())
            return;
        if (mc.world == null || mc.player == null) {
            OffscreenAPI.close(window());
            return;
        }
        if (findOpening() != null) {
            var failure = window().getStatus().failureReason();
            window().setUI(new VanillaUI(new SyncedStatusScreen(window(), failure, this::retry)));
            window().setPresentationStatus(WindowStatus.State.FAILED, failure, SyncedStatusScreen.message(failure));
            return;
        }
        closeExisting();
        new MuiSyncedSession(window(), factory, new OffscreenSimpleFactory.HostedGuiData(mc.player));
    }

    /**
     * Validates ownership/liveness and installs a synchronized adapter for one response. Consumes the waiting flag
     * before invoking framework methods to reject repeats. Any obsolete response is released instead of displayed.
     *
     * @param arrival complete response drained by poll
     */
    private void attach(final Arrival arrival) {
        final boolean keep = takeAwaiting();
        final Minecraft mc = Minecraft.getMinecraft();
        final ModularScreen screen = arrival.screen();
        if (screen == null) {
            sendClose(arrival.networkId());
            fail(WindowStatus.FailureReason.ATTACHMENT_FAILED);
            return;
        }
        final ModularContainer arrived;
        try {
            arrived = screen.getContainer();
        } catch (final RuntimeException e) {
            Offscreen.LOG.error("[Offscreen] synced screen has no container", e);
            sendClose(arrival.networkId());
            fail(WindowStatus.FailureReason.ATTACHMENT_FAILED);
            return;
        }
        if (!keep || isClosed() || !window().isOpen() || mc.world == null || mc.player == null) {
            releaseBinding(arrived, arrival.networkId());
            dispose();
            return;
        }
        serverClosed = false;
        container = arrived;
        syncManager = arrived.getSyncManager();
        networkId = arrival.networkId();
        try {
            // Replacing the old root disposes it. Detach its callback first so that
            // disposing the old host does not tear down this newly accepted session.
            if (host != null)
                host.setDisposeHook(() -> {});
            final SyncedMui2UI next = new SyncedMui2UI(screen);
            next.setDisposeHook(this::dispose);
            host = next;
            HostUI ui = next;
            if (ModCompat.NEI.isLoaded()) {
                ui = NeiCompat.wrapIfNeeded(next);
            }
            window().setUI(ui);
            window().setPresentationStatus(WindowStatus.State.INITIALIZING, null, "");
        } catch (final Throwable t) {
            Offscreen.LOG.error("[Offscreen] failed to host synced screen", t);
            fail(WindowStatus.FailureReason.ATTACHMENT_FAILED);
        }
    }

    /**
     * Closes a binding only if it still owns the player's open container. Otherwise deactivates the local obsolete
     * binding without a server close packet.
     *
     * @param owned owned container, or null when nothing was attached
     * @param nid corresponding framework network ID
     */
    private void releaseBinding(final @Nullable ModularContainer owned, final int nid) {
        final EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (owned == null)
            return;
        final ModularSyncManager msm = owned.getSyncManager();
        if (player != null && player.openContainer == owned) {
            ModularNetwork.CLIENT.closeContainer(nid, true, player, requestId == lastRequestId);
        } else {
            // A stale close packet would close the server's replacement container.
            ((ModularNetworkAccessor) (Object) ModularNetwork.CLIENT).offscreen$deactivate(nid, true);
        }
    }

    /**
     * Requests server closure for a rejected/unusable response while a player exists.
     *
     * @param nid framework binding ID from that response
     */
    private void sendClose(final int nid) {
        if (Minecraft.getMinecraft().player != null && requestId == lastRequestId) {
            NetworkHandler.sendToServer(new CloseGuiPacket(nid, true));
        }
    }
}
