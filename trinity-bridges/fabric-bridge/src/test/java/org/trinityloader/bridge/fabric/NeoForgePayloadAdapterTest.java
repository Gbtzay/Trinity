package org.trinityloader.bridge.fabric;

import org.junit.jupiter.api.Test;
import org.trinityloader.bridge.fabric.networking.FabricNetworkingBridge;
import org.trinityloader.bridge.fabric.networking.NeoForgePayloadAdapter;
import org.trinityloader.bridge.fabric.networking.NeoForgePayloadRegistration;
import org.trinityloader.bridge.fabric.networking.PacketTransport;
import org.trinityloader.bridge.fabric.networking.PayloadCodec;
import org.trinityloader.bridge.fabric.networking.PayloadDirection;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class NeoForgePayloadAdapterTest {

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

    private static FabricNetworkingBridge newBridge() {
        return new FabricNetworkingBridge((channel, direction, payload) -> {});
    }

    @Test
    void testAdaptsClientToServerChannel() {
        FabricNetworkingBridge bridge = newBridge();
        List<String> received = new CopyOnWriteArrayList<>();
        bridge.register("demo:ping", PayloadDirection.C2S, UTF8, received::add, null);

        List<NeoForgePayloadRegistration> adapted =
            new NeoForgePayloadAdapter(bridge).adapt();

        assertThat(adapted).hasSize(1);
        NeoForgePayloadRegistration registration = adapted.get(0);
        assertThat(registration.channelId()).isEqualTo("demo:ping");
        assertThat(registration.namespace()).isEqualTo("demo");
        assertThat(registration.path()).isEqualTo("ping");
        assertThat(registration.direction()).isEqualTo(PayloadDirection.C2S);
        assertThat(registration.handlesClientToServer()).isTrue();
        assertThat(registration.handlesServerToClient()).isFalse();

        registration.clientToServerDispatcher().dispatch("hello".getBytes(StandardCharsets.UTF_8));
        assertThat(received).containsExactly("hello");
    }

    @Test
    void testAdaptsBidirectionalChannel() {
        FabricNetworkingBridge bridge = newBridge();
        List<String> serverSide = new CopyOnWriteArrayList<>();
        List<String> clientSide = new CopyOnWriteArrayList<>();
        bridge.register("demo:both", PayloadDirection.BIDIRECTIONAL, UTF8,
            serverSide::add, clientSide::add);

        NeoForgePayloadRegistration registration =
            new NeoForgePayloadAdapter(bridge).adapt().get(0);

        assertThat(registration.handlesClientToServer()).isTrue();
        assertThat(registration.handlesServerToClient()).isTrue();

        registration.clientToServerDispatcher().dispatch("c2s".getBytes(StandardCharsets.UTF_8));
        registration.serverToClientDispatcher().dispatch("s2c".getBytes(StandardCharsets.UTF_8));

        assertThat(serverSide).containsExactly("c2s");
        assertThat(clientSide).containsExactly("s2c");
    }

    @Test
    void testApplyToForwardsAllRegistrations() {
        FabricNetworkingBridge bridge = newBridge();
        bridge.register("demo:a", PayloadDirection.C2S, UTF8, payload -> {}, null);
        bridge.register("demo:b", PayloadDirection.S2C, UTF8, null, payload -> {});

        List<NeoForgePayloadRegistration> registered = new ArrayList<>();
        int count = new NeoForgePayloadAdapter(bridge).applyTo(registered::add);

        assertThat(count).isEqualTo(2);
        assertThat(registered).extracting(NeoForgePayloadRegistration::channelId)
            .containsExactlyInAnyOrder("demo:a", "demo:b");
    }

    @Test
    void testAdaptSnapshotReflectsLaterRegistrations() {
        FabricNetworkingBridge bridge = newBridge();
        NeoForgePayloadAdapter adapter = new NeoForgePayloadAdapter(bridge);

        assertThat(adapter.adapt()).isEmpty();

        bridge.register("demo:late", PayloadDirection.C2S, UTF8, payload -> {}, null);

        assertThat(adapter.adapt()).hasSize(1);
    }

    @Test
    void testRegistrationValidation() {
        assertThatThrownBy(() -> new NeoForgePayloadRegistration(
            "invalid", PayloadDirection.C2S, UTF8, payload -> {}, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NeoForgePayloadRegistration(
            "demo:x", null, UTF8, payload -> {}, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new NeoForgePayloadRegistration(
            "demo:x", PayloadDirection.C2S, null, payload -> {}, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new NeoForgePayloadRegistration(
            "demo:x", PayloadDirection.C2S, UTF8, null, null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("dispatcher");
    }

    @Test
    void testNullValidation() {
        assertThatThrownBy(() -> new NeoForgePayloadAdapter(null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new NeoForgePayloadAdapter(newBridge()).applyTo(null))
            .isInstanceOf(NullPointerException.class);
    }
}
