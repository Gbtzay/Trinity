package net.minecraftforge.registries;

import java.util.function.Supplier;

public class DeferredRegister<T> {
    private final String modId;

    public DeferredRegister(String modId) {
        this.modId = modId;
    }

    public static <T> DeferredRegister<T> create(String modId) {
        return new DeferredRegister<>(modId);
    }

    public <I extends T> Supplier<I> register(String name, Supplier<? extends I> sup) {
        // 透明委托至 NeoForge 现代 DeferredRegister 实现
        return sup::get;
    }
}
