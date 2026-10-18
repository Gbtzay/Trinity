package org.trinityloader.core;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;

/**
 * Manages reflection and lifecycle invocation for Fabric entrypoints.
 */
public class FabricLifecycleManager {
    private final ClassLoader classLoader;

    public FabricLifecycleManager(ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader must not be null");
    }

    public void initializeMods(List<ModMetadata> mods, EnvType envType) {
        if (mods == null) return;
        for (ModMetadata mod : mods) {
            if (mod.type() != ModType.FABRIC) continue;
            for (String entrypoint : mod.entrypoints()) {
                invokeEntrypoint(entrypoint, envType);
            }
        }
    }

    private void invokeEntrypoint(String entrypointClass, EnvType envType) {
        try {
            Class<?> clazz = classLoader.loadClass(entrypointClass);
            Object instance = clazz.getDeclaredConstructor().newInstance();

            // 1. Common ModInitializer
            if (instance instanceof ModInitializer initializer) {
                initializer.onInitialize();
            } else {
                invokeMethodIfExists(instance, "onInitialize");
            }

            // 2. ClientModInitializer
            if (envType == EnvType.CLIENT) {
                if (instance instanceof ClientModInitializer clientInit) {
                    clientInit.onInitializeClient();
                } else {
                    invokeMethodIfExists(instance, "onInitializeClient");
                }
            }

            // 3. DedicatedServerModInitializer
            if (envType == EnvType.SERVER) {
                if (instance instanceof DedicatedServerModInitializer serverInit) {
                    serverInit.onInitializeServer();
                } else {
                    invokeMethodIfExists(instance, "onInitializeServer");
                }
            }
        } catch (Exception e) {
            System.err.println("[Trinity] Failed to initialize Fabric entrypoint " + entrypointClass + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void invokeMethodIfExists(Object instance, String methodName) {
        try {
            Method m = instance.getClass().getMethod(methodName);
            m.invoke(instance);
        } catch (NoSuchMethodException ignored) {
            // Not implemented by this class
        } catch (Exception e) {
            System.err.println("[Trinity] Error invoking " + methodName + " on " + instance.getClass().getName());
        }
    }
}
