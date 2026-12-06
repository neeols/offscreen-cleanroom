package com.sbancuz.offscreen.mixins;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Selects optional mixins without eagerly loading their target classes.
 *
 * <p>
 * Core early mixins are always selected. Late integration mixins and the optional shader-context mixin are selected
 * only when the target class resource exists. This checks availability, not version compatibility; actual target
 * signatures are still enforced by the mixin configuration and runtime application.
 */
public final class OffscreenMixinPlugin implements IMixinConfigPlugin {
    /** Creates the plugin instance requested by the mixin configuration. */
    public OffscreenMixinPlugin() {}

    /**
     * Receives configuration startup; no extra initialization is required.
     *
     * @param mixinPackage configured mixin package
     */
    @Override
    public void onLoad(String mixinPackage) {}

    /**
     * Uses the reference mapper declared in the JSON configuration.
     *
     * @return null to keep the configured mapper
     */
    @Override
    public String getRefMapperConfig() {
        return null;
    }

    /**
     * Checks optional target presence using resources instead of Class.forName. Avoids triggering target static
     * initialization during transformation setup.
     *
     * @param targetClassName fully qualified target class name
     * @param mixinClassName fully qualified candidate mixin name
     * @return true for core early mixins or present optional targets
     */
    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".DemonicaContextMixin"))
            return getClass().getClassLoader().getResource(targetClassName.replace('.', '/') + ".class") != null;
        if (!mixinClassName.contains(".late."))
            return true;
        return getClass().getClassLoader().getResource(targetClassName.replace('.', '/') + ".class") != null;
    }

    /**
     * Leaves target sets unchanged; this plugin does not coordinate other configurations.
     *
     * @param myTargets targets selected by this configuration
     * @param otherTargets targets selected by other configurations
     */
    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    /**
     * Adds no dynamically discovered mixins beyond those listed in JSON.
     *
     * @return null to use only configured mixins
     */
    @Override
    public List<String> getMixins() {
        return null;
    }

    /**
     * Performs no custom bytecode mutation before normal mixin application.
     *
     * @param targetClassName target name
     * @param targetClass target bytecode tree
     * @param mixinClassName applying mixin name
     * @param info mixin metadata
     */
    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo info) {}

    /**
     * Performs no custom mutation after normal mixin application.
     *
     * @param targetClassName target name
     * @param targetClass transformed bytecode tree
     * @param mixinClassName applied mixin name
     * @param info mixin metadata
     */
    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo info) {}
}
