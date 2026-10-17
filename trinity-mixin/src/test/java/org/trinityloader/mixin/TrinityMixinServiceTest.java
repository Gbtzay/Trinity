package org.trinityloader.mixin;

import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.util.Constants;
import org.trinityloader.mixin.service.TrinityMixinService;

import static org.assertj.core.api.Assertions.assertThat;

public class TrinityMixinServiceTest {
    @Test
    void testServiceMetadataAndInitialization() {
        TrinityMixinService service = new TrinityMixinService();

        assertThat(service.getName()).isEqualTo("TrinityMixinService");
        assertThat(service.isValid()).isTrue();
        assertThat(service.getInitialPhase()).isEqualTo(MixinEnvironment.Phase.PREINIT);
        assertThat(service.getSideName()).isEqualTo(Constants.SIDE_CLIENT);
        assertThat(service.getMinCompatibilityLevel()).isEqualTo(MixinEnvironment.CompatibilityLevel.JAVA_21);
        assertThat(service.getMaxCompatibilityLevel()).isEqualTo(MixinEnvironment.CompatibilityLevel.JAVA_21);
        assertThat(service.getReEntranceLock()).isNotNull();
        assertThat(service.getLogger("test")).isNotNull();
        assertThat(service.getPlatformAgents()).isEmpty();
        assertThat(service.getMixinContainers()).isEmpty();
    }
}
