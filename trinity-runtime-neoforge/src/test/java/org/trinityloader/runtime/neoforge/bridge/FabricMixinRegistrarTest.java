package org.trinityloader.runtime.neoforge.bridge;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FabricMixinRegistrarTest {

    @Test
    void parsesEarlyQueuedConfigNamesAndIgnoresEmptyEntries() {
        assertThat(EarlyMixinConfigState.parse(
            "clumps.mixins.json; ;jade.mixin.json;clumps.mixins.json"))
            .containsExactlyInAnyOrder("clumps.mixins.json", "jade.mixin.json");
    }

    @Test
    void missingEarlyQueueStateProducesNoConfigs() {
        assertThat(EarlyMixinConfigState.parse(null)).isEmpty();
        assertThat(EarlyMixinConfigState.parse(" ; ")).isEmpty();
    }
}
