package net.fabricmc.fabric.api.event.lifecycle.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;

/**
 * Trinity shim of Fabric API's {@code ServerTickEvents} (Mojang mappings).
 */
public final class ServerTickEvents {
    private ServerTickEvents() {}

    public interface StartTick {
        void onStartTick(MinecraftServer server);
    }

    public interface EndTick {
        void onEndTick(MinecraftServer server);
    }

    public static final Event<StartTick> START_SERVER_TICK = EventFactory.createArrayBacked(StartTick.class,
        listeners -> server -> {
            for (StartTick listener : listeners) {
                listener.onStartTick(server);
            }
        });

    public static final Event<EndTick> END_SERVER_TICK = EventFactory.createArrayBacked(EndTick.class,
        listeners -> server -> {
            for (EndTick listener : listeners) {
                listener.onEndTick(server);
            }
        });
}
