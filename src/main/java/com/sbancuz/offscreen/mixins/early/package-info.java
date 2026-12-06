/**
 * Hooks applied to Minecraft and the optional early GL cache integration. A mixin adds a narrow interception or
 * accessor to another class as that class loads; these are runtime bridges, not screen classes that callers should
 * instantiate. Client hooks preserve the primary window's normal behavior outside a hosted scope.
 */
package com.sbancuz.offscreen.mixins.early;
