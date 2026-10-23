package org.trinityloader.runtime.neoforge.bridge;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client smoke-test hook: queues a graceful shutdown on the render thread once
 * mod loading completes, so automated client runs exit on their own. Only
 * loaded in the client distribution (see TrinityMod's dist-guarded call).
 */
public final class ClientSmokeHook {
    private static final Logger LOGGER = LoggerFactory.getLogger("Trinity");

    private ClientSmokeHook() {}

    public static void exitAfterLoad() {
        Minecraft.getInstance().tell(() -> {
            LOGGER.info("[Trinity] Client smoke: stopping client after load complete");
            Minecraft.getInstance().stop();
        });
    }
}
