package com.sbancuz.offscreen.integration.mui2;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.*;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.factory.GuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.*;
import com.cleanroommc.modularui.widgets.*;
import com.cleanroommc.modularui.widgets.slot.*;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.sbancuz.offscreen.api.WindowState;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.PacketBuffer;
import net.minecraftforge.fluids.*;
import net.minecraftforge.items.*;

/**
 * Common-side declarations for a server-authoritative ModularUI panel. Register the same frozen declaration once on
 * both sides. Values are transient per session; named slots bind existing server storage. Client handlers are only
 * native protocol mirrors, never authoritative inventories. Minecraft still permits one active synchronized container
 * per player.
 */
public final class SyncedPanel {
    /**
     * Named addon backend resolvers, installed during common addon initialization.
     */
    private static final Map<String, Backend> BACKENDS = new LinkedHashMap<>();
    /**
     * Resolver paired with a live permission predicate; neither comes from a client packet.
     *
     * @param permission server-side access predicate
     * @param items existing item inventory resolver or immutable selectors
     * @param fluids existing fluid tank resolver or immutable selectors
     */
    private record Backend(Predicate<EntityPlayer> permission, Function<EntityPlayer, IItemHandler> items,
            BiFunction<EntityPlayer, Integer, IFluidTank> fluids) {
    }

    /**
     * Scalar constraints copied into the immutable declaration.
     *
     * @param id stable identifier
     * @param initial initial scalar value
     * @param min inclusive minimum
     * @param max inclusive maximum
     * @param length maximum UTF-16 text length
     * @param changed accepted-change callback, or null
     */
    private record Value(String id, Object initial, double min, double max, int length, Consumer<Context> changed) {
        /**
         * Tests incoming values using the same constraints on either side.
         *
         * @param value value of the declared type
         * @return accepts result
         */
        private boolean accepts(Object value) {
            return initial.getClass() == value.getClass() && (value instanceof String text
                    ? text.length() <= length
                    : !(value instanceof Double number) || Double.isFinite(number) && number >= min && number <= max);
        }
    }

    /**
     * Widget metadata; backend name/index refer only to registered server resolvers.
     *
     * @param kind control or event category
     * @param id stable identifier
     * @param label authored label, or empty when absent
     * @param x horizontal GUI coordinate
     * @param y vertical GUI coordinate
     * @param width width in the coordinate units of this declaration
     * @param height height in the coordinate units of this declaration
     * @param backend named server-owned storage binding
     * @param index zero-based index
     */
    private record Control(String kind, String id, String label, int x, int y, int width, int height, String backend,
            int index) {
    }
    /**
     * Owning addon mod ID.
     */
    private final String name, modId;
    /**
     * Height in the coordinate units of this declaration.
     */
    private final int width, height;
    /**
     * Typed value declarations or current scalar state.
     */
    private final LinkedHashMap<String, Value> values = new LinkedHashMap<>();
    /**
     * Named server callbacks.
     */
    private final LinkedHashMap<String, Consumer<Context>> actions = new LinkedHashMap<>();
    /**
     * Reusable control declarations.
     */
    private final List<Control> controls = new ArrayList<>();
    /** Value IDs whose wire handlers reject every client-originated mutation. */
    private final Set<String> readOnlyValues = new LinkedHashSet<>();
    /** Server-side access predicate. */
    private Predicate<EntityPlayer> permission = player -> true;
    /**
     * Prevents mutation after ownership transfer.
     */
    private boolean sealed;
    /** Optional flat ARGB palette: panel, text, button and hovered button. */
    private int[] palette;

    /**
     * Retains this panel’s name, owner and positive dimensions.
     *
     * @param name unique ModularUI factory name
     * @param modId addon ID
     * @param width panel width
     * @param height panel height
     */
    private SyncedPanel(String name, String modId, int width, int height) {
        if (name == null || !name.matches("[a-z0-9_.-]{1,32}") || modId == null || modId.isBlank() || width < 1
                || height < 1)
            throw new IllegalArgumentException("Invalid panel name, owner or dimensions");
        this.name = name;
        this.modId = modId;
        this.width = width;
        this.height = height;
    }

    /**
     * Starts a common-side synchronized panel declaration.
     *
     * @param name unique factory name
     * @param modId addon ID
     * @param width width
     * @param height height
     * @return mutable common declaration
     */
    public static SyncedPanel panel(String name, String modId, int width, int height) {
        return new SyncedPanel(name, modId, width, height);
    }

    /**
     * Installs a backend once. Resolvers run only on the server after permission succeeds.
     *
     * @param name addon-qualified binding
     * @param permission checked on open and every interaction
     * @param items optional existing inventory resolver
     * @param fluids optional existing indexed tank resolver
     */
    public static synchronized void backend(String name, Predicate<EntityPlayer> permission,
            Function<EntityPlayer, IItemHandler> items, BiFunction<EntityPlayer, Integer, IFluidTank> fluids) {
        id(name);
        if (name.equals("player") || BACKENDS.containsKey(name) || items == null && fluids == null)
            throw new IllegalArgumentException("Backend already bound or empty: " + name);
        BACKENDS.put(name, new Backend(Objects.requireNonNull(permission), items, fluids));
    }

    /**
     * Uses flat colors for the panel, labels and buttons; omitted palettes retain the ModularUI theme.
     *
     * @param background panel ARGB color
     * @param foreground text ARGB color
     * @param button button ARGB color
     * @param hovered hovered button ARGB color
     * @return this mutable declaration
     */
    public SyncedPanel colors(int background, int foreground, int button, int hovered) {
        check();
        palette = new int[]{background, foreground, button, hovered};
        return this;
    }

    /**
     * Rejects mutation after native factory registration.
     */
    private void check() {
        if (sealed)
            throw new IllegalStateException("Panel was already registered");
    }

    /**
     * Validates stable packet identifiers.
     *
     * @param id stable identifier
     */
    private static void id(String id) {
        if (id == null || !id.matches("[a-zA-Z0-9_.:-]{1,96}"))
            throw new IllegalArgumentException("Invalid ID: " + id);
    }

    /**
     * Sets the server access rule, checked on opening and during interaction.
     *
     * @param predicate authoritative panel access check, repeated during its lifetime
     * @return this declaration
     */
    public SyncedPanel permission(Predicate<EntityPlayer> predicate) {
        check();
        permission = Objects.requireNonNull(predicate);
        return this;
    }

    /**
     * Adds one value while rejecting duplicates.
     *
     * @param value value of the declared type
     * @return this draft for chained configuration
     */
    private SyncedPanel value(Value value) {
        check();
        id(value.id);
        if (!value.accepts(value.initial) || values.putIfAbsent(value.id, value) != null)
            throw new IllegalArgumentException("Invalid or duplicate value: " + value.id);
        return this;
    }

    /**
     * Declares, reads or updates bounded session text through the current declaration or callback context.
     *
     * @param id stable value name
     * @param initial initial text
     * @param maxLength UTF-16 length bound
     * @return this declaration
     */
    public SyncedPanel text(String id, String initial, int maxLength) {
        if (maxLength < 0 || maxLength > 8192)
            throw new IllegalArgumentException("Text limit must be 0..8192");
        return value(new Value(id, Objects.requireNonNull(initial), 0, 0, maxLength, null));
    }

    /**
     * Declares a bounded number or updates its existing typed binding.
     *
     * @param id stable value name
     * @param initial initial value
     * @param min finite minimum
     * @param max finite maximum
     * @return this declaration
     */
    public SyncedPanel number(String id, double initial, double min, double max) {
        if (!Double.isFinite(min) || !Double.isFinite(max) || min > max)
            throw new IllegalArgumentException("Invalid numeric bounds");
        return value(new Value(id, initial, min, max, 0, null));
    }

    /**
     * Declares or updates a boolean binding.
     *
     * @param id stable value name
     * @param initial initial flag
     * @return this declaration
     */
    public SyncedPanel flag(String id, boolean initial) {
        return value(new Value(id, initial, 0, 0, 0, null));
    }

    /**
     * Sets the callback for accepted value changes.
     *
     * @param id existing value
     * @param callback server-only accepted-change callback
     * @return this declaration
     */
    public SyncedPanel changed(String id, Consumer<Context> callback) {
        check();
        Value old = Objects.requireNonNull(values.get(id), "Unknown value");
        values.put(id, new Value(id, old.initial, old.min, old.max, old.length, Objects.requireNonNull(callback)));
        return this;
    }

    /**
     * Makes an existing binding writable only by server callbacks, never by client packets.
     *
     * @param id declared value identifier
     * @return this declaration
     */
    public SyncedPanel readOnly(String id) {
        check();
        if (!values.containsKey(id))
            throw new IllegalArgumentException("Unknown value: " + id);
        readOnlyValues.add(id);
        return this;
    }

    /**
     * Adds a named server action without running it during registration.
     *
     * @param id stable action name
     * @param action server-only callback with borrowed context
     * @return this declaration
     */
    public SyncedPanel action(String id, Consumer<Context> action) {
        check();
        id(id);
        if (actions.putIfAbsent(id, Objects.requireNonNull(action)) != null)
            throw new IllegalArgumentException("Duplicate action");
        return this;
    }

    /**
     * Adds a native control bound to a declared value or action.
     *
     * @param kind label, value (read-only display), button, text, slider or checkbox
     * @param id stable control ID
     * @param binding value/action binding (label text for labels)
     * @param x left
     * @param y top
     * @param width width
     * @param height height
     * @return this declaration
     */
    public SyncedPanel control(String kind, String id, String binding, int x, int y, int width, int height) {
        check();
        id(id);
        if (!Set.of("label", "value", "button", "text", "slider", "checkbox").contains(kind) || width < 1 || height < 1)
            throw new IllegalArgumentException("Invalid control");
        controls.add(new Control(kind, id, Objects.requireNonNull(binding), x, y, width, height, "", 0));
        return this;
    }

    /**
     * Declares a native item slot backed by existing server storage.
     *
     * @param id stable slot ID
     * @param binding named server inventory, or player
     * @param index existing slot index
     * @param x left
     * @param y top
     * @return this declaration
     */
    public SyncedPanel itemSlot(String id, String binding, int index, int x, int y) {
        return slot("item", id, binding, index, x, y);
    }

    /**
     * Declares a native fluid slot backed by an existing server tank.
     *
     * @param id stable slot ID
     * @param binding named server tank binding
     * @param index existing tank index
     * @param x left
     * @param y top
     * @return this declaration
     */
    public SyncedPanel fluidSlot(String id, String binding, int index, int x, int y) {
        return slot("fluid", id, binding, index, x, y);
    }

    /**
     * Adds a slot without resolving its server storage at declaration time.
     *
     * @param kind control or event category
     * @param id stable identifier
     * @param binding stable scalar or action binding
     * @param index zero-based index
     * @param x horizontal GUI coordinate
     * @param y vertical GUI coordinate
     * @return this draft for chained configuration
     */
    private SyncedPanel slot(String kind, String id, String binding, int index, int x, int y) {
        check();
        id(id);
        id(binding);
        if (index < 0 || index > 4095)
            throw new IllegalArgumentException("Slot index must be 0..4095");
        controls.add(new Control(kind, id, "", x, y, 18, 18, binding, index));
        return this;
    }

    /**
     * Adds the player’s existing main inventory and hotbar slots.
     *
     * @param x first column
     * @param y first row
     * @return this declaration with the player's existing 36 main inventory slots
     */
    public SyncedPanel playerInventory(int x, int y) {
        for (int row = 0; row < 4; row++)
            for (int col = 0; col < 9; col++)
                itemSlot("player." + (row * 9 + col), "player", row == 3 ? col : 9 + row * 9 + col, x + col * 18,
                        y + row * 18 + (row == 3 ? 4 : 0));
        return this;
    }

    /**
     * Validates references before registering any factory or resolving storage.
     */
    private void validate() {
        if (values.size() > 128 || actions.size() > 128 || controls.size() > 512)
            throw new IllegalArgumentException("Panel exceeds declaration limits");
        Set<String> ids = new HashSet<>(), slots = new HashSet<>();
        for (Control control : controls) {
            if (!ids.add(control.id))
                throw new IllegalArgumentException("Duplicate control: " + control.id);
            if (control.kind.equals("button")) {
                if (!actions.containsKey(control.label))
                    throw new IllegalArgumentException("Missing action: " + control.label);
            } else if (control.kind.equals("value")) {
                if (!values.containsKey(control.label))
                    throw new IllegalArgumentException("Unknown value: " + control.label);
            } else if (Set.of("text", "slider", "checkbox").contains(control.kind)) {
                Value value = values.get(control.label);
                Class<?> type = switch (control.kind) {
                    case "text" -> String.class;
                    case "slider" -> Double.class;
                    default -> Boolean.class;
                };
                if (value == null || value.initial.getClass() != type)
                    throw new IllegalArgumentException("Wrong value type: " + control.label);
            } else if (control.kind.equals("item") || control.kind.equals("fluid")) {
                if (!slots.add(control.kind + ":" + control.backend + ":" + control.index))
                    throw new IllegalArgumentException("Duplicate backing slot");
                if (!control.backend.equals("player")) {
                    Backend backend = BACKENDS.get(control.backend);
                    if (backend == null
                            || (control.kind.equals("item") ? backend.items == null : backend.fluids == null))
                        throw new IllegalArgumentException("Missing backend: " + control.backend);
                } else if (!control.kind.equals("item") || control.index >= 36)
                    throw new IllegalArgumentException("Invalid player slot");
            }
        }
    }

    /**
     * Registers exactly once. The wire fingerprint rejects different schemas before server storage is resolved.
     *
     * @return existing Offscreen factory to retain and open on the client
     */
    public synchronized OffscreenSimpleFactory register() {
        check();
        validate();
        String fingerprint = fingerprint();
        sealed = true;
        return new OffscreenSimpleFactory(name, modId, (data, sync, settings) -> build(data, sync)) {
            @Override
            public void writeGuiData(GuiData data, PacketBuffer buffer) {
                super.writeGuiData(data, buffer);
                buffer.writeString(fingerprint);
            }

            @Override
            public GuiData readGuiData(EntityPlayer player, PacketBuffer buffer) {
                GuiData data = super.readGuiData(player, buffer);
                if (!fingerprint.equals(buffer.readString(64)))
                    throw new IllegalArgumentException("Offscreen panel declarations differ: " + name);
                return data;
            }
        };
    }

    /**
     * Canonical length-delimited schema, including all declarative values and control/slot bindings.
     *
     * @return fingerprint result
     */
    private String fingerprint() {
        StringBuilder schema = new StringBuilder();
        Consumer<Object> append = value -> {
            String text = String.valueOf(value);
            schema.append(text.length()).append(':').append(text);
        };
        for (Object value : List.of(name, modId, width, height))
            append.accept(value);
        for (Value value : values.values())
            for (Object field : List.of(value.id, value.initial.getClass().getName(), value.initial, value.min,
                    value.max, value.length, readOnlyValues.contains(value.id)))
                append.accept(field);
        for (String action : actions.keySet())
            append.accept(action);
        for (Control control : controls)
            append.accept(control);
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(schema.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
    /**
     * Per-container state, discarded by the framework's close listener even after callback failure.
     */
    private final class Session {
        /**
         * Player associated with this container.
         */
        private final EntityPlayer player;
        /**
         * Native panel synchronization manager.
         */
        private final PanelSyncManager sync;
        /**
         * Window-owned typed scalar values.
         */
        private final WindowState state = new WindowState();
        /**
         * One-way disposal guard.
         */
        private boolean open, closed;
        /** Prevents a value-change callback from recursively dispatching itself through another bound value. */
        private final Set<String> notifying = new HashSet<>();
        /**
         * Creates independent values for one native synchronized container.
         *
         * @param player player associated with this container
         * @param sync native panel synchronization manager
         */
        private Session(EntityPlayer player, PanelSyncManager sync) {
            this.player = player;
            this.sync = sync;
            values.forEach((id, value) -> state.initial(id, value.initial));
        }

        /**
         * Checks the current container identity as well as the server-owned permission rules.
         *
         * @return allowed result
         */
        private boolean allowed() {
            try {
                // Native container listeners synchronize once after assignment but before onOpen.
                // Exact container identity already establishes authority during that initialization step.
                return !closed && player.isEntityAlive() && player.openContainer == sync.getContainer()
                        && permission.test(player);
            } catch (Throwable failure) {
                fail(failure);
                return false;
            }
        }

        /**
         * Checks an addon access predicate without allowing a script exception to escape the native packet handler.
         *
         * @param backend already resolved addon binding, or null for player inventory
         * @return whether the backend remains permitted
         */
        private boolean backendAllowed(Backend backend) {
            try {
                return backend == null || backend.permission.test(player);
            } catch (Throwable failure) {
                fail(failure);
                return false;
            }
        }

        /**
         * Expires this exact session after a failed callback and attempts normal native container teardown.
         *
         * @param failure original script or permission callback failure
         */
        private void fail(Throwable failure) {
            closed = true;
            open = false;
            state.close();
            com.sbancuz.offscreen.Offscreen.LOG.error("Synchronized panel callback failed: " + name, failure);
            try {
                if (player.openContainer == sync.getContainer())
                    player.closeScreen();
            } catch (Throwable cleanup) {
                com.sbancuz.offscreen.Offscreen.LOG.error("Panel cleanup failed after callback exception", cleanup);
            }
        }

        /**
         * Invokes with a borrowed context; exceptions cannot leave that context active.
         *
         * @param callback callback retained by this owner
         */
        private void invoke(Consumer<Context> callback) {
            if (!open || !allowed())
                return;
            Context context = new Context(this);
            try {
                callback.accept(context);
            } catch (Throwable failure) {
                fail(failure);
            } finally {
                context.active = false;
            }
        }

        /**
         * Validates before publishing a scalar; rejected client values leave authoritative state untouched.
         *
         * @param id stable identifier
         * @param value value of the declared type
         * @return set result
         */
        private boolean set(String id, Object value) {
            Value rule = Objects.requireNonNull(values.get(id), "Unknown value");
            if (!rule.accepts(value))
                return false;
            Object previous = state.snapshot().get(id);
            if (previous.equals(value))
                return true;
            if (value instanceof String text)
                state.text(id, text);
            else if (value instanceof Double number)
                state.number(id, number);
            else
                state.flag(id, (Boolean) value);
            if (!sync.isClient() && rule.changed != null && notifying.add(id)) {
                try {
                    invoke(rule.changed);
                } finally {
                    notifying.remove(id);
                }
            }
            return true;
        }

        /**
         * Permission checks must precede invoking an addon resolver.
         *
         * @param name stable declaration name
         * @return named server-owned storage binding result
         */
        private Backend backend(String name) {
            Backend backend = BACKENDS.get(name);
            if (backend == null || !backendAllowed(backend))
                throw new SecurityException("Backend access denied: " + name);
            return backend;
        }
    }

    /**
     * Server-action context, valid only during its callback. It cannot be used asynchronously or after closure.
     */
    public static final class Context {
        /**
         * Session.
         */
        private final Session session;
        /**
         * Whether this callback or contribution remains valid.
         */
        private boolean active = true;
        /**
         * Borrows the authoritative session for one callback.
         *
         * @param session session
         */
        private Context(Session session) {
            this.session = session;
        }

        /**
         * Rejects access after this owner or builder has expired.
         */
        private void check() {
            if (!active || !session.allowed())
                throw new IllegalStateException("Expired panel callback");
        }

        /**
         * Reads player associated with this container.
         *
         * @return server player for addon authorization logic
         */
        public EntityPlayer player() {
            check();
            return session.player;
        }

        /**
         * Declares, reads or updates bounded session text through the current declaration or callback context.
         *
         * @param id text value
         * @return current authoritative text
         */
        public String text(String id) {
            check();
            return session.state.text(id);
        }

        /**
         * Declares, reads or updates bounded session text through the current declaration or callback context.
         *
         * @param id text value
         * @param value validated replacement
         */
        public void text(String id, String value) {
            check();
            if (!session.set(id, value))
                throw new IllegalArgumentException("Rejected text");
        }

        /**
         * Declares a bounded number or updates its existing typed binding.
         *
         * @param id numeric value
         * @return current authoritative number
         */
        public double number(String id) {
            check();
            return session.state.number(id);
        }

        /**
         * Declares a bounded number or updates its existing typed binding.
         *
         * @param id numeric value
         * @param value bounded replacement
         */
        public void number(String id, double value) {
            check();
            if (!session.set(id, value))
                throw new IllegalArgumentException("Rejected number");
        }

        /**
         * Declares or updates a boolean binding.
         *
         * @param id boolean value
         * @return current flag
         */
        public boolean flag(String id) {
            check();
            return session.state.flag(id);
        }

        /**
         * Declares or updates a boolean binding.
         *
         * @param id boolean value
         * @param value replacement
         */
        public void flag(String id, boolean value) {
            check();
            session.set(id, value);
        }
    }
    /**
     * Builds native handlers and controls identically on either side, resolving real storage on the server alone.
     *
     * @param data data
     * @param sync native panel synchronization manager
     * @return build result
     */
    private ModularPanel build(GuiData data, PanelSyncManager sync) {
        EntityPlayer player = data.getPlayer();
        if (!sync.isClient() && !permission.test(player))
            throw new SecurityException("Panel access denied");
        Session session = new Session(player, sync);
        Map<String, SyncHandler> handlers = new LinkedHashMap<>();
        sync.addOpenListener(ignored -> session.open = true);
        sync.addCloseListener(ignored -> {
            session.closed = true;
            session.open = false;
            session.state.close();
        });
        sync.onServerTick(() -> {
            if (!sync.isClient() && session.open && !session.allowed())
                player.closeScreen();
        });
        for (Value value : values.values()) {
            SyncHandler handler;
            if (value.initial instanceof String)
                handler = new StringSyncValue(() -> session.state.text(value.id), text -> session.set(value.id, text)) {
                    @Override
                    public void readOnServer(int id, PacketBuffer buffer) throws java.io.IOException {
                        if (id == SYNC_VALUE && session.allowed() && !readOnlyValues.contains(value.id)) {
                            String text = com.cleanroommc.modularui.network.NetworkUtils.readStringSafe(buffer);
                            session.set(value.id, text);
                            if (isValid() && session.allowed())
                                notifyUpdate();
                        }
                    }
                };
            else if (value.initial instanceof Double)
                handler = new DoubleSyncValue(() -> session.state.number(value.id),
                        number -> session.set(value.id, number)) {
                    @Override
                    public void readOnServer(int id, PacketBuffer buffer) {
                        if (id == SYNC_VALUE && session.allowed() && !readOnlyValues.contains(value.id)) {
                            session.set(value.id, buffer.readDouble());
                            if (isValid() && session.allowed())
                                notifyUpdate();
                        }
                    }
                };
            else
                handler = new BooleanSyncValue(() -> session.state.flag(value.id),
                        flag -> session.set(value.id, flag)) {
                    @Override
                    public void readOnServer(int id, PacketBuffer buffer) {
                        if (id == SYNC_VALUE && session.allowed() && !readOnlyValues.contains(value.id)) {
                            session.set(value.id, buffer.readBoolean());
                            if (isValid() && session.allowed())
                                notifyUpdate();
                        }
                    }
                };
            handlers.put(value.id, handler);
            sync.syncValue("value." + value.id, handler);
        }
        actions.forEach((id, action) -> sync.registerSyncedAction("action." + id, false, true,
                buffer -> session.invoke(action)));
        Map<String, IItemHandler> inventories = new HashMap<>();
        IdentityHashMap<IItemHandler, Set<Integer>> claimedItems = new IdentityHashMap<>();
        Set<IFluidTank> claimedTanks = Collections.newSetFromMap(new IdentityHashMap<>());
        // Bind the native player group once. Reuse these exact slots for visible controls instead of
        // adding a second set that the framework would supplement with another hidden inventory.
        sync.bindPlayerInventory(player, (inventory, index) -> new ModularSlot(inventory, index) {
            @Override
            public boolean canTakeStack(EntityPlayer actor) {
                return (sync.isClient() || session.allowed()) && actor == player && super.canTakeStack(actor);
            }

            @Override
            public boolean isItemValid(net.minecraft.item.ItemStack stack) {
                return (sync.isClient() || session.allowed()) && super.isItemValid(stack);
            }

            @Override
            public boolean isEnabled() {
                return (sync.isClient() || session.allowed()) && super.isEnabled();
            }
        });
        for (int index = 0; index < 36; index++) {
            ModularSlot slot = sync.findSyncHandler("player", index, ItemSlotSH.class).getSlot();
            ItemSlotSH handler = new ItemSlotSH(slot) {
                @Override
                public void readOnServer(int id,
                        PacketBuffer buffer) { /* Client cannot change server enable state. */ }

                @Override
                public void detectAndSendChanges(boolean init) {
                    if (session.allowed())
                        super.detectAndSendChanges(init);
                    else
                        player.closeScreen();
                }
            };
            sync.syncValue("player", index, handler);
        }
        ModularPanel panel = ModularPanel.defaultPanel(name, width, height);
        if (palette != null)
            panel.background(new com.cleanroommc.modularui.drawable.Rectangle().color(palette[0]));
        for (Control control : controls) {
            com.cleanroommc.modularui.widget.Widget<?> widget;
            switch (control.kind) {
                case "button" -> widget = new ButtonWidget<>().overlay(IKey.str(control.id)).onMouseTapped(button -> {
                    sync.callSyncedAction("action." + control.label);
                    return true;
                });
                case "label" -> widget = new TextWidget<>(IKey.str(control.label));
                case "value" -> widget = new TextWidget<>(IKey.dynamic(() -> {
                    Object initial = values.get(control.label).initial;
                    if (initial instanceof String)
                        return session.state.text(control.label);
                    if (initial instanceof Double)
                        return Double.toString(session.state.number(control.label));
                    return Boolean.toString(session.state.flag(control.label));
                }));
                case "text" -> widget = new TextFieldWidget().value((StringSyncValue) handlers.get(control.label))
                        .setMaxLength(values.get(control.label).length);
                case "slider" -> {
                    Value value = values.get(control.label);
                    widget = new SliderWidget().value((DoubleSyncValue) handlers.get(control.label)).bounds(value.min,
                            value.max);
                }
                case "checkbox" -> widget = new ToggleButton().value((BooleanSyncValue) handlers.get(control.label))
                        .overlay(IKey.str(control.id));
                case "item" -> {
                    if (control.backend.equals("player")) {
                        widget = new ItemSlot()
                                .syncHandler(sync.findSyncHandler("player", control.index, ItemSlotSH.class));
                    } else {
                        Backend backend = sync.isClient() ? null : session.backend(control.backend);
                        IItemHandler inventory = sync.isClient()
                                ? new ItemStackHandler(control.index + 1)
                                : inventories.computeIfAbsent(control.backend,
                                        ignored -> Objects.requireNonNull(backend.items.apply(player)));
                        if (!sync.isClient() && !claimedItems.computeIfAbsent(inventory, ignored -> new HashSet<>())
                                .add(control.index))
                            throw new IllegalArgumentException(
                                    "Two panel slots resolve to the same server inventory slot");
                        BooleanSupplier allowed = () -> sync.isClient()
                                || session.allowed() && session.backendAllowed(backend);
                        ModularSlot slot = new ModularSlot(inventory, control.index) {
                            @Override
                            public boolean canTakeStack(EntityPlayer actor) {
                                return allowed.getAsBoolean() && actor == player && super.canTakeStack(actor);
                            }

                            @Override
                            public boolean isItemValid(net.minecraft.item.ItemStack stack) {
                                return allowed.getAsBoolean() && super.isItemValid(stack);
                            }

                            @Override
                            public boolean isEnabled() {
                                return allowed.getAsBoolean() && super.isEnabled();
                            }
                        };
                        ItemSlotSH handler = new ItemSlotSH(slot) {
                            @Override
                            public void detectAndSendChanges(boolean init) {
                                if (allowed.getAsBoolean())
                                    super.detectAndSendChanges(init);
                                else
                                    player.closeScreen();
                            }

                            @Override
                            public void readOnServer(int id,
                                    PacketBuffer buffer) { /* Server never accepts client enable-state changes. */ }
                        };
                        sync.syncValue("slot." + control.id, handler);
                        widget = new ItemSlot().syncHandler(handler);
                    }
                }
                case "fluid" -> {
                    Backend backend = sync.isClient() ? null : session.backend(control.backend);
                    IFluidTank tank = sync.isClient()
                            ? new FluidTank(0)
                            : Objects.requireNonNull(backend.fluids.apply(player, control.index));
                    if (!sync.isClient() && !claimedTanks.add(tank))
                        throw new IllegalArgumentException("Two panel slots resolve to the same server tank");
                    FluidSlotSyncHandler handler = new FluidSlotSyncHandler(tank) {
                        /** Last capacity sent through this native handler's metadata channel. */
                        private int sentCapacity = -1;
                        @Override
                        public void detectAndSendChanges(boolean init) {
                            if (!session.allowed() || !session.backendAllowed(backend)) {
                                player.closeScreen();
                                return;
                            }
                            int capacity = tank.getCapacity();
                            if (init || capacity != sentCapacity) {
                                sentCapacity = capacity;
                                // The client mirror must know capacity before native fluid-value deserialization fills it.
                                syncToClient(31, buffer -> buffer.writeInt(capacity));
                            }
                            super.detectAndSendChanges(init);
                        }

                        @Override
                        public void readOnClient(int id, PacketBuffer buffer) {
                            if (id == 31)
                                ((FluidTank) tank).setCapacity(Math.max(0, buffer.readInt()));
                            else
                                super.readOnClient(id, buffer);
                        }

                        @Override
                        public void readOnServer(int id, PacketBuffer buffer) {
                            if (id == SYNC_CLICK && session.allowed() && session.backendAllowed(backend))
                                super.readOnServer(id, buffer);
                        }
                    };
                    sync.syncValue("slot." + control.id, handler);
                    widget = new FluidSlot().syncHandler(handler);
                }
                default -> throw new IllegalStateException("Unknown panel control");
            }
            if (palette != null) {
                if (widget instanceof TextWidget<?> text)
                    text.color(palette[1]).shadow(false);
                if (control.kind.equals("button")) {
                    widget.overlay(IKey.str(control.id).color(palette[1]).shadow(false))
                            .background(new com.cleanroommc.modularui.drawable.Rectangle().color(palette[2]))
                            .hoverBackground(new com.cleanroommc.modularui.drawable.Rectangle().color(palette[3]));
                }
            }
            panel.child(widget.pos(control.x, control.y).size(control.width, control.height));
        }
        return panel;
    }
}
