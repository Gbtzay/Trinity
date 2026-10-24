package net.fabricmc.fabric.api.event.lifecycle.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.core.TrinityDegradations;

/**
 * Trinity shim of Fabric API's {@code ServerLifecycleEvents} (Mojang mappings).
 *
 * <p>Listener dispatch is fault-isolated on {@link LinkageError}: a listener
 * that references game members Trinity cannot yet provide (e.g. methods added
 * by fabric mixins into already-loaded classes) degrades to a log entry
 * instead of killing the event and every listener after it.</p>
 */
public final class ServerLifecycleEvents {
    private ServerLifecycleEvents() {}

    private static final Logger LOGGER = LoggerFactory.getLogger(ServerLifecycleEvents.class);

    public interface ServerStarting {
        void onServerStarting(MinecraftServer server);
    }

    public interface ServerStarted {
        void onServerStarted(MinecraftServer server);
    }

    public interface ServerStopping {
        void onServerStopping(MinecraftServer server);
    }

    public interface ServerStopped {
        void onServerStopped(MinecraftServer server);
    }

    public static final Event<ServerStarting> SERVER_STARTING = EventFactory.createArrayBacked(
        ServerStarting.class, listeners -> server -> {
            for (ServerStarting listener : listeners) {
                try {
                    listener.onServerStarting(server);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName() + " failed: ", e);
                    LOGGER.warn("[Trinity] Listener {} failed on SERVER_STARTING: {}",
                        listener.getClass().getName(), e.toString());
                }
            }
        });

    public static final Event<ServerStarted> SERVER_STARTED = EventFactory.createArrayBacked(
        ServerStarted.class, listeners -> server -> {
            for (ServerStarted listener : listeners) {
                try {
                    listener.onServerStarted(server);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName() + " failed: ", e);
                    LOGGER.warn("[Trinity] Listener {} failed on SERVER_STARTED: {}",
                        listener.getClass().getName(), e.toString());
                }
            }
        });

    public static final Event<ServerStopping> SERVER_STOPPING = EventFactory.createArrayBacked(
        ServerStopping.class, listeners -> server -> {
            for (ServerStopping listener : listeners) {
                try {
                    listener.onServerStopping(server);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName() + " failed: ", e);
                    LOGGER.warn("[Trinity] Listener {} failed on SERVER_STOPPING: {}",
                        listener.getClass().getName(), e.toString());
                }
            }
        });

    public static final Event<ServerStopped> SERVER_STOPPED = EventFactory.createArrayBacked(
        ServerStopped.class, listeners -> server -> {
            for (ServerStopped listener : listeners) {
                try {
                    listener.onServerStopped(server);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName() + " failed: ", e);
                    LOGGER.warn("[Trinity] Listener {} failed on SERVER_STOPPED: {}",
                        listener.getClass().getName(), e.toString());
                }
            }
        });
}
