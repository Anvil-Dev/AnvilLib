package dev.anvilcraft.lib.v2.power;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * 单次电网结算。先登记固定供需与储能设备，再均分余量，最后按需充放电。
 * 只刷新显示或拓扑时调用 {@link #balance()}，不触发储能设备的写入。
 */
public final class PowerDispatch {
    private final List<IntUnaryOperator> flexible = new ArrayList<>();
    private final List<PowerNode.Storage> storages = new ArrayList<>();
    private long generated;
    private long consumed;
    private boolean infinite;

    /** 存储元件单独结算，其他兼具两种角色的元件同时统计产出和需求。 */
    public void include(PowerNode<?> node) {
        if (node instanceof PowerNode.Storage storage) {
            this.storages.add(storage);
            return;
        }
        if (node instanceof PowerNode.Producer producer) {
            this.generated += producer.getOutputPower();
            this.infinite |= producer.isInfinitePower();
        }
        if (node instanceof PowerNode.Consumer consumer) {
            this.consumed += consumer.getInputPower();
        }
    }

    /** 动态元件的净负载，正值表示用电，负值表示发电。 */
    public void demand(int power) {
        if (power > 0) {
            this.consumed += power;
        } else {
            this.generated -= power;
        }
    }

    /** 登记可调负载。回调接收分配上限并返回实际使用量。 */
    public void share(IntUnaryOperator load) {
        this.flexible.add(load);
    }

    /** 按固定供需的剩余功率计算所有可调负载的份额。 */
    public Balance balance() {
        long used = this.consumed;
        if (!this.flexible.isEmpty()) {
            int share = Math.clamp((this.generated - used) / this.flexible.size(), 0, Integer.MAX_VALUE);
            for (IntUnaryOperator load : this.flexible) {
                used += load.applyAsInt(share);
            }
        }
        return new Balance(this.generated, used, this.infinite);
    }

    /** 仅当所有储能设备合计能填补缺口时放电，避免过载时耗尽储能。 */
    public Balance exchange(Balance balance) {
        long remaining = balance.remaining();
        if (remaining >= 0) {
            for (PowerNode.Storage storage : this.storages) {
                if (remaining == 0) {
                    break;
                }
                int offered = (int) Math.min(remaining, Integer.MAX_VALUE);
                remaining -= offered - storage.insert(offered);
            }
            return balance;
        }
        long available = 0;
        for (PowerNode.Storage storage : this.storages) {
            available += storage.getOutputPower();
            if (available + remaining >= 0) {
                long output = balance.generated;
                for (PowerNode.Storage selected : this.storages) {
                    if (output >= balance.consumed) {
                        break;
                    }
                    output += selected.extract((int) Math.min(balance.consumed - output, Integer.MAX_VALUE));
                }
                return new Balance(output, balance.consumed, balance.infinite);
            }
        }
        return balance;
    }

    /** 电网本周期的供需快照。 */
    public record Balance(long generated, long consumed, boolean infinite) {
        public long remaining() {
            return this.generated - this.consumed;
        }

        public boolean working() {
            return this.generated >= this.consumed;
        }
    }
}
