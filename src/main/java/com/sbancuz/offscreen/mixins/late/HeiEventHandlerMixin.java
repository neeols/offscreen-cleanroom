package com.sbancuz.offscreen.mixins.late;

import com.sbancuz.offscreen.integration.nei.NeiScope;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import mezz.jei.gui.GuiEventHandler;

/**
 * Routes Forge events to the active detached HEI handler. The identity check is essential: forwarding invokes these
 * hooks again on the destination handler, which must then execute normally rather than recursively forwarding to
 * itself. Without an active scope, every hook leaves the main handler alone.
 */
@Mixin(value = GuiEventHandler.class, remap = false)
public class HeiEventHandlerMixin {
    /**
     * Retains the original empty constructor; this mixin is transformed into its target, not instantiated by addons.
     */
    public HeiEventHandlerMixin() {}

    /**
     * Routes overlay visibility changes to the active window.
     *
     * @param event requested visibility change
     * @param ci cancels duplicate work in the original handler after forwarding
     */
    @Inject(method = "onOverlayToggle", at = @At("HEAD"), cancellable = true)
    private void offscreen$onOverlayToggle(mezz.jei.config.OverlayToggleEvent event, CallbackInfo ci) {
        NeiScope scope = NeiScope.active();
        if (scope != null && scope.events() != (Object) this) {
            scope.events().onOverlayToggle(event);
            ci.cancel();
        }
    }

    /**
     * Lets the detached handler initialize its own layout for the screen.
     *
     * @param event screen initialization result
     * @param ci cancellation handle for the outer handler
     */
    @Inject(method = "onGuiInit", at = @At("HEAD"), cancellable = true)
    private void offscreen$onGuiInit(net.minecraftforge.client.event.GuiScreenEvent.InitGuiEvent.Post event,
            CallbackInfo ci) {
        NeiScope scope = NeiScope.active();
        if (scope != null && scope.events() != (Object) this) {
            scope.events().onGuiInit(event);
            ci.cancel();
        }
    }

    /**
     * Sends hosted navigation to its own handler.
     *
     * @param event proposed screen change
     * @param ci cancellation handle for duplicate outer handling
     */
    @Inject(method = "onGuiOpen", at = @At("HEAD"), cancellable = true)
    private void offscreen$onGuiOpen(net.minecraftforge.client.event.GuiOpenEvent event, CallbackInfo ci) {
        NeiScope scope = NeiScope.active();
        if (scope != null && scope.events() != (Object) this) {
            scope.events().onGuiOpen(event);
            ci.cancel();
        }
    }

    /**
     * Routes the background phase and rejects a second background draw in the same scope.
     *
     * @param event screen background draw notification
     * @param ci cancels forwarding duplicates or a background already accepted by the scope
     */
    @Inject(method = "onDrawBackgroundEventPost", at = @At("HEAD"), cancellable = true)
    private void offscreen$onDrawBackgroundEventPost(
            net.minecraftforge.client.event.GuiScreenEvent.BackgroundDrawnEvent event, CallbackInfo ci) {
        NeiScope scope = NeiScope.active();
        if (scope != null && scope.events() != (Object) this) {
            scope.events().onDrawBackgroundEventPost(event);
            ci.cancel();
        } else if (scope != null && !scope.acceptBackgroundDraw()) {
            ci.cancel();
        }
    }

    /**
     * Routes container foreground decorations to the detached overlay.
     *
     * @param event container foreground phase
     * @param ci cancellation handle after forwarding
     */
    @Inject(method = "onDrawForegroundEvent", at = @At("HEAD"), cancellable = true)
    private void offscreen$onDrawForegroundEvent(net.minecraftforge.client.event.GuiContainerEvent.DrawForeground event,
            CallbackInfo ci) {
        NeiScope scope = NeiScope.active();
        if (scope != null && scope.events() != (Object) this) {
            scope.events().onDrawForegroundEvent(event);
            ci.cancel();
        }
    }

    /**
     * Routes the final screen draw phase, including HEI's overlay work.
     *
     * @param event completed screen draw
     * @param ci cancellation handle after forwarding
     */
    @Inject(method = "onDrawScreenEventPost", at = @At("HEAD"), cancellable = true)
    private void offscreen$onDrawScreenEventPost(
            net.minecraftforge.client.event.GuiScreenEvent.DrawScreenEvent.Post event, CallbackInfo ci) {
        NeiScope scope = NeiScope.active();
        if (scope != null && scope.events() != (Object) this) {
            scope.events().onDrawScreenEventPost(event);
            ci.cancel();
        }
    }

    /**
     * Lets the active handler react to shared bookmark changes with its own layout.
     *
     * @param event bookmark change notification
     * @param ci cancellation handle after forwarding
     */
    @Inject(method = "onBookmarkUpdateEvent", at = @At("HEAD"), cancellable = true)
    private void offscreen$onBookmarkUpdateEvent(mezz.jei.gui.BookmarkUpdateEvent event, CallbackInfo ci) {
        NeiScope scope = NeiScope.active();
        if (scope != null && scope.events() != (Object) this) {
            scope.events().onBookmarkUpdateEvent(event);
            ci.cancel();
        }
    }
}
