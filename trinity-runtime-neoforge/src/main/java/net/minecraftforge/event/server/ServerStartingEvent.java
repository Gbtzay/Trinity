package net.minecraftforge.event.server;

import net.minecraft.server.MinecraftServer;

/** Forge ServerStartingEvent shim bridged from NeoForge ServerStartingEvent. */
public class ServerStartingEvent {
    private final MinecraftServer server;

    public ServerStartingEvent(MinecraftServer server) {
        this.server = server;
    }

    public MinecraftServer getServer() {
        return server;
    }
}
