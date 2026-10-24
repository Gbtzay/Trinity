package org.trinityloader.core;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Manages reflection and lifecycle invocation for Fabric entrypoints.
 * Common initialization (P2) and environment-specific initialization (P3) are
 * dispatched separately so they can be aligned with NeoForge's lifecycle.
 */
public class FabricLifecycleManager {
    private final ClassLoader classLoader;
    private final Map<String, Object> instances = new LinkedHashMap<>();
    private final Set<String> commonInitialized = new LinkedHashSet<>();
    private final Set<String> environmentInitialized = new LinkedHashSet<>();

    public FabricLifecycleManager(ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader must not be null");
    }

    /**
     * Runs both lifecycle stages in order. Kept for callers that do not need
     * explicit P2/P3 separation.
     */
    public void initializeMods(List<ModMetadata> mods, EnvType envType) {
        initializeCommon(mods);
        initializeEnvironment(mods, envType);
    }

    public void initializeCommon(List<ModMetadata> mods) {
        forEachEntrypoint(mods, ModMetadata.KEY_MAIN, entrypoint -> {
            if (!commonInitialized.add(entrypoint)) {
                return;
            }
            Object instance = instantiate(entrypoint);
            if (instance == null) {
                return;
            }
            try {
                if (instance instanceof Method staticInit) {
                    // Class::method entrypoint form (e.g. NetworkingImpl::init).
                    staticInit.invoke(null);
                } else if (instance instanceof ModInitializer initializer) {
                    initializer.onInitialize();
                } else {
                    invokeMethodIfExists(instance, "onInitialize");
                }
            } catch (Exception | LinkageError e) {
                // LinkageError keeps one incompatible entrypoint (e.g. an impl
                // extending a NeoForge-finalized class) from killing the whole
                // launch; the failure is logged for per-module attribution.
                reportFailure(entrypoint, "onInitialize", e);
            }
        });
    }

    public void initializeEnvironment(List<ModMetadata> mods, EnvType envType) {
        Objects.requireNonNull(envType, "envType must not be null");
        // Dispatch the environment's own key plus main-keyed entrypoints: a
        // class registered under "main" may implement the environment hook
        // directly (invoked only if the method exists).
        forEachEntrypoint(mods, envType == EnvType.CLIENT
            ? ModMetadata.KEY_CLIENT : ModMetadata.KEY_SERVER, entrypoint -> dispatchEnvironment(entrypoint, envType));
        forEachEntrypoint(mods, ModMetadata.KEY_MAIN, entrypoint -> dispatchEnvironment(entrypoint, envType));
    }

    private void dispatchEnvironment(String entrypoint, EnvType envType) {
        String dedupeKey = entrypoint + "@" + envType;
        if (!environmentInitialized.add(dedupeKey)) {
            return;
        }
        Object instance = instantiate(entrypoint);
        if (instance == null) {
            return;
        }
        try {
            if (envType == EnvType.CLIENT) {
                if (instance instanceof Method staticInit) {
                    staticInit.invoke(null);
                } else if (instance instanceof ClientModInitializer clientInit) {
                    clientInit.onInitializeClient();
                } else {
                    invokeMethodIfExists(instance, "onInitializeClient");
                }
            } else {
                if (instance instanceof Method staticInit) {
                    staticInit.invoke(null);
                } else if (instance instanceof DedicatedServerModInitializer serverInit) {
                    serverInit.onInitializeServer();
                } else {
                    invokeMethodIfExists(instance, "onInitializeServer");
                }
            }
        } catch (Exception | LinkageError e) {
            reportFailure(entrypoint, envType == EnvType.CLIENT
                ? "onInitializeClient" : "onInitializeServer", e);
        }
    }

    private void forEachEntrypoint(List<ModMetadata> mods, String key, Consumer<String> action) {
        if (mods == null) {
            return;
        }
        for (ModMetadata mod : mods) {
            if (mod.type() != ModType.FABRIC) {
                continue;
            }
            for (String entrypoint : mod.lifecycleEntrypoints().getOrDefault(key, List.of())) {
                action.accept(entrypoint);
            }
        }
    }

    private Object instantiate(String entrypoint) {
        Object cached = instances.get(entrypoint);
        if (cached != null) {
            return cached;
        }
        try {
            Object target;
            if (entrypoint.contains("::")) {
                // Fabric's Class::method entrypoint form: a static no-arg
                // method invoked instead of a constructor.
                int sep = entrypoint.indexOf("::");
                Class<?> clazz = classLoader.loadClass(entrypoint.substring(0, sep));
                target = clazz.getMethod(entrypoint.substring(sep + 2));
            } else {
                Class<?> clazz = classLoader.loadClass(entrypoint);
                target = clazz.getDeclaredConstructor().newInstance();
            }
            instances.put(entrypoint, target);
            return target;
        } catch (Exception | LinkageError e) {
            // LinkageError covers entrypoints that reference APIs absent in
            // this environment (e.g. client classes on a dedicated server).
            System.err.println("[Trinity] Failed to instantiate Fabric entrypoint " + entrypoint + ": " + e);
            TrinityDegradations.record("entrypoint-load " + entrypoint, e);
            return null;
        }
    }

    private void invokeMethodIfExists(Object instance, String methodName) throws Exception {
        try {
            Method method = instance.getClass().getMethod(methodName);
            method.invoke(instance);
        } catch (NoSuchMethodException ignored) {
            // Entrypoint does not implement this lifecycle hook.
        }
    }

    private void reportFailure(String entrypoint, String method, Throwable e) {
        System.err.println("[Trinity] Failed to invoke " + method + " on Fabric entrypoint "
            + entrypoint + ": " + e);
        e.printStackTrace();
        TrinityDegradations.record("entrypoint " + entrypoint + "." + method, e);
    }
}
