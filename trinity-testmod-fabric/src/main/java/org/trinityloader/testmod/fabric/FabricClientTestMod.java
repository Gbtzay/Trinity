package org.trinityloader.testmod.fabric;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-side Fabric entrypoint fixture: proves Trinity dispatches the client
 * environment initialization (P3) through the same lifecycle as the server.
 */
public class FabricClientTestMod implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("FabricTestMod");

    @Override
    public void onInitializeClient() {
        LOGGER.info("[FabricTestMod] onInitializeClient reached (client entrypoint P3)");
    }
}
