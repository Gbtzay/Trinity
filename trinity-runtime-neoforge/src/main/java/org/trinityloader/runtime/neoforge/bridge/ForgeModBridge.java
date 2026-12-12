package org.trinityloader.runtime.neoforge.bridge;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.BootstrapResult;
import org.trinityloader.core.TrinityDegradations;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Discovers @net.minecraftforge.fml.common.Mod entrypoints in ModType.FORGE jars,
 * instantiates them on the game classloader, and bridges NeoForge client screen
 * events to MinecraftForge.EVENT_BUS.
 */
public final class ForgeModBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("TrinityForge");
    private static final String FORGE_MOD_DESC = "Lnet/minecraftforge/fml/common/Mod;";
    private static final Set<String> DISCOVERED_FORGE_MODS = Collections.synchronizedSet(new LinkedHashSet<>());
    private static final Set<String> INITIALIZED_FORGE_MODS = Collections.synchronizedSet(new LinkedHashSet<>());

    private ForgeModBridge() {}

    public static Set<String> discoveredForgeMods() {
        return Set.copyOf(DISCOVERED_FORGE_MODS);
    }

    public static Set<String> initializedForgeMods() {
        return Set.copyOf(INITIALIZED_FORGE_MODS);
    }

    public static void dispatchForgeMods(BootstrapResult result, boolean isClient) {
        if (result == null) {
            return;
        }
        List<ModMetadata> forgeMods = result.mods().stream()
            .filter(mod -> mod.type() == ModType.FORGE && mod.sourceFile() != null && Files.isRegularFile(mod.sourceFile()))
            .toList();
        if (forgeMods.isEmpty()) {
            return;
        }
        registerCommonServerBridges();
        if (isClient) {
            registerClientScreenBridges();
        }
        List<URL> urls = new ArrayList<>();
        for (ModMetadata mod : forgeMods) {
            DISCOVERED_FORGE_MODS.add(mod.id());
            net.minecraftforge.fml.ModList.get().registerLoadedMod(mod.id());
            try {
                urls.add(mod.sourceFile().toUri().toURL());
            } catch (Exception e) {
                LOGGER.warn("[TrinityForge] Failed to convert Forge jar URL for {}: {}", mod.id(), e.getMessage());
            }
        }
        ClassLoader parent = result.classLoader() != null ? result.classLoader() : ForgeModBridge.class.getClassLoader();
        URLClassLoader forgeLoader = new URLClassLoader(urls.toArray(URL[]::new), parent);
        for (ModMetadata mod : forgeMods) {
            net.minecraftforge.fml.ModLoadingContext.get().setActiveNamespace(mod.id());
            List<String> entrypointClasses = findForgeModClasses(mod.sourceFile(), mod.id());
            for (String className : entrypointClasses) {
                try {
                    Class<?> modClass = Class.forName(className, true, forgeLoader);
                    var ctor = modClass.getDeclaredConstructor();
                    ctor.setAccessible(true);
                    Object instance = ctor.newInstance();
                    INITIALIZED_FORGE_MODS.add(mod.id());
                    LOGGER.info("[TrinityForge] Initialized Forge mod '{}' via {} (instance={})",
                        mod.id(), className, instance.getClass().getName());
                } catch (Throwable t) {
                    if (!isClient && isClientOnlyFailure(t)) {
                        LOGGER.info("[TrinityForge] Skipped client-only Forge mod '{}' on dedicated server ({})",
                            mod.id(), t.getClass().getSimpleName());
                    } else {
                        TrinityDegradations.record("forge-entrypoint " + className, t);
                        LOGGER.warn("[TrinityForge] Failed to initialize Forge mod '{}' ({}): {}",
                            mod.id(), className, t.toString());
                    }
                }
            }
        }
    }

    private static boolean isClientOnlyFailure(Throwable t) {
        for (Throwable cur = t; cur != null; cur = cur.getCause()) {
            String msg = cur.getMessage();
            if (msg != null && (msg.contains("net/minecraft/client/") || msg.contains("net.minecraft.client."))) {
                return true;
            }
        }
        return false;
    }

    private static List<String> findForgeModClasses(Path jarPath, String expectedModId) {
        List<String> matches = new ArrayList<>();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.getName().endsWith(".class") || entry.getName().contains("module-info")) {
                    continue;
                }
                try (InputStream is = jar.getInputStream(entry)) {
                    ClassReader reader = new ClassReader(is);
                    final String[] foundModId = new String[1];
                    reader.accept(new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                            if (FORGE_MOD_DESC.equals(descriptor)) {
                                return new AnnotationVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visit(String name, Object value) {
                                        if ("value".equals(name) && value instanceof String s) {
                                            foundModId[0] = s;
                                        }
                                    }
                                };
                            }
                            return null;
                        }
                    }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    if (foundModId[0] != null && (expectedModId == null || expectedModId.equals(foundModId[0]))) {
                        matches.add(entry.getName().substring(0, entry.getName().length() - 6).replace('/', '.'));
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[TrinityForge] Failed to scan {} for @Mod classes: {}", jarPath.getFileName(), e.getMessage());
        }
        return matches;
    }

    private static void registerCommonServerBridges() {
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.event.server.ServerStartingEvent event) ->
                MinecraftForge.EVENT_BUS.post(
                    new net.minecraftforge.event.server.ServerStartingEvent(event.getServer())));
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.event.server.ServerStoppingEvent event) ->
                MinecraftForge.EVENT_BUS.post(
                    new net.minecraftforge.event.server.ServerStoppingEvent(event.getServer())));
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.event.RegisterCommandsEvent event) ->
                MinecraftForge.EVENT_BUS.post(
                    new net.minecraftforge.event.RegisterCommandsEvent(
                        event.getDispatcher(), event.getCommandSelection(), event.getBuildContext())));
    }

    private static void registerClientScreenBridges() {
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre event) -> {
                var forgeEvent = new net.minecraftforge.client.event.ScreenEvent.MouseButtonPressed.Pre(
                    event.getScreen(), event.getMouseX(), event.getMouseY(), event.getButton());
                MinecraftForge.EVENT_BUS.post(forgeEvent);
                if (forgeEvent.isCanceled()) {
                    event.setCanceled(true);
                }
            });
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonReleased.Pre event) -> {
                var forgeEvent = new net.minecraftforge.client.event.ScreenEvent.MouseButtonReleased.Pre(
                    event.getScreen(), event.getMouseX(), event.getMouseY(), event.getButton());
                MinecraftForge.EVENT_BUS.post(forgeEvent);
                if (forgeEvent.isCanceled()) {
                    event.setCanceled(true);
                }
            });
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.client.event.ScreenEvent.MouseDragged.Pre event) -> {
                var forgeEvent = new net.minecraftforge.client.event.ScreenEvent.MouseDragged.Pre(
                    event.getScreen(), event.getMouseX(), event.getMouseY(),
                    event.getMouseButton(), event.getDragX(), event.getDragY());
                MinecraftForge.EVENT_BUS.post(forgeEvent);
                if (forgeEvent.isCanceled()) {
                    event.setCanceled(true);
                }
            });
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.client.event.ScreenEvent.MouseScrolled.Post event) -> {
                var forgeEvent = new net.minecraftforge.client.event.ScreenEvent.MouseScrolled.Post(
                    event.getScreen(), event.getMouseX(), event.getMouseY(),
                    event.getScrollDeltaX(), event.getScrollDeltaY());
                MinecraftForge.EVENT_BUS.post(forgeEvent);
            });
    }
}
