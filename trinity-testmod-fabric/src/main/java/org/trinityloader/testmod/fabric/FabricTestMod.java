package org.trinityloader.testmod.fabric;

import net.fabricmc.api.ModInitializer;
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
        LOGGER.info("[FabricTestMod] onInitialize reached (Fabric entrypoint P2)");
    }
}
