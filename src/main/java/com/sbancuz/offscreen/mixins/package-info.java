/**
 * Mixin selection and runtime bridges into Minecraft and optional UI providers. The plugin checks target availability
 * before applying optional hooks. Early hooks belong to base-client startup; late hooks adapt ModularUI and HEI after
 * mod discovery.
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen.mixins;
