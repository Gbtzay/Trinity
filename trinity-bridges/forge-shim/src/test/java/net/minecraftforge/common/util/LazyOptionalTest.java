package net.minecraftforge.common.util;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.assertThat;

public class LazyOptionalTest {
    @Test
    void testLazyResolution() {
        AtomicBoolean supplierCalled = new AtomicBoolean(false);
        LazyOptional<String> opt = LazyOptional.of(() -> {
            supplierCalled.set(true);
            return "CapabilityResolved";
        });

        assertThat(supplierCalled.get()).isFalse();
        assertThat(opt.resolve().orElse("")).isEqualTo("CapabilityResolved");
        assertThat(supplierCalled.get()).isTrue();
    }

    @Test
    void testEmpty() {
        LazyOptional<String> empty = LazyOptional.empty();
        assertThat(empty.resolve()).isEmpty();
    }
}
