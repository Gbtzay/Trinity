package org.trinityloader.bridge.fabric.networking;

/**
 * Direction of a custom payload, mirroring Fabric's C2S/S2C registration model.
 */
public enum PayloadDirection {
    C2S(true, false),
    S2C(false, true),
    BIDIRECTIONAL(true, true);

    private final boolean clientToServer;
    private final boolean serverToClient;

    PayloadDirection(boolean clientToServer, boolean serverToClient) {
        this.clientToServer = clientToServer;
        this.serverToClient = serverToClient;
    }

    public boolean allowsClientToServer() {
        return clientToServer;
    }

    public boolean allowsServerToClient() {
        return serverToClient;
    }

    public boolean allows(PayloadDirection direction) {
        return direction != null && switch (direction) {
            case C2S -> allowsClientToServer();
            case S2C -> allowsServerToClient();
            case BIDIRECTIONAL -> allowsClientToServer() && allowsServerToClient();
        };
    }
}
