package org.trinityloader.discovery;

import org.junit.jupiter.api.Test;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.discovery.resolver.DependencyResolver;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class DependencyResolverTest {
    @Test
    void testFabricModSatisfiedByVirtualProviders() {
        ModMetadata fabricMod = new ModMetadata(
            "custom_fabric_mod",
            "Custom Fabric Mod",
            "1.0.0",
            ModType.FABRIC,
            Path.of("test.jar"),
            List.of(),
            List.of(),
            Map.of("fabricloader", ">=0.16.0", "minecraft", "1.21.1")
        );

        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolved = resolver.resolve(List.of(fabricMod));

        assertThat(resolved).extracting(ModMetadata::id).contains("custom_fabric_mod");
    }

    @Test
    void testDuplicateModIdPrefersNeoForge() {
        ModMetadata fabricMod = new ModMetadata("jei", "JEI", "19.0.0", ModType.FABRIC, Path.of("fabric.jar"), List.of(), List.of(), Map.of());
        ModMetadata neoMod = new ModMetadata("jei", "JEI", "19.0.0", ModType.NEOFORGE, Path.of("neo.jar"), List.of(), List.of(), Map.of());

        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolved = resolver.resolve(List.of(fabricMod, neoMod));

        assertThat(resolved).hasSize(1);
        assertThat(resolved.get(0).type()).isEqualTo(ModType.NEOFORGE);
    }

    @Test
    void testTopologicalSortDependencyOrder() {
        ModMetadata coreMod = new ModMetadata("core_mod", "Core Mod", "1.0.0", ModType.NEOFORGE, Path.of("core.jar"), List.of(), List.of(), Map.of());
        ModMetadata addonMod = new ModMetadata("addon_mod", "Addon Mod", "1.0.0", ModType.FABRIC, Path.of("addon.jar"), List.of(), List.of(), Map.of("core_mod", ">=1.0.0"));

        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        // Passed in reverse order: addonMod first, then coreMod
        List<ModMetadata> resolved = resolver.resolve(List.of(addonMod, coreMod));

        assertThat(resolved).hasSize(2);
        assertThat(resolved.get(0).id()).isEqualTo("core_mod");
        assertThat(resolved.get(1).id()).isEqualTo("addon_mod");
    }

    @Test
    void testUnsatisfiedDependencyFilteredOut() {
        ModMetadata modWithMissingDep = new ModMetadata("orphan_mod", "Orphan", "1.0.0", ModType.FABRIC, Path.of("orphan.jar"), List.of(), List.of(), Map.of("non_existent_library", ">=1.0.0"));

        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolved = resolver.resolve(List.of(modWithMissingDep));

        assertThat(resolved).isEmpty();
    }

    @Test
    void testTransitiveDependencyFailureFilteredOut() {
        ModMetadata depMod = new ModMetadata("dep_mod", "Dep Mod", "1.0.0", ModType.FABRIC, Path.of("dep.jar"), List.of(), List.of(), Map.of("missing_base", "1.0.0"));
        ModMetadata topMod = new ModMetadata("top_mod", "Top Mod", "1.0.0", ModType.FABRIC, Path.of("top.jar"), List.of(), List.of(), Map.of("dep_mod", ">=1.0.0"));

        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolved = resolver.resolve(List.of(topMod, depMod));

        assertThat(resolved).isEmpty();
    }
}
