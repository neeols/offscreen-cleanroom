package com.sbancuz.offscreen.mixins.late;

import java.util.List;
import java.util.function.Consumer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import mezz.jei.bookmarks.BookmarkItem;
import mezz.jei.bookmarks.BookmarkList;
import mezz.jei.gui.overlay.IIngredientGridSource;
import mezz.jei.gui.overlay.bookmarks.group.BookmarkGroupOrganizer;

/**
 * Accesses HEI's shared bookmark model without copying the user's bookmarks. Listener lists are live; a window must
 * remove only the listeners it installed when it closes.
 */
@Mixin(value = BookmarkList.class, remap = false)
public interface HeiBookmarksAccessor {
    /**
     * Exposes bookmark-grid listeners for ownership tracking.
     *
     * @return live callbacks notified when the ingredient grid changes
     */
    @Accessor("listeners")
    List<IIngredientGridSource.Listener> getListeners();

    /**
     * Exposes bookmark-addition listeners for scoped cleanup.
     *
     * @return live callbacks notified when a bookmark is added
     */
    @Accessor("additionListeners")
    List<Consumer<BookmarkItem<?>>> getAdditionListeners();

    /**
     * Reads the shared bookmark grouping model.
     *
     * @return shared organizer that retains bookmark grouping across windows
     */
    @Accessor("bookmarkGroupOrganizer")
    BookmarkGroupOrganizer getGroupOrganizer();
}
