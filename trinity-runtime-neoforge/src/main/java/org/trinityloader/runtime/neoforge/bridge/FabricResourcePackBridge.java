package org.trinityloader.runtime.neoforge.bridge;

import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.BootstrapResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Exposes {@code assets/} and {@code data/} trees from Trinity-discovered
 * Fabric mod jars to NeoForge's resource pack and data pack repositories via
 * {@link AddPackFindersEvent}.
 */
public final class FabricResourcePackBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("TrinityResources");
    private static final Map<PackType, Set<String>> MOUNTED_PACKS = new EnumMap<>(PackType.class);

    static {
        MOUNTED_PACKS.put(PackType.CLIENT_RESOURCES, Collections.synchronizedSet(new LinkedHashSet<>()));
        MOUNTED_PACKS.put(PackType.SERVER_DATA, Collections.synchronizedSet(new LinkedHashSet<>()));
    }

    private FabricResourcePackBridge() {}

    public static Set<String> mountedPackIds(PackType packType) {
        Set<String> ids = MOUNTED_PACKS.get(packType);
        return ids == null ? Set.of() : Set.copyOf(ids);
    }

    public static void onAddPackFinders(AddPackFindersEvent event, BootstrapResult bootstrapResult) {
        if (bootstrapResult == null) {
            return;
        }
        PackType packType = event.getPackType();
        String rootPrefix = packType == PackType.CLIENT_RESOURCES ? "assets/" : "data/";
        String suffix = packType == PackType.CLIENT_RESOURCES ? "assets" : "data";

        event.addRepositorySource(packConsumer -> {
            Set<Path> seenJars = new LinkedHashSet<>();
            ModList neoModList = ModList.get();
            int mounted = 0;
            for (ModMetadata mod : bootstrapResult.mods()) {
                if (mod.type() != ModType.FABRIC || mod.sourceFile() == null) {
                    continue;
                }
                if (neoModList != null && neoModList.isLoaded(mod.id())) {
                    continue;
                }
                Path jarPath = mod.sourceFile().toAbsolutePath().normalize();
                if (!Files.isRegularFile(jarPath) || !seenJars.add(jarPath)) {
                    continue;
                }
                if (!jarHasPrefix(jarPath, rootPrefix)) {
                    continue;
                }
                String packId = "trinity:fabric_" + mod.id() + "_" + suffix;
                PackLocationInfo location = new PackLocationInfo(
                    packId,
                    Component.literal(mod.name() + " (Trinity Fabric)"),
                    PackSource.BUILT_IN,
                    Optional.empty());
                Pack.Metadata metadata = new Pack.Metadata(
                    Component.literal("Trinity Fabric " + suffix + " for " + mod.id()),
                    PackCompatibility.COMPATIBLE,
                    FeatureFlagSet.of(),
                    List.of(),
                    true);
                PackSelectionConfig selection = new PackSelectionConfig(
                    true,
                    Pack.Position.BOTTOM,
                    false);
                Pack pack = new Pack(
                    location,
                    new FilePackResources.FileResourcesSupplier(jarPath),
                    metadata,
                    selection);
                packConsumer.accept(pack);
                MOUNTED_PACKS.get(packType).add(packId);
                mounted++;
            }
            LOGGER.info("[TrinityResources] Mounted {} Fabric {} pack(s)", mounted, suffix);
        });
    }

    private static boolean jarHasPrefix(Path jarPath, String prefix) {
        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(prefix)) {
                    return true;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[TrinityResources] Failed to inspect {} for {}: {}",
                jarPath.getFileName(), prefix, e.getMessage());
        }
        return false;
    }
}
