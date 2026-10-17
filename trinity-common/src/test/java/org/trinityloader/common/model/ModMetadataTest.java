package org.trinityloader.common.model;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class ModMetadataTest {
    @Test
    void testModMetadataCreation() {
        ModMetadata meta = new ModMetadata(
            "test-mod",
            "Test Mod",
            "1.0.0",
            ModType.FABRIC,
            Path.of("test-mod-1.0.0.jar"),
            List.of("com.example.TestMod"),
            List.of("testmod.mixins.json"),
            Map.of("minecraft", ">=1.21.0")
        );

        assertThat(meta.id()).isEqualTo("test-mod");
        assertThat(meta.name()).isEqualTo("Test Mod");
        assertThat(meta.version()).isEqualTo("1.0.0");
        assertThat(meta.type()).isEqualTo(ModType.FABRIC);
        assertThat(meta.sourceFile()).isEqualTo(Path.of("test-mod-1.0.0.jar"));
        assertThat(meta.entrypoints()).containsExactly("com.example.TestMod");
        assertThat(meta.mixinConfigs()).containsExactly("testmod.mixins.json");
        assertThat(meta.dependencies()).containsEntry("minecraft", ">=1.21.0");
    }

    @Test
    void testModTypeValues() {
        assertThat(ModType.values()).containsExactly(
            ModType.FABRIC,
            ModType.NEOFORGE,
            ModType.FORGE,
            ModType.TRINITY
        );
    }
}
