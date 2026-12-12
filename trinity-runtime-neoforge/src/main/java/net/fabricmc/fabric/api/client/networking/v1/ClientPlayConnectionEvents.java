package net.fabricmc.fabric.api.client.networking.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/**
 * Fabric API {@code ClientPlayConnectionEvents} shim.
 */
public final class ClientPlayConnectionEvents {

    public static final Event<Init> INIT = EventFactory.createArrayBacked(
        Init.class,
        callbacks -> (handler, client) -> {
            for (Init callback : callbacks) {
                callback.onPlayInit(handler, client);
            }
        }
    );

    public static final Event<Join> JOIN = EventFactory.createArrayBacked(
        Join.class,
        callbacks -> (handler, sender, client) -> {
            for (Join callback : callbacks) {
                callback.onPlayReady(handler, sender, client);
            }
        }
    );

    public static final Event<Disconnect> DISCONNECT = EventFactory.createArrayBacked(
        Disconnect.class,
        callbacks -> (handler, client) -> {
            for (Disconnect callback : callbacks) {
                callback.onPlayDisconnect(handler, client);
            }
        }
    );

    private ClientPlayConnectionEvents() {}

    @FunctionalInterface
    public interface Init {
        void onPlayInit(ClientPacketListener handler, Minecraft client);
    }

    @FunctionalInterface
    public interface Join {
        void onPlayReady(ClientPacketListener handler, PacketSender sender, Minecraft client);
    }

    @FunctionalInterface
    public interface Disconnect {
        void onPlayDisconnect(ClientPacketListener handler, Minecraft client);
    }
}
