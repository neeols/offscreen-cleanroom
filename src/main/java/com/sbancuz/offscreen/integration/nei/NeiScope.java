package com.sbancuz.offscreen.integration.nei;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.sbancuz.offscreen.mixins.late.HeiBookmarksAccessor;
import com.sbancuz.offscreen.mixins.late.HeiFilterAccessor;
import com.sbancuz.offscreen.mixins.late.HeiGuiHandlerAccessor;
import com.sbancuz.offscreen.mixins.late.HeiGuiScreenHelperAccessor;
import com.sbancuz.offscreen.mixins.late.HeiInternalAccessor;
import com.sbancuz.offscreen.scope.Scope;

import net.minecraft.client.gui.inventory.GuiContainer;

import mezz.jei.Internal;
import mezz.jei.api.recipe.transfer.IAutocraftingHandler;
import mezz.jei.bookmarks.BookmarkList;
import mezz.jei.config.Config;
import mezz.jei.gui.GuiEventHandler;
import mezz.jei.gui.GuiScreenHelper;
import mezz.jei.gui.ghost.GhostIngredientDragManager;
import mezz.jei.gui.overlay.IngredientListOverlay;
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay;
import mezz.jei.gui.overlay.bookmarks.LeftAreaDispatcher;
import mezz.jei.gui.overlay.bookmarks.group.BookmarkGroupOrganizer;
import mezz.jei.gui.recipes.RecipesGui;
import mezz.jei.ingredients.IngredientFilter;
import mezz.jei.input.InputHandler;
import mezz.jei.runtime.JeiRuntime;

/**
 * Owns one window's HEI overlay/input objects while borrowing HEI's shared registries.
 *
 * <p>
 * HEI normally exposes one global runtime. Entry temporarily installs this window's runtime, search text, bookmark
 * organizer, and selected listeners; restoration returns the main/outer runtime. Recipe and ingredient data remain
 * shared. Window-local UI listeners are tracked explicitly so closing a window does not leave callbacks retained by the
 * shared filter/bookmark objects.
 *
 * <p>
 * All operations are client-thread-only. Same-instance nested entries are counted; only the outermost entry installs
 * state and the final restoration returns it. A new parent runtime after reload causes local UI objects to be rebuilt.
 */
public final class NeiScope implements Scope {
    /** Scope currently lending HEI's globals to a hosted action. */
    private static NeiScope active;
    /** Retained compatibility supplier; this implementation currently does not query it. */
    private final Supplier<GuiContainer> containerSupplier;
    /** Listener ownership records for shared filter/bookmark lists. */
    private final List<ListenerLease<?>> leases = new ArrayList<>();
    /** Runtime whose shared registries were used to build local UI objects. */
    private JeiRuntime parentRuntime;
    /** Window-local runtime containing overlays, recipe navigation, and shared registries. */
    private JeiRuntime runtime;
    /** Borrowed ingredient filter shared with the parent runtime. */
    private IngredientFilter filter;
    /** Borrowed bookmark data, with organizer state swapped while scoped. */
    private BookmarkList bookmarks;
    /** This window's bookmark group/selection organizer. */
    private BookmarkGroupOrganizer organizer;
    /** Local drawing-event handler, not registered as a second global Forge handler. */
    private GuiEventHandler events;
    /** Local HEI mouse/keyboard dispatcher. */
    private InputHandler input;
    /** Window-local ingredient list overlay. */
    private IngredientListOverlay overlay;
    /** Search text retained between this window's scoped actions. */
    private String filterText = "";
    /** Outer runtime's search text saved at entry. */
    private String savedFilter;
    /** Outer runtime reference, also marking whether global state was installed. */
    private JeiRuntime savedRuntime;
    /** Outer bookmark organizer saved at entry. */
    private BookmarkGroupOrganizer savedOrganizer;
    /** Previous active offscreen scope, possibly null for the main runtime. */
    private NeiScope savedScope;
    /** Number of unmatched same-instance entries. */
    private int depth;
    /** Whether wrapper drawing is inside a background/post-screen event sequence. */
    private boolean drawing;
    /** Whether that draw sequence has already delivered its HEI background event. */
    private boolean backgroundDrawn;

    /**
     * Creates a lazy scope without constructing overlays or touching HEI globals.
     *
     * @param containerSupplier retained current-container supplier for compatibility
     */
    public NeiScope(Supplier<GuiContainer> containerSupplier) {
        this.containerSupplier = containerSupplier;
    }

    /**
     * Exposes the scope currently borrowing global HEI state.
     *
     * @return active scope, or null during ordinary main-window work
     */
    public static NeiScope active() {
        return active;
    }

    /**
     * Borrows the local drawing handler after successful runtime initialization.
     *
     * @return local handler, or null before initialization/after disposal
     */
    public GuiEventHandler events() {
        return events;
    }

    /**
     * Borrows the local input dispatcher.
     *
     * @return local dispatcher, or null before initialization/after disposal
     */
    public InputHandler input() {
        return input;
    }

    /**
     * Borrows the local ingredient overlay for tick/draw work.
     *
     * @return overlay, or null before initialization/after disposal
     */
    public IngredientListOverlay overlay() {
        return overlay;
    }

    /** Starts one wrapper draw sequence and clears its duplicate-background guard. */
    void beginDraw() {
        drawing = true;
        backgroundDrawn = false;
    }

    /** Ends drawing and clears transient guards, including after delegate failure. */
    void endDraw() {
        drawing = false;
        backgroundDrawn = false;
    }

    /**
     * Reports whether the current draw sequence has accepted a background event.
     *
     * @return true if the current draw sequence has accepted a background event
     */
    boolean backgroundDrawn() {
        return backgroundDrawn;
    }

    /**
     * Accepts the first HEI background event in a wrapper frame and suppresses duplicates. Outside a guarded draw
     * sequence events remain unrestricted.
     *
     * @return true when the background handler should execute
     */
    public boolean acceptBackgroundDraw() {
        if (!drawing)
            return true;
        if (backgroundDrawn)
            return false;
        backgroundDrawn = true;
        return true;
    }

    /**
     * Builds window-local UI around shared parent registries, recording newly added listeners. Partial construction
     * failures capture/remove owned listeners before propagating. The shared bookmark organizer is restored even if a
     * constructor changes it.
     *
     * @param parent initialized HEI runtime whose registries and handlers are borrowed
     */
    private void initialize(JeiRuntime parent) {
        parentRuntime = parent;
        filterText = Config.getFilterText();
        filter = parent.getIngredientFilter();
        bookmarks = Internal.getBookmarkList();
        HeiFilterAccessor filterAccess = (HeiFilterAccessor) filter;
        HeiBookmarksAccessor bookmarkAccess = (HeiBookmarksAccessor) bookmarks;
        // Filter listeners must see only the active window's search changes.
        // Bookmark listeners remain shared so real bookmark edits reach all views.
        leases.add(new ListenerLease<>(filterAccess.getListeners(), true));
        leases.add(new ListenerLease<>(filterAccess.getCollapsedStateListeners(), true));
        leases.add(new ListenerLease<>(bookmarkAccess.getListeners(), false));
        leases.add(new ListenerLease<>(bookmarkAccess.getAdditionListeners(), false));
        BookmarkGroupOrganizer previousOrganizer = bookmarkAccess.getGroupOrganizer();
        try {
            GuiScreenHelper original = ((HeiGuiHandlerAccessor) HeiInternalAccessor.getGuiEventHandler())
                    .getGuiScreenHelper();
            HeiGuiScreenHelperAccessor helper = (HeiGuiScreenHelperAccessor) original;
            var registry = Internal.getIngredientRegistry();
            GuiScreenHelper screens = new GuiScreenHelper(registry, helper.getGlobalGuiHandlers(),
                    helper.getAdvancedGuiHandlers(), helper.getGhostIngredientHandlers(),
                    helper.getSlotIngredientProviders(), helper.getGuiScreenHandlers());
            GhostIngredientDragManager ghosts = new GhostIngredientDragManager(screens, registry);
            overlay = new IngredientListOverlay(filter, registry, screens, ghosts);
            BookmarkOverlay bookmarkOverlay = new BookmarkOverlay(bookmarks, Internal.getHelpers().getGuiHelper(),
                    screens);
            organizer = bookmarkAccess.getGroupOrganizer();
            RecipesGui recipes = new RecipesGui(parent.getRecipeRegistry(), registry);
            runtime = new JeiRuntime(parent.getRecipeRegistry(), overlay, bookmarkOverlay, recipes, filter,
                    parent.getSearchIndexBuilderFactory()) {
                /** @return the parent's autocrafting integration rather than another independent handler */
                @Override
                public IAutocraftingHandler getAutocraftingHandler() {
                    return parent.getAutocraftingHandler();
                }
            };
            LeftAreaDispatcher left = new LeftAreaDispatcher(screens);
            left.addContent(bookmarkOverlay);
            events = new GuiEventHandler(screens, left, overlay, parent.getRecipeRegistry(), ghosts);
            input = new InputHandler(runtime, registry, overlay, screens, left, bookmarks, ghosts);
        } catch (RuntimeException | Error failure) {
            leases.forEach(ListenerLease::capture);
            dispose();
            throw failure;
        } finally {
            bookmarks.setGroupOrganizer(previousOrganizer);
        }
        leases.forEach(ListenerLease::capture);
    }

    /**
     * Installs local HEI state on the outermost entry, or counts a nested entry. If HEI has no runtime yet, records a
     * balanced no-op entry. Failed installation attempts restoration and preserves any restoration error as a
     * suppressed exception.
     */
    @Override
    public void enter() {
        if (depth > 0) {
            depth++;
            return;
        }
        JeiRuntime current = Internal.getRuntime();
        if (current == null) {
            depth = 1;
            return;
        }
        if (runtime == null || (active == null && current != parentRuntime)) {
            dispose();
            initialize(current);
        }
        savedScope = active;
        savedRuntime = current;
        savedFilter = Config.getFilterText();
        savedOrganizer = ((HeiBookmarksAccessor) bookmarks).getGroupOrganizer();
        try {
            HeiInternalAccessor.setRuntime(runtime);
            bookmarks.setGroupOrganizer(organizer);
            active = this;
            leases.forEach(ListenerLease::enter);
            Config.setFilterText(filterText);
            depth = 1;
        } catch (RuntimeException | Error failure) {
            try {
                restoreState();
            } catch (RuntimeException | Error restoreFailure) {
                failure.addSuppressed(restoreFailure);
            }
            throw failure;
        }
    }

    /**
     * Balances an entry and restores outer state only when the nesting depth reaches zero. Saves this window's edited
     * search text first so it persists into the next action.
     */
    @Override
    public void restore() {
        if (depth == 0 || --depth > 0 || savedRuntime == null)
            return;
        filterText = Config.getFilterText();
        restoreState();
    }

    /**
     * Returns runtime, organizer, search text, listeners, and active-scope identity. Nested finally blocks attempt
     * later restoration stages even if an earlier stage fails.
     */
    private void restoreState() {
        try {
            HeiInternalAccessor.setRuntime(savedRuntime);
        } finally {
            try {
                bookmarks.setGroupOrganizer(savedOrganizer);
            } finally {
                try {
                    Config.setFilterText(savedFilter);
                } finally {
                    try {
                        leases.forEach(ListenerLease::restore);
                    } finally {
                        active = savedScope;
                        savedRuntime = null;
                        savedScope = null;
                        savedOrganizer = null;
                        savedFilter = null;
                    }
                }
            }
        }
    }

    /**
     * Unwinds entries, removes only owned listeners, and releases local runtime/UI references. Shared registries and
     * bookmark data are borrowed and must not be globally disposed.
     */
    @Override
    public void dispose() {
        while (depth > 0)
            restore();
        leases.forEach(ListenerLease::close);
        leases.clear();
        runtime = null;
        input = null;
        events = null;
        overlay = null;
        organizer = null;
        parentRuntime = null;
    }

    /**
     * Tracks callbacks appended to a shared list by this window's UI constructors.
     *
     * <p>
     * Isolated lists are swapped during entry; shared lists retain callbacks until closure. Comparison uses normal list
     * equality semantics. Construction and capture must bracket only the intended UI creation on the client thread.
     *
     * @param <T> listener interface stored by the shared list
     */
    static final class ListenerLease<T> {
        /** Actual shared list mutated by HEI and this lease. */
        private final List<T> target;
        /** List contents before constructing window-local UI. */
        private final List<T> before;
        /** Newly added listeners identified during capture. */
        private List<T> owned = List.of();
        /** Outer active list contents while this isolated lease is entered. */
        private List<T> saved;
        /** Whether only this window's listeners should run during its scoped actions. */
        private final boolean isolated;
        /**
         * Records the pre-construction list before a UI constructor adds callbacks.
         *
         * @param target shared mutable listener list
         * @param isolated true to swap listeners per scope; false for shared notifications
         */
        ListenerLease(List<T> target, boolean isolated) {
            this.isolated = isolated;
            this.target = target;
            this.before = new ArrayList<>(target);
        }

        /** Identifies added listeners and removes isolated ones until their window enters. */
        void capture() {
            owned = new ArrayList<>(target);
            owned.removeAll(before);
            if (isolated)
                target.removeAll(owned);
        }

        /** Saves the outer list and installs owned listeners for an isolated lease. */
        void enter() {
            if (!isolated)
                return;
            saved = new ArrayList<>(target);
            target.clear();
            target.addAll(owned);
        }

        /** Restores the saved list once; no-op for an unentered or non-isolated lease. */
        void restore() {
            if (saved == null)
                return;
            target.clear();
            target.addAll(saved);
            saved = null;
        }

        /** Restores any borrowed list, then removes owned listeners without removing others. */
        void close() {
            restore();
            target.removeAll(owned);
        }
    }
}
