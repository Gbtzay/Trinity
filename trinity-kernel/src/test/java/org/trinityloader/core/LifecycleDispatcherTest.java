package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class LifecycleDispatcherTest {

    @Test
    void testListenersRunInRegistrationOrder() {
        LifecycleDispatcher dispatcher = new LifecycleDispatcher();
        List<String> events = new ArrayList<>();

        dispatcher.register(TrinityPhase.P2_COMMON_INIT, context -> events.add("first"));
        dispatcher.register(TrinityPhase.P2_COMMON_INIT, context -> events.add("second"));

        dispatcher.fire(TrinityPhase.P2_COMMON_INIT,
            new LifecycleContext(Path.of("."), EnvType.CLIENT));

        assertThat(events).containsExactly("first", "second");
        assertThat(dispatcher.listenerCount(TrinityPhase.P2_COMMON_INIT)).isEqualTo(2);
        assertThat(dispatcher.fireCount(TrinityPhase.P2_COMMON_INIT)).isEqualTo(1);
        assertThat(dispatcher.fireCount(TrinityPhase.P3_ENVIRONMENT_SETUP)).isZero();
    }

    @Test
    void testContextCarriesModsAndEnvironment() {
        LifecycleDispatcher dispatcher = new LifecycleDispatcher();
        AtomicInteger seen = new AtomicInteger();

        dispatcher.register(TrinityPhase.P1_CONSTRUCTION, context -> {
            assertThat(context.envType()).isEqualTo(EnvType.SERVER);
            assertThat(context.gameDir()).isEqualTo(Path.of("run"));
            seen.incrementAndGet();
        });

        dispatcher.fire(TrinityPhase.P1_CONSTRUCTION,
            new LifecycleContext(Path.of("run"), EnvType.SERVER));

        assertThat(seen).hasValue(1);
    }

    @Test
    void testListenerFailureIsWrappedWithPhase() {
        LifecycleDispatcher dispatcher = new LifecycleDispatcher();
        dispatcher.register(TrinityPhase.P0_BOOTSTRAP, context -> {
            throw new IllegalStateException("listener boom");
        });

        assertThatThrownBy(() -> dispatcher.fire(
            TrinityPhase.P0_BOOTSTRAP, new LifecycleContext(Path.of("."), EnvType.CLIENT)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("P0_BOOTSTRAP")
            .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void testClearRemovesListenersAndCounts() {
        LifecycleDispatcher dispatcher = new LifecycleDispatcher();
        dispatcher.register(TrinityPhase.P4_LOAD_COMPLETE, context -> {});
        dispatcher.fire(TrinityPhase.P4_LOAD_COMPLETE, new LifecycleContext(Path.of("."), EnvType.CLIENT));

        dispatcher.clear();

        assertThat(dispatcher.listenerCount(TrinityPhase.P4_LOAD_COMPLETE)).isZero();
        assertThat(dispatcher.fireCount(TrinityPhase.P4_LOAD_COMPLETE)).isZero();
    }

    @Test
    void testNullValidation() {
        LifecycleDispatcher dispatcher = new LifecycleDispatcher();
        assertThatThrownBy(() -> dispatcher.register(null, context -> {}))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> dispatcher.register(TrinityPhase.P0_BOOTSTRAP, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> dispatcher.fire(null, new LifecycleContext(Path.of("."), EnvType.CLIENT)))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> dispatcher.fire(TrinityPhase.P0_BOOTSTRAP, null))
            .isInstanceOf(NullPointerException.class);
    }
}
