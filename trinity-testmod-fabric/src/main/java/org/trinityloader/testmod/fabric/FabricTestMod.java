package org.trinityloader.testmod.fabric;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Minimal Fabric test mod used by Trinity's real-server acceptance run.
 * It deliberately avoids Minecraft classes so it can compile against the
 * loader-neutral API only.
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
    }
}
