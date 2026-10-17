package org.trinityloader.bridge.fabric.transfer;

import java.util.Objects;

/**
 * Bridges NeoForge {@code IItemHandler} extract/insert operations
 * to Fabric Transfer API Storage simulated/executable transactions.
 */
public class NeoForgeItemHandlerStorage {
    @FunctionalInterface
    public interface ExtractFunction {
        int extract(int amount, boolean simulate);
    }

    @FunctionalInterface
    public interface InsertFunction {
        int insert(int amount, boolean simulate);
    }

    private final ExtractFunction extractFn;
    private final InsertFunction insertFn;

    public NeoForgeItemHandlerStorage(ExtractFunction extractFn) {
        this(extractFn, (amount, simulate) -> 0);
    }

    public NeoForgeItemHandlerStorage(ExtractFunction extractFn, InsertFunction insertFn) {
        this.extractFn = Objects.requireNonNull(extractFn, "extractFn must not be null");
        this.insertFn = Objects.requireNonNull(insertFn, "insertFn must not be null");
    }

    public int simulateExtract(int amount) {
        return extractFn.extract(amount, true);
    }

    public int executeExtract(int amount) {
        return extractFn.extract(amount, false);
    }

    public int simulateInsert(int amount) {
        return insertFn.insert(amount, true);
    }

    public int executeInsert(int amount) {
        return insertFn.insert(amount, false);
    }
}
