package org.trinityloader.bridge.fabric.transfer;

import java.util.Objects;

/**
 * Adapts a NeoForge-style fluid handler (droplet amounts) to Fabric Transfer
 * semantics. Every operation is available in simulate and execute form; the
 * bridge never mutates the handler during simulation.
 */
public final class NeoForgeFluidHandlerStorage {
    public interface FluidHandler {
        long extract(String fluidId, long amount, boolean simulate);

        long insert(String fluidId, long amount, boolean simulate);
    }

    private final FluidHandler handler;

    public NeoForgeFluidHandlerStorage(FluidHandler handler) {
        this.handler = Objects.requireNonNull(handler, "handler must not be null");
    }

    public long simulateExtract(String fluidId, long amount) {
        return extract(fluidId, amount, true);
    }

    public long executeExtract(String fluidId, long amount) {
        return extract(fluidId, amount, false);
    }

    public long simulateInsert(String fluidId, long amount) {
        return insert(fluidId, amount, true);
    }

    public long executeInsert(String fluidId, long amount) {
        return insert(fluidId, amount, false);
    }

    /**
     * Moves fluid into {@code target} using the simulate-then-execute pattern.
     * If the target accepts less than was extracted, the remainder is inserted
     * back into this handler.
     *
     * @return the amount actually transferred
     */
    public long moveTo(NeoForgeFluidHandlerStorage target, String fluidId, long amount) {
        Objects.requireNonNull(target, "target must not be null");
        requireFluid(fluidId);
        if (amount <= 0) {
            return 0;
        }

        long available = simulateExtract(fluidId, amount);
        if (available <= 0) {
            return 0;
        }

        long accepted = target.simulateInsert(fluidId, available);
        if (accepted <= 0) {
            return 0;
        }

        long extracted = executeExtract(fluidId, accepted);
        if (extracted <= 0) {
            return 0;
        }

        long inserted = target.executeInsert(fluidId, extracted);
        if (inserted < extracted) {
            long remainder = extracted - inserted;
            long restored = executeInsert(fluidId, remainder);
            if (restored < remainder) {
                throw new IllegalStateException(
                    "Failed to roll back " + (remainder - restored) + " droplets of " + fluidId);
            }
        }
        return inserted;
    }

    private long extract(String fluidId, long amount, boolean simulate) {
        requireFluid(fluidId);
        requireNonNegative(amount);
        return handler.extract(fluidId, amount, simulate);
    }

    private long insert(String fluidId, long amount, boolean simulate) {
        requireFluid(fluidId);
        requireNonNegative(amount);
        return handler.insert(fluidId, amount, simulate);
    }

    private static void requireFluid(String fluidId) {
        Objects.requireNonNull(fluidId, "fluidId must not be null");
        if (fluidId.isBlank()) {
            throw new IllegalArgumentException("fluidId must not be blank");
        }
    }

    private static void requireNonNegative(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("amount must not be negative: " + amount);
        }
    }
}
