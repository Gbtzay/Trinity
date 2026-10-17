package org.trinityloader.bridge.fabric;

import org.junit.jupiter.api.Test;
import org.trinityloader.bridge.fabric.event.FabricEventBridge;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class FabricEventBridgeTest {
    @Test
    void testNamedEventDispatch() {
        FabricEventBridge bridge = new FabricEventBridge();
        AtomicInteger counter = new AtomicInteger(0);

        bridge.register("server_tick", event -> counter.incrementAndGet());
        assertThat(bridge.getListenerCount("server_tick")).isEqualTo(1);
        assertThat(bridge.getListenerCount("unknown_event")).isEqualTo(0);

        bridge.dispatch("server_tick", "tick_data");
        assertThat(counter.get()).isEqualTo(1);

        bridge.dispatch("other_event", "data");
        assertThat(counter.get()).isEqualTo(1);
    }

    interface BaseEvent {}
    static class SubEvent implements BaseEvent {}

    @Test
    void testTypedEventDispatchWithPolymorphism() {
        FabricEventBridge bridge = new FabricEventBridge();
        AtomicBoolean baseReceived = new AtomicBoolean(false);
        AtomicBoolean subReceived = new AtomicBoolean(false);

        bridge.register(BaseEvent.class, event -> baseReceived.set(true));
        bridge.register(SubEvent.class, event -> subReceived.set(true));

        assertThat(bridge.getListenerCount(BaseEvent.class)).isEqualTo(1);
        assertThat(bridge.getListenerCount(SubEvent.class)).isEqualTo(1);

        SubEvent event = new SubEvent();
        bridge.dispatch(event);

        assertThat(baseReceived.get()).isTrue();
        assertThat(subReceived.get()).isTrue();
    }

    @Test
    void testClearListeners() {
        FabricEventBridge bridge = new FabricEventBridge();
        bridge.register("test", e -> {});
        bridge.register(String.class, e -> {});

        assertThat(bridge.getListenerCount("test")).isEqualTo(1);
        assertThat(bridge.getListenerCount(String.class)).isEqualTo(1);

        bridge.clear();

        assertThat(bridge.getListenerCount("test")).isEqualTo(0);
        assertThat(bridge.getListenerCount(String.class)).isEqualTo(0);
    }

    @Test
    void testNullValidation() {
        FabricEventBridge bridge = new FabricEventBridge();
        assertThatThrownBy(() -> bridge.register((String) null, e -> {}))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> bridge.register("test", null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> bridge.register((Class<Object>) null, e -> {}))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> bridge.dispatch(null, new Object()))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> bridge.dispatch(null))
            .isInstanceOf(NullPointerException.class);
    }
}
