package dev.anvilcraft.lib.v2.storage;

import com.mojang.serialization.Codec;
import dev.anvilcraft.lib.v2.util.UnlimitedItemStack;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.StacksResourceHandler;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 维护数量和空槽索引的物品存储。通过 NeoForge 事务插入或提取时，索引与物品栈一起回滚。 */
public class IndexedItemStorage extends StacksResourceHandler<UnlimitedItemStack, ItemResource> {
    public static final String STACKS_KEY = VALUE_IO_KEY;
    public static final String SPACE_SIZE_KEY = "space_size";
    public static final String TYPE_LIMIT_KEY = "type_limit";
    public static final Codec<NonNullList<UnlimitedItemStack>> STACKS_CODEC = UnlimitedItemStack.OPTIONAL_CODEC
        .listOf()
        .xmap(IndexedItemStorage::constructStackList, IndexedItemStorage::trim);
    public static final StreamCodec<RegistryFriendlyByteBuf, NonNullList<UnlimitedItemStack>> STACKS_STREAM_CODEC =
        UnlimitedItemStack.STREAM_CODEC
            .apply(ByteBufCodecs.list())
            .map(IndexedItemStorage::constructStackList, IndexedItemStorage::trim);

    private final ItemStorageIndex<ItemResource> itemIndex = new ItemStorageIndex<>();
    private final Map<Integer, SnapshotJournal<UnlimitedItemStack>> indexJournals = new HashMap<>();

    private StorageCapacity limits;

    /** 创建固定槽位的存储。 */
    public IndexedItemStorage(int size) {
        super(size, UnlimitedItemStack.EMPTY, UnlimitedItemStack.OPTIONAL_CODEC);
        this.limits = StorageCapacity.fixedSlots();
        this.rebuildIndex();
    }

    /** 创建按容量扩展的存储，固定槽位模式从传入列表取得槽数。 */
    public IndexedItemStorage(StorageCapacity limits, List<UnlimitedItemStack> stacks) {
        super(limits.mode() == StorageCapacity.Mode.FIXED_SLOTS
            ? constructStackList(stacks.stream().map(UnlimitedItemStack::copy).toList())
            : limits.compact(stacks), UnlimitedItemStack.EMPTY, UnlimitedItemStack.OPTIONAL_CODEC);
        this.limits = limits;
        this.rebuildIndex();
    }

    /** 返回当前生效的容量策略。 */
    public StorageCapacity limits() {
        return this.limits;
    }

    /** 扩容时保留当前槽位编号，避免正在使用的索引失效。 */
    public void expand(StorageCapacity limits) {
        if (limits.mode() != this.limits.mode() || limits.spaceSize() < this.limits.spaceSize()
            || limits.typeLimit() < this.limits.typeLimit()) {
            throw new IllegalArgumentException("Incompatible storage expansion: " + limits);
        }
        this.limits = limits;
    }

    /** 同步或载入存档时重新应用容量，固定槽位保留原有的空槽。 */
    protected void restore(StorageCapacity limits, List<UnlimitedItemStack> stacks) {
        if (this.limits.mode() != limits.mode()) {
            throw new IllegalArgumentException("Cannot change storage mode");
        }
        this.limits = limits;
        this.setStacks(limits.mode() == StorageCapacity.Mode.FIXED_SLOTS ? constructStackList(stacks) : limits.compact(stacks));
    }

    @Override
    protected ItemResource getResourceFrom(UnlimitedItemStack stack) {
        return ItemResource.of(stack.getStack());
    }

    @Override
    protected int getAmountFrom(UnlimitedItemStack stack) {
        return stack.getCount();
    }

    @Override
    protected UnlimitedItemStack getStackFrom(ItemResource resource, int amount) {
        return amount == 0 ? UnlimitedItemStack.EMPTY : new UnlimitedItemStack(resource, amount);
    }

    @Override
    protected UnlimitedItemStack copyOf(UnlimitedItemStack stack) {
        return stack.copy();
    }

    @Override
    protected int getCapacity(int index, ItemResource resource) {
        return switch (this.limits.mode()) {
            case FIXED_SLOTS -> Integer.MAX_VALUE;
            case PER_TYPE -> StorageCapacity.computeCount(resource, this.limits.spaceSize());
            case SHARED -> {
                int remaining = Math.max(0, this.limits.spaceSize() - this.indexedSpace());
                long capacity = this.getAmountAsLong(index) + StorageCapacity.computeCount(resource, remaining);
                yield (int) Math.min(Integer.MAX_VALUE, capacity);
            }
        };
    }

    @Override
    protected boolean matches(UnlimitedItemStack stack, ItemResource resource) {
        return stack.isSameItemSameComponents(resource);
    }

    /** 统计已占用的槽位。分种类模式下每种物品仅占一个槽位。 */
    public int getTypeCount() {
        return this.itemIndex.entries();
    }

    /** 指定物品的数量由单槽变更维护，查询不扫描库存。 */
    public long count(ItemResource resource) {
        return this.itemIndex.count(resource);
    }

    /** 返回首个匹配槽位，找不到时返回 -1。 */
    public int findSlot(ItemResource resource) {
        return this.itemIndex.first(resource);
    }

    protected int firstEmptySlot() {
        return this.itemIndex.emptySlot();
    }

    protected int indexedSpace() {
        return this.itemIndex.space();
    }

    private void updateIndex(int slot, UnlimitedItemStack stack) {
        this.itemIndex.update(slot, stack.isEmpty() ? null : ItemResource.of(stack.getStack()),
            stack.getCount(), stack.isEmpty() ? 64 : stack.getStack().getMaxStackSize());
    }

    private void rebuildIndex() {
        this.itemIndex.clear();
        for (int slot = 0; slot < this.stacks.size(); slot++) {
            this.updateIndex(slot, this.stacks.get(slot));
        }
    }

    private void snapshotIndex(int slot, TransactionContext transaction) {
        this.indexJournals.computeIfAbsent(slot, index -> new SnapshotJournal<UnlimitedItemStack>() {
            @Override
            protected UnlimitedItemStack createSnapshot() {
                return IndexedItemStorage.this.stacks.get(index).copy();
            }

            @Override
            protected void revertToSnapshot(UnlimitedItemStack snapshot) {
                IndexedItemStorage.this.updateIndex(index, snapshot);
            }
        }).updateSnapshots(transaction);
    }

    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        Objects.checkIndex(index, this.size());
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        if (this.limits.mode() == StorageCapacity.Mode.PER_TYPE && this.stacks.get(index).isEmpty()
            && (this.getTypeCount() >= this.limits.typeLimit() || this.findSlot(resource) >= 0)) {
            return 0;
        }
        this.snapshotIndex(index, transaction);
        int inserted = super.insert(index, resource, amount, transaction);
        this.updateIndex(index, this.stacks.get(index));
        return inserted;
    }

    @Override
    public int insert(ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        if (amount == 0) {
            return 0;
        }
        if (this.limits.mode() == StorageCapacity.Mode.PER_TYPE) {
            int matching = this.findSlot(resource);
            if (matching >= 0) {
                return this.insert(matching, resource, amount, transaction);
            }
            if (this.getTypeCount() >= this.limits.typeLimit()) {
                return 0;
            }
        }
        int inserted = 0;
        for (int slot : this.itemIndex.slots(resource)) {
            inserted += this.insert(slot, resource, amount - inserted, transaction);
            if (inserted == amount) {
                return inserted;
            }
        }
        if (this.firstEmptySlot() == this.size() && this.canAppend(resource)) {
            this.appendSlot();
        }
        while (inserted < amount && this.firstEmptySlot() < this.size()) {
            int accepted = this.insert(this.firstEmptySlot(), resource, amount - inserted, transaction);
            if (accepted == 0) {
                break;
            }
            inserted += accepted;
        }
        return inserted;
    }

    private boolean canAppend(ItemResource resource) {
        return switch (this.limits.mode()) {
            case FIXED_SLOTS -> false;
            case PER_TYPE -> StorageCapacity.computeCount(resource, this.limits.spaceSize()) > 0;
            case SHARED -> StorageCapacity.computeCount(resource, this.limits.spaceSize() - this.indexedSpace()) > 0;
        };
    }

    @Override
    public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
        Objects.checkIndex(index, this.size());
        this.snapshotIndex(index, transaction);
        int extracted = super.extract(index, resource, amount, transaction);
        this.updateIndex(index, this.stacks.get(index));
        return extracted;
    }

    @Override
    public int extract(ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        int extracted = 0;
        for (int slot : this.itemIndex.slots(resource)) {
            extracted += this.extract(slot, resource, amount - extracted, transaction);
            if (extracted == amount) {
                break;
            }
        }
        return extracted;
    }

    @Override
    public void set(int slot, ItemResource resource, int amount) {
        Objects.checkIndex(slot, this.size());
        TransferPreconditions.checkNonNegative(amount);
        if (resource.isEmpty() && amount > 0) {
            throw new IllegalArgumentException("Resource is empty but the amount is positive: " + amount);
        }
        if (amount > 0) {
            this.validateReplacement(slot, resource, amount);
        }
        UnlimitedItemStack old = this.stacks.set(slot, this.getStackFrom(resource, amount));
        this.updateIndex(slot, this.stacks.get(slot));
        this.onContentsChanged(slot, old);
    }

    private void validateReplacement(int slot, ItemResource resource, int amount) {
        if (this.limits.mode() == StorageCapacity.Mode.FIXED_SLOTS) {
            return;
        }
        UnlimitedItemStack old = this.stacks.get(slot);
        int available = this.limits.spaceSize();
        if (this.limits.mode() == StorageCapacity.Mode.SHARED) {
            int oldSpace = old.isEmpty() ? 0 : StorageCapacity.computeSpace(old, old.getCount());
            available -= this.indexedSpace() - oldSpace;
        } else {
            int match = this.findSlot(resource);
            if (match >= 0 && match != slot || old.isEmpty() && this.getTypeCount() >= this.limits.typeLimit()) {
                throw new IllegalArgumentException("Item type cannot occupy slot " + slot);
            }
        }
        if (amount > StorageCapacity.computeCount(resource, available)) {
            throw new IllegalArgumentException("Stack exceeds storage capacity");
        }
    }

    @Override
    public NonNullList<UnlimitedItemStack> copyToList() {
        return constructStackList(this.stacks.stream().map(UnlimitedItemStack::copy).toList());
    }

    @Override
    protected void setStacks(NonNullList<UnlimitedItemStack> stacks) {
        super.setStacks(constructStackList(stacks.stream().map(UnlimitedItemStack::copy).toList()));
        this.rebuildIndex();
    }

    /** 扩展槽位后保持编号稳定，撤销插入时留下的空槽可供下一次插入复用。 */
    protected void appendSlot() {
        NonNullList<UnlimitedItemStack> expanded = constructStackList(this.stacks);
        expanded.add(UnlimitedItemStack.EMPTY);
        super.setStacks(expanded);
        this.updateIndex(expanded.size() - 1, UnlimitedItemStack.EMPTY);
    }

    @Override
    public void serialize(ValueOutput output) {
        if (this.limits.mode() == StorageCapacity.Mode.FIXED_SLOTS) {
            super.serialize(output);
            return;
        }
        output.store(STACKS_KEY, STACKS_CODEC, this.copyToList());
        output.putInt(SPACE_SIZE_KEY, this.limits.spaceSize());
        if (this.limits.mode() == StorageCapacity.Mode.PER_TYPE) {
            output.putInt(TYPE_LIMIT_KEY, this.limits.typeLimit());
        }
    }

    @Override
    public void deserialize(ValueInput input) {
        if (this.limits.mode() == StorageCapacity.Mode.FIXED_SLOTS) {
            super.deserialize(input);
            this.rebuildIndex();
            return;
        }
        // 按调用方的存储模式恢复容量，再合并物品，避免扩容后的存量被初始容量截断。
        int space = input.getIntOr(SPACE_SIZE_KEY, this.limits.spaceSize());
        if (this.limits.mode() == StorageCapacity.Mode.PER_TYPE) {
            int types = input.getIntOr(TYPE_LIMIT_KEY, this.limits.typeLimit());
            this.limits = StorageCapacity.perType(Math.max(this.getTypeLimit(), types), Math.max(this.getSpaceSize(), space));
        } else {
            this.limits = StorageCapacity.shared(space);
        }
        input.read(STACKS_KEY, STACKS_CODEC).ifPresent(values -> this.restore(this.limits, values));
    }

    public int getTypeLimit() {
        return this.limits.typeLimit();
    }

    public int getSpaceSize() {
        return this.limits.spaceSize();
    }

    public int getSpace() {
        return this.indexedSpace();
    }

    public double getFullness() {
        if (this.limits.mode() == StorageCapacity.Mode.SHARED) {
            return this.getSpaceSize() == 0 ? 0 : (double) this.getSpace() / this.getSpaceSize();
        }
        int typeLimit = this.getTypeLimit();
        if (typeLimit == 0 || typeLimit == Integer.MAX_VALUE) {
            return 0;
        }
        return Math.min(1, (double) this.getTypeCount() / typeLimit);
    }

    protected static NonNullList<UnlimitedItemStack> constructStackList(List<UnlimitedItemStack> from) {
        NonNullList<UnlimitedItemStack> result = NonNullList.createWithCapacity(from.size());
        result.addAll(from);
        return result;
    }

    protected static NonNullList<UnlimitedItemStack> trim(List<UnlimitedItemStack> from) {
        NonNullList<UnlimitedItemStack> result = NonNullList.createWithCapacity(from.size());
        for (UnlimitedItemStack stack : from) {
            if (!stack.isEmpty()) {
                result.add(stack);
            }
        }
        return result;
    }
}
