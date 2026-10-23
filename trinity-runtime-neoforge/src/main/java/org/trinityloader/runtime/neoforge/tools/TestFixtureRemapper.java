package org.trinityloader.runtime.neoforge.tools;

import org.trinityloader.remapper.engine.BuiltinMappingResolver;
import org.trinityloader.remapper.engine.TrinityRemapEngine;
import org.trinityloader.remapper.mixin.MixinRemapProcessor;
import org.trinityloader.remapper.mixin.TinyMappingIndex;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Build-time helper for the P2 mixin probe: remaps the intermediary Fabric
 * fixture jar through Trinity's own remap + mixin-remap pipeline, producing the
 * artifact that is then placed on the dev run's game classpath. This validates
 * the exact artifact chain a production install would rely on.
 *
 * <p>Usage: {@code java TestFixtureRemapper <input.jar> <output.jar>}</p>
 */
public final class TestFixtureRemapper {
    private TestFixtureRemapper() {}

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException("Usage: TestFixtureRemapper <input.jar> <output.jar>");
        }
        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);

        Path mapping = BuiltinMappingResolver.getOrExtractMapping("1.21.1");
        TinyMappingIndex index = TinyMappingIndex.load(mapping);

        Path remappedTemp = output.resolveSibling(output.getFileName() + ".remap.tmp.jar");
        TrinityRemapEngine engine = new TrinityRemapEngine(mapping, "intermediary", "named");
        engine.remap(input, remappedTemp);
        new MixinRemapProcessor().apply(remappedTemp, output, index);
        Files.deleteIfExists(remappedTemp);

        // Turn the remapped fixture into a shadow NeoForge mod whose manifest
        // declares the mixin config, so FML collects it during PREINIT (the
        // native collection window) with the mixin class right in the jar.
        appendShadowModManifest(output);

        System.out.println("[FixtureRemap] Remapped " + input.getFileName() + " -> " + output);
    }

    private static void appendShadowModManifest(Path jar) throws IOException {
        Path temp = jar.resolveSibling(jar.getFileName() + ".shadow.tmp.jar");
        try (ZipFile source = new ZipFile(jar.toFile());
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
            var entries = source.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                // Drop the fabric.mod.json: the remapped artifact is loaded as a
                // plain NeoForge mod. Keeping it makes FML reject the jar, which
                // suppresses mods.toml [[mixins]] collection (and the mod-id
                // decoration MixinExtras needs to wrap injections).
                if (entry.isDirectory() || entry.getName().equals("META-INF/MANIFEST.MF")
                    || entry.getName().equals("fabric.mod.json")) {
                    continue;
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream in = source.getInputStream(entry)) {
                    in.transferTo(out);
                }
                out.closeEntry();
            }
            out.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            out.write("""
                Manifest-Version: 1.0
                MixinConfigs: trinity-test-fabric.mixins.json

                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            out.write(SHADOW_MODS_TOML.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
        }
        Files.move(temp, jar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static final String SHADOW_MODS_TOML = """
        modLoader="javafml"
        loaderVersion="[4,)"
        license="MIT"

        [[mods]]
        modId="trinity_test_fabric_remapped"
        version="1.0.0"
        displayName="Trinity Fabric Test Mod (Remapped Shadow)"
        description='''Remapped intermediary fixture; mods.toml registers its mixin config so FML decorates it with the mod id (required by MixinExtras).'''

        [[mixins]]
        config = "trinity-test-fabric.mixins.json"

        [[dependencies.trinity_test_fabric_remapped]]
        modId="neoforge"
        type="required"
        versionRange="[21.1.0,)"
        ordering="NONE"
        side="BOTH"
        """;
}
