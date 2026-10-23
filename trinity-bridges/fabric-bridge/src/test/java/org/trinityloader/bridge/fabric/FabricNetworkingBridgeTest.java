package org.trinityloader.bridge.fabric;

import org.junit.jupiter.api.Test;
import org.trinityloader.bridge.fabric.networking.ChannelRegistration;
import org.trinityloader.bridge.fabric.networking.FabricNetworkingBridge;
import org.trinityloader.bridge.fabric.networking.PacketTransport;
import org.trinityloader.bridge.fabric.networking.PayloadCodec;
import org.trinityloader.bridge.fabric.networking.PayloadDirection;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class FabricNetworkingBridgeTest {

    private static final PayloadCodec<String> UTF8 = new PayloadCodec<>() {
        @Override
        public byte[] encode(String payload) {
            return payload.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public String decode(byte[] data) {
            return new String(data, StandardCharsets.UTF_8);
        }
    };

    private static final class RecordingTransport implements PacketTransport {
        final List<String> channels = new ArrayList<>();
        final List<PayloadDirection> directions = new ArrayList<>();
        final List<byte[]> payloads = new ArrayList<>();

        @Override
        public void send(String channelId, PayloadDirection direction, byte[] payload) {
            channels.add(channelId);
            directions.add(direction);
            payloads.add(payload.clone());
        }
    }

    @Test
    void testClientToServerRoundTrip() {
        RecordingTransport transport = new RecordingTransport();
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(transport);
        AtomicReference<String> received = new AtomicReference<>();

        bridge.register("demo:ping", PayloadDirection.C2S, UTF8, received::set, null);

        bridge.sendToServer("demo:ping", "hello");
        assertThat(transport.channels).containsExactly("demo:ping");
        assertThat(transport.directions).containsExactly(PayloadDirection.C2S);
        assertThat(new String(transport.payloads.get(0), StandardCharsets.UTF_8)).isEqualTo("hello");
        assertThat(received.get()).isNull();

        bridge.receiveFromClient("demo:ping", "pong".getBytes(StandardCharsets.UTF_8));
        assertThat(received.get()).isEqualTo("pong");
    }

    @Test
    void testServerToClientRoundTrip() {
        RecordingTransport transport = new RecordingTransport();
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(transport);
        AtomicReference<String> received = new AtomicReference<>();

        bridge.register("demo:sync", PayloadDirection.S2C, UTF8, null, received::set);

        bridge.sendToClient("demo:sync", "state");
        assertThat(transport.payloads).hasSize(1);

        bridge.receiveFromServer("demo:sync", "update".getBytes(StandardCharsets.UTF_8));
        assertThat(received.get()).isEqualTo("update");
    }

    @Test
    void testBidirectionalChannelAcceptsBothSides() {
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(new RecordingTransport());
        List<String> serverSide = new ArrayList<>();
        List<String> clientSide = new ArrayList<>();

        bridge.register("demo:both", PayloadDirection.BIDIRECTIONAL, UTF8, serverSide::add, clientSide::add);

        bridge.sendToServer("demo:both", "from-client");
        bridge.sendToClient("demo:both", "from-server");
        bridge.receiveFromClient("demo:both", "c2s".getBytes(StandardCharsets.UTF_8));
        bridge.receiveFromServer("demo:both", "s2c".getBytes(StandardCharsets.UTF_8));

        assertThat(serverSide).containsExactly("c2s");
        assertThat(clientSide).containsExactly("s2c");
    }

    @Test
    void testDirectionEnforcement() {
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(new RecordingTransport());
        bridge.register("demo:clientbound", PayloadDirection.S2C, UTF8, null, payload -> {});

        assertThatThrownBy(() -> bridge.sendToServer("demo:clientbound", "nope"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("does not allow");
        assertThatThrownBy(() -> bridge.receiveFromClient("demo:clientbound", new byte[0]))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("does not accept");
    }

    @Test
    void testRejectsInvalidChannelIds() {
        assertThatThrownBy(() -> FabricNetworkingBridge.validateChannelId("no-namespace"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FabricNetworkingBridge.validateChannelId("Demo:ping"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FabricNetworkingBridge.validateChannelId("demo:"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FabricNetworkingBridge.validateChannelId(":ping"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FabricNetworkingBridge.validateChannelId("minecraft:reserved"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("reserved");
        assertThatThrownBy(() -> FabricNetworkingBridge.validateChannelId(
            "demo:" + "a".repeat(FabricNetworkingBridge.MAX_CHANNEL_LENGTH)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exceeds");
    }

    @Test
    void testRejectsDuplicateRegistration() {
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(new RecordingTransport());
        bridge.register("demo:once", PayloadDirection.C2S, UTF8, payload -> {}, null);

        assertThatThrownBy(() ->
            bridge.register("demo:once", PayloadDirection.C2S, UTF8, payload -> {}, null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("already registered");
    }

    @Test
    void testRejectsOversizedPayload() {
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(new RecordingTransport());
        PayloadCodec<byte[]> oversized = new PayloadCodec<>() {
            @Override
            public byte[] encode(byte[] payload) {
                return payload;
            }

            @Override
            public byte[] decode(byte[] data) {
                return data;
            }
        };
        bridge.register("demo:big", PayloadDirection.C2S, oversized, payload -> {}, null);

        byte[] tooBig = new byte[FabricNetworkingBridge.MAX_PAYLOAD_SIZE + 1];
        assertThatThrownBy(() -> bridge.sendToServer("demo:big", tooBig))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exceeds");
    }

    @Test
    void testUnknownChannelIsRejected() {
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(new RecordingTransport());

        assertThatThrownBy(() -> bridge.sendToServer("demo:missing", "x"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unknown channel");
        assertThatThrownBy(() -> bridge.receiveFromServer("demo:missing", new byte[0]))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unknown channel");
    }

    @Test
    void testDrainToForwardsRegistrations() {
        FabricNetworkingBridge bridge = new FabricNetworkingBridge(new RecordingTransport());
        bridge.register("demo:a", PayloadDirection.C2S, UTF8, payload -> {}, null);
        bridge.register("demo:b", PayloadDirection.S2C, UTF8, null, payload -> {});

        List<ChannelRegistration> drained = new ArrayList<>();
        bridge.drainTo((channelId, direction, codec) ->
            drained.add(new ChannelRegistration(channelId, direction, codec,
                payload -> {}, payload -> {})));

        assertThat(drained).hasSize(2);
        assertThat(drained).extracting(ChannelRegistration::channelId)
            .containsExactlyInAnyOrder("demo:a", "demo:b");
        assertThat(bridge.size()).isEqualTo(2);
    }

    @Test
    void testNullValidation() {
        assertThatThrownBy(() -> new FabricNetworkingBridge(null))
            .isInstanceOf(NullPointerException.class);

        FabricNetworkingBridge bridge = new FabricNetworkingBridge(new RecordingTransport());
        assertThatThrownBy(() -> bridge.register(null, PayloadDirection.C2S, UTF8, payload -> {}, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> bridge.register("demo:x", null, UTF8, payload -> {}, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> bridge.register("demo:x", PayloadDirection.C2S, null, payload -> {}, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> bridge.register("demo:x", PayloadDirection.C2S, UTF8, null, null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("handler");
    }
}
