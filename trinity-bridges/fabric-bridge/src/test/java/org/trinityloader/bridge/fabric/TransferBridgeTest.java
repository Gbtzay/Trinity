package org.trinityloader.bridge.fabric;

import org.junit.jupiter.api.Test;
import org.trinityloader.bridge.fabric.transfer.NeoForgeItemHandlerStorage;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TransferBridgeTest {
    static class MockItemHandler {
        int stored = 10;
        int maxCapacity = 20;

        public int extract(int amount, boolean simulate) {
            int extracted = Math.min(stored, amount);
            if (!simulate) stored -= extracted;
            return extracted;
        }

        public int insert(int amount, boolean simulate) {
            int inserted = Math.min(maxCapacity - stored, amount);
            if (!simulate) stored += inserted;
            return inserted;
        }
    }

    @Test
    void testSimulatedExtractRollback() {
        MockItemHandler mock = new MockItemHandler();
        NeoForgeItemHandlerStorage storage = new NeoForgeItemHandlerStorage(mock::extract);

        int simulated = storage.simulateExtract(5);
        assertThat(simulated).isEqualTo(5);
        assertThat(mock.stored).isEqualTo(10); // 确认事务未真正改变原数据

        int executed = storage.executeExtract(5);
        assertThat(executed).isEqualTo(5);
        assertThat(mock.stored).isEqualTo(5); // 确认提交后扣除
    }

    @Test
    void testSimulatedInsertRollback() {
        MockItemHandler mock = new MockItemHandler();
        NeoForgeItemHandlerStorage storage = new NeoForgeItemHandlerStorage(mock::extract, mock::insert);

        int simulated = storage.simulateInsert(8);
        assertThat(simulated).isEqualTo(8);
        assertThat(mock.stored).isEqualTo(10); // 确认模拟插入不改变存储

        int executed = storage.executeInsert(8);
        assertThat(executed).isEqualTo(8);
        assertThat(mock.stored).isEqualTo(18); // 确认实际插入改变存储
    }

    @Test
    void testNullValidation() {
        assertThatThrownBy(() -> new NeoForgeItemHandlerStorage(null))
            .isInstanceOf(NullPointerException.class);
    }
}
