package net.fabricmc.fabric.api.event.lifecycle.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.core.TrinityDegradations;

/**
 * Trinity shim of Fabric API's {@code ServerTickEvents} (Mojang mappings).
 * Listener dispatch is fault-isolated on {@link LinkageError} (see
 * {@link ServerLifecycleEvents}).
 */
public final class ServerTickEvents {
    private ServerTickEvents() {}

    private static final Logger LOGGER = LoggerFactory.getLogger(ServerTickEvents.class);

    public interface StartTick {
        void onStartTick(MinecraftServer server);
    }

    public interface EndTick {
        void onEndTick(MinecraftServer server);
    }

    public static final Event<StartTick> START_SERVER_TICK = EventFactory.createArrayBacked(StartTick.class,
        listeners -> server -> {
            for (StartTick listener : listeners) {
                try {
                    listener.onStartTick(server);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName() + " failed: ", e);
                    LOGGER.warn("[Trinity] Listener {} failed on START_SERVER_TICK: {}",
                        listener.getClass().getName(), e.toString());
                }
            }
        });

    public static final Event<EndTick> END_SERVER_TICK = EventFactory.createArrayBacked(EndTick.class,
        listeners -> server -> {
            for (EndTick listener : listeners) {
                try {
                    listener.onEndTick(server);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName() + " failed: ", e);
                    LOGGER.warn("[Trinity] Listener {} failed on END_SERVER_TICK: {}",
                        listener.getClass().getName(), e.toString());
                }
            }
        });
}
