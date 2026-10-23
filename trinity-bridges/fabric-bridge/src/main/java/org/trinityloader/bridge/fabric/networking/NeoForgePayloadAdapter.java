package org.trinityloader.bridge.fabric.networking;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Converts Fabric channel registrations into NeoForge payload registrations.
 * Each adapted registration binds dispatchers back to the bridge, so an
 * incoming NeoForge packet is decoded once and delivered to the Fabric handler.
 */
public final class NeoForgePayloadAdapter {
    private final FabricNetworkingBridge bridge;

    public NeoForgePayloadAdapter(FabricNetworkingBridge bridge) {
        this.bridge = Objects.requireNonNull(bridge, "bridge must not be null");
    }

    public List<NeoForgePayloadRegistration> adapt() {
        List<NeoForgePayloadRegistration> adapted = new ArrayList<>();
        for (ChannelRegistration registration : bridge.registrations()) {
            String channelId = registration.channelId();
            PayloadDispatcher toServer = registration.hasClientToServerHandler()
                ? payload -> bridge.receiveFromClient(channelId, payload)
                : null;
            PayloadDispatcher toClient = registration.hasServerToClientHandler()
                ? payload -> bridge.receiveFromServer(channelId, payload)
                : null;
            adapted.add(new NeoForgePayloadRegistration(
                channelId,
                registration.direction(),
                registration.codec(),
                toServer,
                toClient));
        }
        return List.copyOf(adapted);
    }

    /**
     * Immediately forwards every adapted registration to the supplied registry.
     *
     * @return the number of registrations applied
     */
    public int applyTo(NeoForgePayloadRegistry registry) {
        Objects.requireNonNull(registry, "registry must not be null");
        List<NeoForgePayloadRegistration> adapted = adapt();
        for (NeoForgePayloadRegistration registration : adapted) {
            registry.register(registration);
        }
        return adapted.size();
    }
}
