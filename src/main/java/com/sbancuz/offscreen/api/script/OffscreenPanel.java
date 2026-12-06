package com.sbancuz.offscreen.api.script;

import java.util.Objects;

import com.sbancuz.offscreen.integration.mui2.SyncedPanel;

/**
 * Common startup declaration for a native synchronized panel. The same script is required on both sides.
 */

public final class OffscreenPanel {
    /**
     * Common synchronized panel declaration.
     */
    private final SyncedPanel panel;
    /**
     * Stable declaration name.
     */
    private final String name;
    /**
     * Prevents resubmission of an already consumed draft.
     */
    private boolean submitted;
    /**
     * Starts a common synchronized-panel declaration.
     *
     * @param name unique factory
     * @param modId owner
     * @param width panel width
     * @param height panel height
     */
    OffscreenPanel(String name, String modId, int width, int height) {
        this.name = name;
        panel = SyncedPanel.panel(name, modId, width, height);
    }

    /**
     * Sets a flat panel, text and button palette before registration.
     *
     * @param background panel ARGB color
     * @param foreground text ARGB color
     * @param button button ARGB color
     * @param hovered hovered button ARGB color
     * @return this mutable declaration
     */

    public OffscreenPanel colors(int background, int foreground, int button, int hovered) {
        check();
        panel.colors(background, foreground, button, hovered);
        return this;
    }

    /**
     * Rejects access after this owner or builder has expired.
     */
    private void check() {
        if (submitted)
            throw new IllegalStateException("Panel was already submitted");
    }

    /**
     * Declares, reads or updates bounded session text through the current declaration or callback context.
     *
     * @param id text binding
     * @param initial default
     * @param maxLength UTF-16 limit
     * @return this declaration
     */

    public OffscreenPanel text(String id, String initial, int maxLength) {
        check();
        panel.text(id, initial, maxLength);
        return this;
    }

    /**
     * Declares a bounded number or updates its existing typed binding.
     *
     * @param id number binding
     * @param initial default
     * @param min minimum
     * @param max maximum
     * @return this declaration
     */

    public OffscreenPanel number(String id, double initial, double min, double max) {
        check();
        panel.number(id, initial, min, max);
        return this;
    }

    /**
     * Declares or updates a boolean binding.
     *
     * @param id flag binding
     * @param initial default
     * @return this declaration
     */

    public OffscreenPanel flag(String id, boolean initial) {
        check();
        panel.flag(id, initial);
        return this;
    }

    /**
     * Checks the initiating player on the server before opening and processing actions.
     *
     * @param permission authoritative predicate, evaluated on the server thread
     * @return this declaration
     */

    public OffscreenPanel permission(PlayerPermission permission) {
        check();
        Objects.requireNonNull(permission);
        panel.permission(player -> permission.allowed(new Player(player)));
        return this;
    }

    /** Server player access shared by native languages and ZenScript callbacks. */
    public static final class Player {
        /** Authoritative player; never supplied by the client. */
        private final net.minecraft.entity.player.EntityPlayer player;
        /**
         * Borrows the server player for the current callback.
         *
         * @param player authoritative player
         */
        private Player(net.minecraft.entity.player.EntityPlayer player) {
            this.player = player;
        }

        /**
         * Reads the authoritative game mode.
         *
         * @return whether the server player is in creative mode
         */
        public boolean isCreative() {
            return player.capabilities.isCreativeMode;
        }

        /**
         * Reads the player account name.
         *
         * @return player account name
         */
        public String getName() {
            return player.getName();
        }

        /**
         * Reads the stable player identifier.
         *
         * @return stable player UUID as text
         */
        public String getUuid() {
            return player.getUniqueID().toString();
        }

        /**
         * Checks the server's command permission rule.
         *
         * @param level required permission level
         * @param command command name
         * @return whether the player may use the command
         */
        public boolean hasPermission(int level, String command) {
            return player.canUseCommand(level, command);
        }

        /**
         * Borrows the Minecraft player for native addon code during the callback.
         *
         * @return borrowed Minecraft server player
         */
        public net.minecraft.entity.player.EntityPlayer nativePlayer() {
            return player;
        }
    }

    /** Server-side permission callback; declaring it never opens a screen. */

    @FunctionalInterface
    public interface PlayerPermission {
        /**
         * Checks server authority for the initiating player.
         *
         * @param player initiating player
         * @return whether this action is allowed
         */
        boolean allowed(Player player);
    }

    /**
     * Rejects client-originated edits to an existing binding; server callbacks may still update it.
     *
     * @param id declared value identifier
     * @return this declaration
     */

    public OffscreenPanel readOnly(String id) {
        check();
        panel.readOnly(id);
        return this;
    }

    /**
     * Adds a named server action without running it during registration.
     *
     * @param id action binding
     * @param action server callback
     * @return this declaration
     */

    public OffscreenPanel action(String id, Action action) {
        check();
        Objects.requireNonNull(action);
        panel.action(id, context -> action.run(new Context(context)));
        return this;
    }

    /**
     * Sets the callback for accepted value changes.
     *
     * @param id value binding
     * @param action accepted-change server callback
     * @return this declaration
     */

    public OffscreenPanel changed(String id, Action action) {
        check();
        Objects.requireNonNull(action);
        panel.changed(id, context -> action.run(new Context(context)));
        return this;
    }

    /**
     * Adds a native control bound to a declared value or action.
     *
     * @param kind label, button, text, slider or checkbox
     * @param id control ID (button/check label)
     * @param binding value/action name, or literal label
     * @param x left
     * @param y top
     * @param width width
     * @param height height
     * @return this declaration
     */

    public OffscreenPanel control(String kind, String id, String binding, int x, int y, int width, int height) {
        check();
        panel.control(kind, id, binding, x, y, width, height);
        return this;
    }

    /**
     * Declares a native item slot backed by existing server storage.
     *
     * @param id slot ID
     * @param binding server binding name, or player
     * @param index existing slot
     * @param x left
     * @param y top
     * @return this declaration
     */

    public OffscreenPanel itemSlot(String id, String binding, int index, int x, int y) {
        check();
        panel.itemSlot(id, binding, index, x, y);
        return this;
    }

    /**
     * Declares a native fluid slot backed by an existing server tank.
     *
     * @param id slot ID
     * @param binding addon server tank binding
     * @param index existing tank
     * @param x left
     * @param y top
     * @return this declaration
     */

    public OffscreenPanel fluidSlot(String id, String binding, int index, int x, int y) {
        check();
        panel.fluidSlot(id, binding, index, x, y);
        return this;
    }

    /**
     * Adds the player’s existing main inventory and hotbar slots.
     *
     * @param x inventory left
     * @param y inventory top
     * @return this declaration
     */

    public OffscreenPanel playerInventory(int x, int y) {
        check();
        panel.playerInventory(x, y);
        return this;
    }

    /**
     * Seals this declaration and registers the factory immediately.
     *
     * @return name to pass to Windows.openSynchronized on the client
     */

    public String register() {
        check();
        submitted = true;
        panel.register();
        return name;
    }
    /**
     * Server-only callback; its context expires on return even when the callback throws.
     */

    @FunctionalInterface
    public interface Action {
        /**
         * Updates run.
         *
         * @param context borrowed authoritative session
         */
        void run(Context context);
    }

    /**
     * Borrowed server value access; retaining this wrapper does not extend the session or callback lifetime.
     */

    public static final class Context {
        /**
         * Context.
         */
        private final SyncedPanel.Context context;
        /**
         * Borrows the authoritative session for one callback.
         *
         * @param context context
         */
        private Context(SyncedPanel.Context context) {
            this.context = context;
        }

        /**
         * Borrows the server player for this callback.
         *
         * @return the authoritative player during this callback; the session lifetime is not extended
         */

        public Player getPlayer() {
            return new Player(context.player());
        }

        /**
         * Declares, reads or updates bounded session text through the current declaration or callback context.
         *
         * @param id binding
         * @return authoritative text
         */

        public String text(String id) {
            return context.text(id);
        }

        /**
         * Declares, reads or updates bounded session text through the current declaration or callback context.
         *
         * @param id binding
         * @param value bounded text
         */

        public void text(String id, String value) {
            context.text(id, value);
        }

        /**
         * Declares a bounded number or updates its existing typed binding.
         *
         * @param id binding
         * @return authoritative number
         */

        public double number(String id) {
            return context.number(id);
        }

        /**
         * Declares a bounded number or updates its existing typed binding.
         *
         * @param id binding
         * @param value bounded number
         */

        public void number(String id, double value) {
            context.number(id, value);
        }

        /**
         * Declares or updates a boolean binding.
         *
         * @param id binding
         * @return authoritative flag
         */

        public boolean flag(String id) {
            return context.flag(id);
        }

        /**
         * Declares or updates a boolean binding.
         *
         * @param id binding
         * @param value replacement
         */

        public void flag(String id, boolean value) {
            context.flag(id, value);
        }
    }
}
