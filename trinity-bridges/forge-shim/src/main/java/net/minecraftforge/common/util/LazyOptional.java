package net.minecraftforge.common.util;

import java.util.Optional;
import java.util.function.Supplier;

public class LazyOptional<T> {
    private final Supplier<T> supplier;
    private T resolved;
    private boolean isResolved = false;

    private LazyOptional(Supplier<T> supplier) {
        this.supplier = supplier;
    }

    public static <T> LazyOptional<T> of(Supplier<T> supplier) {
        return new LazyOptional<>(supplier);
    }

    public static <T> LazyOptional<T> empty() {
        return new LazyOptional<>(() -> null);
    }

    public synchronized Optional<T> resolve() {
        if (!isResolved) {
            resolved = supplier != null ? supplier.get() : null;
            isResolved = true;
        }
        return Optional.ofNullable(resolved);
    }
}
