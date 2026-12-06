package com.sbancuz.offscreen.compat.crafttweaker;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import crafttweaker.zenscript.GlobalRegistry;
import stanhebben.zenscript.symbols.SymbolType;
import stanhebben.zenscript.type.ZenTypeNative;
import stanhebben.zenscript.type.natives.JavaMethod;
import stanhebben.zenscript.type.natives.ZenNativeMember;

/**
 * Optional ZenScript bindings for the shared API. Only this package loads CraftTweaker compiler classes. The compiler
 * emits calls to the original shared objects; no second window owner or callback lifecycle is created.
 */
public final class ZenScriptIntegration {
    /** Guards against duplicate Forge or test registration. */
    private static boolean registered;

    /** Static integration entry point. */
    private ZenScriptIntegration() {}

    /**
     * Registers the explicit scripting surface before startup scripts compile. Call only when CraftTweaker is loaded.
     * All types enter the registry before their methods are resolved, so callbacks and cyclic return types agree.
     */
    public static synchronized void register() {
        if (registered)
            return;
        try {
            List<String[]> bindings;
            try (var input = Objects.requireNonNull(ZenScriptIntegration.class
                    .getResourceAsStream("/assets/offscreencleanroom/zenscript-bindings.tsv"));
                    var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                bindings = reader.lines().filter(line -> !line.isBlank()).map(line -> line.split("\\|", -1)).toList();
            }
            var registry = GlobalRegistry.getTypes();
            Map<String, BoundType> types = new HashMap<>();
            for (String[] row : bindings) {
                if (!row[0].equals("T"))
                    continue;
                Class<?> cls = Class.forName(row[1], false, ZenScriptIntegration.class.getClassLoader());
                BoundType type = new BoundType(cls, row[2]);
                types.put(row[1], type);
                registry.getTypeMap().put(cls, type);
            }
            for (BoundType type : types.values())
                type.complete(registry);
            for (String[] row : bindings) {
                if (row[0].equals("T"))
                    continue;
                BoundType type = Objects.requireNonNull(types.get(row[1]), row[1]);
                Method method = Arrays.stream(type.getNativeClass().getDeclaredMethods())
                        .filter(candidate -> signature(candidate).equals(row[2])).findFirst().orElseThrow(
                                () -> new IllegalStateException("Missing ZenScript binding: " + Arrays.toString(row)));
                var methods = Modifier.isStatic(method.getModifiers()) ? type.getStaticMembers() : type.getMembers();
                String name = row[0].equals("M") || row[3].isEmpty() ? method.getName() : row[3];
                ZenNativeMember member = methods.computeIfAbsent(name, ignored -> new ZenNativeMember());
                JavaMethod target = new JavaMethod(method, registry);
                switch (row[0]) {
                    case "M" -> member.addMethod(target);
                    case "G" -> member.setGetter(target);
                    case "S" -> member.setSetter(target);
                    default -> throw new IllegalStateException("Unknown ZenScript binding " + row[0]);
                }
            }
            for (BoundType type : types.values())
                GlobalRegistry.getRoot().put(type.getName(), new SymbolType(type), GlobalRegistry.getErrors());
            registered = true;
        } catch (Exception failure) {
            throw new IllegalStateException("Unable to register Offscreen ZenScript bindings", failure);
        }
    }

    /**
     * Identifies an overload without relying on reflection ordering.
     *
     * @param method shared API method
     * @return method name and JVM parameter class names
     */
    private static String signature(Method method) {
        return method.getName() + Arrays.stream(method.getParameterTypes()).map(Class::getName)
                .collect(Collectors.joining(",", "(", ")"));
    }

    /** Compiler type whose script name is independent of the Java package and its annotations. */
    private static final class BoundType extends ZenTypeNative {
        /** Public script namespace retained across Java API renames. */
        private final String name;

        /**
         * Binds the existing Java type directly.
         *
         * @param cls shared Java class or callback interface
         * @param name public ZenScript name
         */
        private BoundType(Class<?> cls, String name) {
            super(cls);
            this.name = name;
        }

        /**
         * Supplies the stable script name.
         *
         * @return public ZenScript namespace
         */
        @Override
        public String getName() {
            return name;
        }
    }
}
