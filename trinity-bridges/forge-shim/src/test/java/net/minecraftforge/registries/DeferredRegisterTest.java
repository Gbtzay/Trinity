package net.minecraftforge.registries;

import org.junit.jupiter.api.Test;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.assertThat;

public class DeferredRegisterTest {
    @Test
    void testRegisterAndResolve() {
        DeferredRegister<String> registry = DeferredRegister.create("test_mod");
        Supplier<String> registeredItem = registry.register("test_item", () -> "ItemValue");

        assertThat(registeredItem).isNotNull();
        assertThat(registeredItem.get()).isEqualTo("ItemValue");
    }
}
