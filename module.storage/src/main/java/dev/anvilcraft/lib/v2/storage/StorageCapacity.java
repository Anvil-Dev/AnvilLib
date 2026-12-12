package dev.anvilcraft.lib.v2.storage;

import dev.anvilcraft.lib.v2.util.UnlimitedItemStack;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemInstance;
import net.neoforged.neoforge.transfer.item.ItemResource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 大容量存储的计量方式。共享容量和分种类容量均以普通 64 堆叠物品占用的空间为单位。 */
public record StorageCapacity(Mode mode, int typeLimit, int spaceSize) {
    /** 固定槽位无需按空间折算，共享空间和分种类空间均按需分配槽位。 */
    public enum Mode {
        FIXED_SLOTS,
        SHARED,
        PER_TYPE
    }

    public StorageCapacity {
        Objects.requireNonNull(mode);
        if (mode != Mode.PER_TYPE && typeLimit != Integer.MAX_VALUE
            || mode == Mode.FIXED_SLOTS && spaceSize != Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Unsupported storage limits for " + mode);
        }
        if (typeLimit < 0 || spaceSize < 0) {
            throw new IllegalArgumentException("Negative storage limit: " + typeLimit + ", " + spaceSize);
        }
    }

    /** 每个已有槽位可容纳一种物品，不额外扩展槽位。 */
    public static StorageCapacity fixedSlots() {
        return new StorageCapacity(Mode.FIXED_SLOTS, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    /** 所有物品共用同一份空间。 */
    public static StorageCapacity shared(int space) {
        return new StorageCapacity(Mode.SHARED, Integer.MAX_VALUE, space);
    }

    /** 物品与组件完全相同时共用一个槽位，每个槽位独立计算剩余空间。 */
    public static StorageCapacity perType(int types, int space) {
        return new StorageCapacity(Mode.PER_TYPE, types, space);
    }

    static long spaceFor(int maxStackSize, int count) {
        return (long) Math.ceilDiv(64, maxStackSize) * count;
    }

    public static int computeSpace(ItemResource resource, int count) {
        return (int) Math.min(Integer.MAX_VALUE, spaceFor(resource.getMaxStackSize(), count));
    }

    public static int computeSpace(ItemInstance stack, int count) {
        return (int) Math.min(Integer.MAX_VALUE, spaceFor(stack.getMaxStackSize(), count));
    }

    public static int computeCount(ItemResource resource, int space) {
        return Math.floorDiv(space, Math.ceilDiv(64, resource.getMaxStackSize()));
    }

    public static int computeCount(ItemInstance stack, int space) {
        return Math.floorDiv(space, Math.ceilDiv(64, stack.getMaxStackSize()));
    }

    /** 重建动态槽位时按首次出现顺序合并相同物品。种类上限只限制新增，不能删除存档中的旧种类。 */
    NonNullList<UnlimitedItemStack> compact(List<UnlimitedItemStack> input) {
        Map<ItemResource, UnlimitedItemStack> merged = new LinkedHashMap<>();
        int available = this.spaceSize;
        for (UnlimitedItemStack stack : input) {
            if (stack.isEmpty()) {
                continue;
            }
            ItemResource resource = ItemResource.of(stack.getStack());
            int previous = merged.getOrDefault(resource, UnlimitedItemStack.EMPTY).getCount();
            int capacity = computeCount(resource, available);
            if (this.mode == Mode.PER_TYPE) {
                capacity -= previous;
            }
            int accepted = Math.min(capacity, stack.getCount());
            if (accepted <= 0) {
                continue;
            }
            if (this.mode == Mode.SHARED) {
                available -= computeSpace(resource, accepted);
            }
            merged.put(resource, new UnlimitedItemStack(resource, previous + accepted));
        }
        NonNullList<UnlimitedItemStack> result = NonNullList.createWithCapacity(merged.size());
        result.addAll(merged.values());
        return result;
    }
}
