package org.trinityloader.core;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.io.FileOutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

public class FabricLifecycleManagerTest {
    public static final AtomicBoolean COMMON_INITIALIZED = new AtomicBoolean(false);
    public static final AtomicBoolean CLIENT_INITIALIZED = new AtomicBoolean(false);
    public static final AtomicBoolean SERVER_INITIALIZED = new AtomicBoolean(false);

    public static class FullLifecycleMod implements ModInitializer, ClientModInitializer, DedicatedServerModInitializer {
        @Override
        public void onInitialize() {
            COMMON_INITIALIZED.set(true);
        }

        @Override
        public void onInitializeClient() {
            CLIENT_INITIALIZED.set(true);
        }

        @Override
        public void onInitializeServer() {
            SERVER_INITIALIZED.set(true);
        }
    }

    @Test
    void testClientLifecycleInvocation() {
        COMMON_INITIALIZED.set(false);
        CLIENT_INITIALIZED.set(false);
        SERVER_INITIALIZED.set(false);

        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], getClass().getClassLoader());
        FabricLifecycleManager lifecycleManager = new FabricLifecycleManager(classLoader);

        ModMetadata mod = new ModMetadata(
                "full_mod",
                "Full Mod",
                "1.0.0",
                ModType.FABRIC,
                Path.of("full.jar"),
                List.of(FullLifecycleMod.class.getName()),
                List.of(),
                Map.of()
        );

        lifecycleManager.initializeMods(List.of(mod), EnvType.CLIENT);

        assertThat(COMMON_INITIALIZED.get()).isTrue();
        assertThat(CLIENT_INITIALIZED.get()).isTrue();
        assertThat(SERVER_INITIALIZED.get()).isFalse();
    }

    @Test
    void testServerLifecycleInvocation() {
        COMMON_INITIALIZED.set(false);
        CLIENT_INITIALIZED.set(false);
        SERVER_INITIALIZED.set(false);

        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], getClass().getClassLoader());
        FabricLifecycleManager lifecycleManager = new FabricLifecycleManager(classLoader);

        ModMetadata mod = new ModMetadata(
                "full_mod",
                "Full Mod",
                "1.0.0",
                ModType.FABRIC,
                Path.of("full.jar"),
                List.of(FullLifecycleMod.class.getName()),
                List.of(),
                Map.of()
        );

        lifecycleManager.initializeMods(List.of(mod), EnvType.SERVER);

        assertThat(COMMON_INITIALIZED.get()).isTrue();
        assertThat(CLIENT_INITIALIZED.get()).isFalse();
        assertThat(SERVER_INITIALIZED.get()).isTrue();
    }

    @Test
    void testTrinityLauncherFullPipeline(@TempDir Path tempGameDir) throws Exception {
        COMMON_INITIALIZED.set(false);
        CLIENT_INITIALIZED.set(false);

        Path modsDir = tempGameDir.resolve("mods");
        Files.createDirectories(modsDir);

        Path testModJar = modsDir.resolve("test-fabric-mod.jar");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(testModJar.toFile()))) {
            zos.putNextEntry(new ZipEntry("fabric.mod.json"));
            String json = """
            {
                "schemaVersion": 1,
                "id": "full_mod",
                "version": "1.0.0",
                "name": "Full Test Mod",
                "entrypoints": {
                    "main": ["%s"]
                }
            }
            """.formatted(FullLifecycleMod.class.getName());
            zos.write(json.getBytes());
            zos.closeEntry();
        }

        TrinityLauncher.launch(tempGameDir, EnvType.CLIENT);

        assertThat(COMMON_INITIALIZED.get()).isTrue();
        assertThat(CLIENT_INITIALIZED.get()).isTrue();
    }

    public static class StaticInitMod {
        public static volatile boolean STATIC_INVOKED = false;

        public static void init() {
            STATIC_INVOKED = true;
        }
    }

    @Test
    void testClassMethodReferenceEntrypoint() {
        StaticInitMod.STATIC_INVOKED = false;
        TrinityDegradations.reset();

        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], getClass().getClassLoader());
        FabricLifecycleManager lifecycleManager = new FabricLifecycleManager(classLoader);

        ModMetadata mod = new ModMetadata(
                "static_mod",
                "Static Mod",
                "1.0.0",
                ModType.FABRIC,
                Path.of("static.jar"),
                List.of(StaticInitMod.class.getName() + "::init"),
                List.of(),
                Map.of()
        );

        lifecycleManager.initializeMods(List.of(mod), EnvType.SERVER);

        assertThat(StaticInitMod.STATIC_INVOKED).isTrue();
        assertThat(TrinityDegradations.details().stream()
            .noneMatch(d -> d.contains(StaticInitMod.class.getName()))).isTrue();
    }
}
