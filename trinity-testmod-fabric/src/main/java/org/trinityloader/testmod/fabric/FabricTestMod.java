package org.trinityloader.testmod.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fabric test mod used by Trinity's real-server acceptance run: exercises
 * content registration (direct Registry.register in the RegisterEvent window)
 * plus the FabricLoader shim surface real mods depend on.
 */
public class FabricTestMod implements ModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("FabricTestMod");

    @Override
    public void onInitialize() {
        // Exactly what a real Fabric content mod does: direct registry writes
        // from the initializer. Works because Trinity runs this inside the
        // RegisterEvent window, where NeoForge registries are writable.
        Registry.register(BuiltInRegistries.ITEM,
            ResourceLocation.fromNamespaceAndPath("trinity_test_fabric", "content_item"),
            new Item(new Item.Properties()));
        LOGGER.info("[FabricTestMod] onInitialize reached; registered content: trinity_test_fabric:content_item");

        // FabricLoader shim surface: the calls real mods make first.
        FabricLoader loader = FabricLoader.getInstance();
        LOGGER.info("[FabricLoader] isModLoaded(trinity)={} env={} mods={}",
            loader.isModLoaded("trinity"), loader.getEnvironmentType(), loader.getAllMods().size());
        loader.getModContainer("trinity_test_fabric").ifPresent(container ->
            LOGGER.info("[FabricLoader] container: id={} version={} root={}",
                container.getMetadata().getId(),
                container.getMetadata().getVersion().getFriendlyString(),
                container.getRootPath()));
        String mapped = loader.getMappingResolver()
            .unmapClassName("named", "net.minecraft.class_1799");
        LOGGER.info("[FabricLoader] mapping: net.minecraft.class_1799 -> {}", mapped);
    }
}
