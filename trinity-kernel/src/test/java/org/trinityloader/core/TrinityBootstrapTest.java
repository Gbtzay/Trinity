package org.trinityloader.core;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.spi.RuntimeAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

public class TrinityBootstrapTest {
    static final AtomicInteger COMMON_INIT = new AtomicInteger();
    static final AtomicInteger CLIENT_INIT = new AtomicInteger();

    public static class TestEntrypoint implements ModInitializer, ClientModInitializer {
        @Override
        public void onInitialize() {
            COMMON_INIT.incrementAndGet();
        }

        @Override
        public void onInitializeClient() {
            CLIENT_INIT.incrementAndGet();
        }
    }

    private static Path createJar(Path jar, List<String> names, List<byte[]> contents) throws IOException {
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (int i = 0; i < names.size(); i++) {
                out.putNextEntry(new ZipEntry(names.get(i)));
                out.write(contents.get(i));
                out.closeEntry();
            }
        }
        return jar;
    }

    private static byte[] fabricJson(String id, String version, String entrypoints, String extra) {
        String json = """
            {
              "schemaVersion": 1,
              "id": "%s",
              "name": "%s",
              "version": "%s",
              "entrypoints": { %s },
              "depends": { "fabricloader": ">=0.16.0", "minecraft": "1.21.1" }%s
            }
            """.formatted(id, id, version, entrypoints, extra);
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void testBootstrapDiscoversResolvesAndDispatchesLifecycle(@TempDir Path gameDir) throws Exception {
        COMMON_INIT.set(0);
        CLIENT_INIT.set(0);

        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        String entrypoints = "\"main\": [\"" + TestEntrypoint.class.getName() + "\"]";
        createJar(
            modsDir.resolve("bootstrap-test.jar"),
            List.of("fabric.mod.json"),
            List.of(fabricJson("bootstrap_test_mod", "1.2.3", entrypoints, "")));

        LifecycleDispatcher dispatcher = new LifecycleDispatcher();
        List<TrinityPhase> fired = new CopyOnWriteArrayList<>();
        for (TrinityPhase phase : TrinityPhase.values()) {
            dispatcher.register(phase, context -> fired.add(phase));
        }

        try (BootstrapResult result =
                 new TrinityBootstrap(gameDir, EnvType.CLIENT, dispatcher).bootstrap()) {
            assertThat(result.mods()).extracting(ModMetadata::id)
                .containsExactly("bootstrap_test_mod");
            assertThat(result.classpathJars()).hasSize(1);
            assertThat(result.classpathJars().get(0).toString())
                .contains(".trinity", "cache", "remapped");
            assertThat(COMMON_INIT).hasValue(1);
            assertThat(CLIENT_INIT).hasValue(1);
            assertThat(gameDir.resolve(".trinity").resolve("cache").resolve("index.json")).exists();
        }

        assertThat(fired).containsExactly(
            TrinityPhase.P0_BOOTSTRAP,
            TrinityPhase.P1_CONSTRUCTION,
            TrinityPhase.P2_COMMON_INIT,
            TrinityPhase.P3_ENVIRONMENT_SETUP);
    }

    @Test
    void testServerEnvironmentSkipsClientInitializer(@TempDir Path gameDir) throws Exception {
        COMMON_INIT.set(0);
        CLIENT_INIT.set(0);

        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        String entrypoints = "\"main\": [\"" + TestEntrypoint.class.getName() + "\"]";
        createJar(
            modsDir.resolve("server-test.jar"),
            List.of("fabric.mod.json"),
            List.of(fabricJson("server_test_mod", "1.0.0", entrypoints, "")));

        try (BootstrapResult ignored =
                 new TrinityBootstrap(gameDir, EnvType.SERVER).bootstrap()) {
            assertThat(COMMON_INIT).hasValue(1);
            assertThat(CLIENT_INIT).hasValue(0);
        }
    }

    @Test
    void testNestedJarModsAreDiscovered(@TempDir Path gameDir) throws Exception {
        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));

        Path innerJar = gameDir.resolve("inner.jar");
        createJar(
            innerJar,
            List.of("fabric.mod.json"),
            List.of(fabricJson("inner_mod", "1.0.0", "\"main\": []", "")));

        createJar(
            modsDir.resolve("outer.jar"),
            List.of("fabric.mod.json", "META-INF/jars/inner.jar"),
            List.of(
                fabricJson("outer_mod", "2.0.0", "\"main\": []", ""),
                Files.readAllBytes(innerJar)));

        try (BootstrapResult result =
                 new TrinityBootstrap(gameDir, EnvType.CLIENT).bootstrap()) {
            assertThat(result.mods()).extracting(ModMetadata::id)
                .containsExactlyInAnyOrder("outer_mod", "inner_mod");
            assertThat(result.classpathJars()).hasSize(2);
        }
    }

    @Test
    void testAccessWidenerIsAppliedBeforeRemap(@TempDir Path gameDir) throws Exception {
        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));

        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_SUPER | Opcodes.ACC_FINAL,
            "demo/Target", null, "java/lang/Object", null);
        writer.visitEnd();
        byte[] classBytes = writer.toByteArray();

        String aw = """
            accessWidener v2 intermediary
            accessible class demo/Target
            extendable class demo/Target
            """;
        createJar(
            modsDir.resolve("aw-mod.jar"),
            List.of("fabric.mod.json", "demo.accesswidener", "demo/Target.class"),
            List.of(
                fabricJson("aw_mod", "1.0.0", "\"main\": []",
                    ",\n  \"accessWidener\": \"demo.accesswidener\""),
                aw.getBytes(StandardCharsets.UTF_8),
                classBytes));

        try (BootstrapResult result =
                 new TrinityBootstrap(gameDir, EnvType.CLIENT).bootstrap()) {
            assertThat(result.mods()).extracting(ModMetadata::id).containsExactly("aw_mod");
            Path remapped = result.classpathJars().get(0);

            ClassNode node = new ClassNode();
            new ClassReader(readEntry(remapped, "demo/Target.class")).accept(node, 0);
            assertThat(node.access & Opcodes.ACC_PUBLIC).isNotZero();
            assertThat(node.access & Opcodes.ACC_FINAL).isZero();
        }
    }

    @Test
    void testMissingDependencyPrunesMod(@TempDir Path gameDir) throws Exception {
        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        String json = """
            {
              "schemaVersion": 1,
              "id": "orphan_mod",
              "version": "1.0.0",
              "entrypoints": { "main": [] },
              "depends": { "missing_library": ">=1.0.0" }
            }
            """;
        createJar(modsDir.resolve("orphan.jar"),
            List.of("fabric.mod.json"), List.of(json.getBytes(StandardCharsets.UTF_8)));

        try (BootstrapResult result =
                 new TrinityBootstrap(gameDir, EnvType.CLIENT).bootstrap()) {
            assertThat(result.mods()).isEmpty();
            assertThat(result.classpathJars()).isEmpty();
        }
    }

    @Test
    void testMissingModsDirectoryProducesEmptyResult(@TempDir Path gameDir) throws Exception {
        try (BootstrapResult result =
                 new TrinityBootstrap(gameDir, EnvType.CLIENT).bootstrap()) {
            assertThat(result.mods()).isEmpty();
            assertThat(result.classpathJars()).isEmpty();
            assertThat(result.lifecycle().fireCount(TrinityPhase.P3_ENVIRONMENT_SETUP)).isEqualTo(1);
        }
    }

    @Test
    void testPrepareDefersLifecycleToRuntimeAdapters(@TempDir Path gameDir) throws Exception {
        COMMON_INIT.set(0);
        CLIENT_INIT.set(0);

        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        String entrypoints = "\"main\": [\"" + TestEntrypoint.class.getName() + "\"]";
        createJar(
            modsDir.resolve("deferred.jar"),
            List.of("fabric.mod.json"),
            List.of(fabricJson("deferred_mod", "1.0.0", entrypoints, "")));

        TrinityBootstrap bootstrap = new TrinityBootstrap(gameDir, EnvType.CLIENT);
        RecordingAdapter adapter = new RecordingAdapter();
        bootstrap.registerRuntimeAdapter(adapter);

        try (BootstrapResult result = bootstrap.prepare()) {
            assertThat(result.mods()).extracting(ModMetadata::id).containsExactly("deferred_mod");
            assertThat(COMMON_INIT).hasValue(0);
            assertThat(result.lifecycle().fireCount(TrinityPhase.P2_COMMON_INIT)).isZero();

            adapter.attachedResult().ifPresent(attached ->
                assertThat(attached.mods()).containsExactlyElementsOf(result.mods()));

            // The runtime adapter drives P2/P3 itself.
            bootstrap.runCommonInit(result);
            assertThat(COMMON_INIT).hasValue(1);
        }
    }

    @Test
    void testParentClassLoaderIsPluggable(@TempDir Path gameDir) throws Exception {
        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        createJar(
            modsDir.resolve("parented.jar"),
            List.of("fabric.mod.json"),
            List.of(fabricJson("parented_mod", "1.0.0", "\"main\": []", "")));

        ClassLoader customParent = new java.net.URLClassLoader(new java.net.URL[0],
            getClass().getClassLoader());
        TrinityBootstrap bootstrap = new TrinityBootstrap(gameDir, EnvType.CLIENT);
        bootstrap.setParentClassLoader(customParent);

        try (BootstrapResult result = bootstrap.prepare()) {
            assertThat(result.classLoader().getParent()).isSameAs(customParent);
        }
    }

    @Test
    void testClasspathFilterCanExcludeNonFabricMods(@TempDir Path gameDir) throws Exception {
        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        createJar(
            modsDir.resolve("neo-style.jar"),
            List.of("META-INF/neoforge.mods.toml"),
            List.of("""
                modLoader="javafml"
                loaderVersion="[1,)"
                [[mods]]
                modId="neo_style_mod"
                version="1.0.0"
                """.getBytes(StandardCharsets.UTF_8)));

        TrinityBootstrap bootstrap = new TrinityBootstrap(gameDir, EnvType.CLIENT);
        bootstrap.setClasspathFilter(mod -> mod.type() == ModType.FABRIC);

        try (BootstrapResult result = bootstrap.prepare()) {
            assertThat(result.mods()).extracting(ModMetadata::id).containsExactly("neo_style_mod");
            assertThat(result.classpathJars()).isEmpty();
        }
    }

    private static final class RecordingAdapter implements RuntimeAdapter {
        private final AtomicReference<BootstrapResult> attached = new AtomicReference<>();

        @Override
        public String id() {
            return "recording";
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public void attach(BootstrapResult result) {
            attached.set(result);
        }

        Optional<BootstrapResult> attachedResult() {
            return Optional.ofNullable(attached.get());
        }
    }

    private static byte[] readEntry(Path jar, String name) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(name);
            assertThat(entry).as("entry %s", name).isNotNull();
            try (InputStream in = zip.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }
}
