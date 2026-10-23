package org.trinityloader.bridge.fabric;

import org.junit.jupiter.api.Test;
import org.trinityloader.bridge.fabric.transfer.NeoForgeFluidHandlerStorage;
import org.trinityloader.bridge.fabric.transfer.TransferTransaction;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class FluidTransferBridgeTest {

    private static final class MockTank implements NeoForgeFluidHandlerStorage.FluidHandler {
        String fluidId;
        long amount;
        final long capacity;

        MockTank(String fluidId, long amount, long capacity) {
            this.fluidId = fluidId;
            this.amount = amount;
            this.capacity = capacity;
        }

        @Override
        public long extract(String requestedFluid, long requestedAmount, boolean simulate) {
            if (!requestedFluid.equals(fluidId) || requestedAmount <= 0) {
                return 0;
            }
            long extracted = Math.min(amount, requestedAmount);
            if (!simulate) {
                amount -= extracted;
            }
            return extracted;
        }

        @Override
        public long insert(String incomingFluid, long incomingAmount, boolean simulate) {
            if (incomingAmount <= 0) {
                return 0;
            }
            if (fluidId != null && !fluidId.equals(incomingFluid)) {
                return 0;
            }
            long inserted = Math.min(capacity - amount, incomingAmount);
            if (!simulate) {
                fluidId = incomingFluid;
                amount += inserted;
            }
            return inserted;
        }
    }

    @Test
    void testSimulateDoesNotMutateStorage() {
        MockTank tank = new MockTank("minecraft:water", 100, 200);
        NeoForgeFluidHandlerStorage storage = new NeoForgeFluidHandlerStorage(tank);

        assertThat(storage.simulateExtract("minecraft:water", 40)).isEqualTo(40);
        assertThat(tank.amount).isEqualTo(100);

        assertThat(storage.executeExtract("minecraft:water", 40)).isEqualTo(40);
        assertThat(tank.amount).isEqualTo(60);

        assertThat(storage.simulateInsert("minecraft:water", 50)).isEqualTo(50);
        assertThat(tank.amount).isEqualTo(60);

        assertThat(storage.executeInsert("minecraft:water", 50)).isEqualTo(50);
        assertThat(tank.amount).isEqualTo(110);
    }

    @Test
    void testMoveToTransfersFluid() {
        MockTank source = new MockTank("minecraft:water", 100, 100);
        MockTank target = new MockTank(null, 0, 200);

        long moved = new NeoForgeFluidHandlerStorage(source)
            .moveTo(new NeoForgeFluidHandlerStorage(target), "minecraft:water", 60);

        assertThat(moved).isEqualTo(60);
        assertThat(source.amount).isEqualTo(40);
        assertThat(target.amount).isEqualTo(60);
        assertThat(target.fluidId).isEqualTo("minecraft:water");
    }

    @Test
    void testMoveToRespectsTargetCapacity() {
        MockTank source = new MockTank("minecraft:water", 100, 100);
        MockTank target = new MockTank(null, 0, 25);

        long moved = new NeoForgeFluidHandlerStorage(source)
            .moveTo(new NeoForgeFluidHandlerStorage(target), "minecraft:water", 80);

        assertThat(moved).isEqualTo(25);
        assertThat(source.amount).isEqualTo(75);
        assertThat(target.amount).isEqualTo(25);
    }

    @Test
    void testMoveToRollsBackWhenTargetRejectsOnExecute() {
        MockTank source = new MockTank("minecraft:water", 100, 100);
        NeoForgeFluidHandlerStorage deceitfulTarget = new NeoForgeFluidHandlerStorage(
            new NeoForgeFluidHandlerStorage.FluidHandler() {
                @Override
                public long extract(String fluidId, long amount, boolean simulate) {
                    return 0;
                }

                @Override
                public long insert(String fluidId, long amount, boolean simulate) {
                    return simulate ? amount : 0;
                }
            });

        long moved = new NeoForgeFluidHandlerStorage(source)
            .moveTo(deceitfulTarget, "minecraft:water", 50);

        assertThat(moved).isZero();
        assertThat(source.amount).isEqualTo(100);
    }

    @Test
    void testMoveToRejectsMismatchedFluid() {
        MockTank source = new MockTank("minecraft:water", 100, 100);
        MockTank target = new MockTank("minecraft:lava", 10, 100);

        long moved = new NeoForgeFluidHandlerStorage(source)
            .moveTo(new NeoForgeFluidHandlerStorage(target), "minecraft:water", 50);

        assertThat(moved).isZero();
        assertThat(source.amount).isEqualTo(100);
        assertThat(target.amount).isEqualTo(10);
    }

    @Test
    void testNonPositiveAmountIsNoOp() {
        MockTank source = new MockTank("minecraft:water", 100, 100);
        MockTank target = new MockTank(null, 0, 100);

        assertThat(new NeoForgeFluidHandlerStorage(source)
            .moveTo(new NeoForgeFluidHandlerStorage(target), "minecraft:water", 0)).isZero();
        assertThat(new NeoForgeFluidHandlerStorage(source)
            .moveTo(new NeoForgeFluidHandlerStorage(target), "minecraft:water", -5)).isZero();
        assertThat(source.amount).isEqualTo(100);
        assertThat(target.amount).isZero();
    }

    @Test
    void testInvalidArgumentsAreRejected() {
        MockTank tank = new MockTank("minecraft:water", 100, 100);
        NeoForgeFluidHandlerStorage storage = new NeoForgeFluidHandlerStorage(tank);

        assertThatThrownBy(() -> new NeoForgeFluidHandlerStorage(null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> storage.executeExtract(" ", 1))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.executeExtract("minecraft:water", -1))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testTransactionRollsBackInReverseOrder() {
        List<String> events = new ArrayList<>();

        try (TransferTransaction transaction = new TransferTransaction()) {
            transaction.onRollback(() -> events.add("first"));
            transaction.onRollback(() -> events.add("second"));
            assertThat(transaction.pendingRollbacks()).isEqualTo(2);
        }

        assertThat(events).containsExactly("second", "first");
    }

    @Test
    void testCommittedTransactionSkipsRollback() {
        List<String> events = new ArrayList<>();

        try (TransferTransaction transaction = new TransferTransaction()) {
            transaction.onRollback(() -> events.add("rollback"));
            transaction.commit();
            assertThat(transaction.isCommitted()).isTrue();
            assertThat(transaction.pendingRollbacks()).isZero();
        }

        assertThat(events).isEmpty();
        assertThatThrownBy(() -> {
            try (TransferTransaction transaction = new TransferTransaction()) {
                transaction.commit();
                transaction.onRollback(() -> {});
            }
        }).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void testRollbackFailuresAreAggregated() {
        TransferTransaction transaction = new TransferTransaction();
        transaction.onRollback(() -> {
            throw new IllegalStateException("boom-1");
        });
        transaction.onRollback(() -> {
            throw new IllegalStateException("boom-2");
        });

        assertThatThrownBy(transaction::close)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("rollback failed")
            .satisfies(error -> assertThat(error.getCause().getSuppressed()).hasSize(1));
    }
}
