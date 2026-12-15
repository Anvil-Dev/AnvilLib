package dev.anvilcraft.lib.v2.recipe.cache.item;

import com.google.common.collect.ImmutableSet;
import dev.anvilcraft.lib.v2.recipe.cache.ItemCache;
import dev.anvilcraft.lib.v2.recipe.cache.item.operation.InputOutputOperation;
import dev.anvilcraft.lib.v2.recipe.cache.item.operation.SpawnOperation;
import dev.anvilcraft.lib.v2.recipe.util.Range;
import dev.anvilcraft.lib.v2.util.predicate.ItemIngredientPredicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 缓存输入输出实现类，实现了缓存输入和输出接口
 */
public class ICacheInputOutputImpl implements ICacheInput, ICacheOutput {
    /**
     * 物品缓存
     */
    private final ItemCache cache;

    /**
     * 元素集合
     */
    private final ImmutableSet<ICacheElement> elements;
    private final Predicate<ICacheElement> sourceFilter;
    private int previousMatchCount;
    private @Nullable Operations operations;

    private Operations operations() {
        if (this.operations == null) {
            this.operations = new Operations();
        }
        return this.operations;
    }

    // 同一输入可能被多个原料共享。接受批次按预留顺序读取，回滚则按相反顺序撤销。
    private record Reservation(Set<ICacheElement> elements, List<ItemConsumption> receipt) {
    }

    private static final class Operations {
        private final Deque<Reservation> consumed = new ArrayDeque<>(1);
        private final Deque<Reservation> shrinks = new ArrayDeque<>(1);
        private final Deque<InputOutputOperation> grows = new ArrayDeque<>(1);
        private final Deque<SpawnOperation> spawns = new ArrayDeque<>(1);
    }

    /**
     * 位置
     */
    private final Vec3 pos;

    /**
     * 键
     */
    private final Object key;

    /**
     * 范围
     */
    private final Range range;

    /**
     * 构造一个新的缓存输入输出实现
     *
     * @param key      键
     * @param cache    物品缓存
     * @param pos      位置
     * @param range    范围
     * @param elements 元素集合
     */
    public ICacheInputOutputImpl(Object key, ItemCache cache, Vec3 pos, Range range, Collection<ICacheElement> elements) {
        this(key, cache, pos, range, elements, element -> true);
    }

    public ICacheInputOutputImpl(
        Object key,
        ItemCache cache,
        Vec3 pos,
        Range range,
        Collection<ICacheElement> elements,
        Predicate<ICacheElement> sourceFilter
    ) {
        this.key = key;
        this.cache = cache;
        this.pos = pos;
        this.range = range;
        this.elements = ImmutableSet.copyOf(elements);
        this.sourceFilter = sourceFilter;
    }

    /**
     * 减少指定数量的物品
     *
     * @param count 数量
     * @return 剩余数量
     */
    @Override
    public int shrink(int count) {
        this.cache.ensureOpen();
        if (count < 0) {
            throw new IllegalArgumentException("Cannot consume a negative item count");
        }
        Set<ICacheElement> elements = new LinkedHashSet<>();
        List<ItemConsumption> consumed = new ArrayList<>();
        for (ICacheElement element : this.elements) {
            if (count == 0) {
                break;
            }
            if (!this.cache.isAvailable(element) || !this.sourceFilter.test(element)) {
                continue;
            }
            ItemConsumption consumption = element.consume(count);
            count -= consumption.count();
            consumed.add(consumption);
            elements.add(element);
            if (count <= 0) {
                break;
            }
        }
        Reservation reservation = new Reservation(elements, consumed);
        Operations history = this.operations();
        history.shrinks.push(reservation);
        history.consumed.addLast(reservation);
        return count;
    }

    /**
     * 回滚减少操作
     *
     * @return 回滚的数量
     */
    @Override
    public int rollbackShrink() {
        Operations history = this.operations();
        Reservation reservation = history.shrinks.pop();
        int count = 0;
        for (ICacheElement element : reservation.elements()) {
            count += element.rollbackShrink();
        }
        if (history.consumed.peekLast() == reservation) {
            history.consumed.removeLast();
        }
        return count;
    }

    /**
     * 增加指定物品堆
     *
     * @param stack 物品堆
     * @param spawn 是否生成
     * @return 剩余的物品堆
     */
    @Override
    public ItemStack grow(ItemStack stack, boolean spawn) {
        this.cache.ensureOpen();
        Set<ICacheElement> elements = new LinkedHashSet<>();
        for (ICacheElement element : this.elements) {
            if (!this.cache.isAvailable(element)) {
                continue;
            }
            int previousCount = stack.getCount();
            ItemStack remaining = element.grow(stack, false);
            if (remaining.getCount() < previousCount) {
                elements.add(element);
            }
            stack = remaining;
            if (stack.isEmpty()) {
                break;
            }
        }
        this.operations().grows.push(new InputOutputOperation(elements));
        if (spawn) {
            this.operations().spawns.push(new SpawnOperation(stack.copy(), stack.getCount(), this.pos));
            return ItemStack.EMPTY;
        } else {
            this.operations().spawns.push(new SpawnOperation(ItemStack.EMPTY, 0, this.pos));
            return stack;
        }
    }

    /**
     * 回滚增加操作
     *
     * @return 回滚的物品堆
     */
    @Override
    public ItemStack rollbackGrow() {
        InputOutputOperation operation = this.operations().grows.pop();
        ItemStack stack = ItemStack.EMPTY;
        for (ICacheElement element : operation.elements()) {
            ItemStack stack1 = element.rollbackGrow();
            if (stack.isEmpty()) {
                stack = stack1;
            } else {
                stack.grow(stack1.getCount());
            }
        }
        SpawnOperation spawnOperation = this.operations().spawns.pop();
        if (stack.isEmpty()) {
            stack = spawnOperation.stack().copyWithCount(spawnOperation.count());
        } else {
            stack.grow(spawnOperation.count());
        }
        return stack;
    }

    /**
     * 清空操作栈
     */
    @Override
    public void clearStack() {
        if (this.operations != null) {
            this.operations.grows.clear();
            this.operations.shrinks.clear();
        }
    }

    /**
     * 同步更改
     */
    @Override
    public void sync() {
        this.prepareSync();
        this.elements.forEach(ICacheElement::sync);
    }

    /** 结算当前查询的预留与掉落记录。共享槽位已加入同步队列时，调用方可省略收集集合。 */
    public void prepareSync(@Nullable Collection<ICacheElement> elements) {
        this.prepareSync();
        if (elements != null) {
            elements.addAll(this.elements);
        }
    }

    private void prepareSync() {
        if (this.operations == null) {
            return;
        }
        this.clearStack();
        this.cache.pushSpawnList(this.operations.spawns);
        this.operations.spawns.clear();
        this.operations.consumed.clear();
    }

    /**
     * 获取物品数量
     *
     * @return 物品数量
     */
    @Override
    public int getCount() {
        long count = 0;
        for (ICacheElement element : this.elements) {
            if (this.cache.isAvailable(element) && this.sourceFilter.test(element)) {
                count += element.getCount();
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, count);
    }

    /**
     * 判断是否等于指定键和范围
     *
     * @param key   键
     * @param range 范围
     * @return 是否相等
     */
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public boolean equals(@Nullable Object key, Range range) {
        if (key == null) return false;
        if (key.getClass() != this.key.getClass()) return false;
        if (!this.range.equals(range)) return false;
        if (key instanceof ItemStack stack && this.key instanceof ItemStack stack1) {
            return ItemStack.isSameItemSameComponents(stack, stack1);
        }
        return this.key.equals(key);
    }

    @Override
    public void apply(Consumer<ItemStack> consumer) {
        this.elements.stream().filter(this.cache::isAvailable).filter(this.sourceFilter).forEach(element -> element.apply(consumer));
    }

    @Override
    public List<ItemStack> getConsumedItems() {
        @Nullable Reservation reservation = this.operations == null ? null : this.operations.consumed.peekFirst();
        if (reservation == null) {
            return List.of();
        }
        return reservation.receipt().stream().filter(item -> item.count() > 0).map(ItemConsumption::stack).toList();
    }

    @Override
    public boolean supportsConsumptionReceipts() {
        return true;
    }

    @Override
    public void clearConsumedItems() {
        if (this.operations != null) {
            this.operations.consumed.pollFirst();
        }
    }

    @Override
    public void restoreConsumedItems() {
        @Nullable Reservation reservation = this.operations == null ? null : this.operations.consumed.peekFirst();
        if (reservation == null) {
            throw new IllegalStateException("There is no item reservation to restore");
        }
        reservation.receipt().forEach(ItemConsumption::restore);
    }

    @Override
    public Optional<Map<ICacheElement, Integer>> availableElements() {
        return Optional.of(this.collectElements(this.sourceFilter));
    }

    /** 默认物品原料按原查询的来源估算容量，避免重新查询时混入扩大范围后发现的槽位。 */
    @ApiStatus.Internal
    public Map<ICacheElement, Integer> potentialElements(ItemIngredientPredicate item) {
        return this.collectElements(element -> {
            // 这里只检查类型和精确组件。部分匹配中的自定义谓词可能依赖扣料后的数量。
            ItemStack stack = element instanceof AbstractCacheElement cached ? cached.simulate : element.getStack();
            return !stack.isEmpty() && (item.items().isEmpty() || stack.is(item.items().get()))
                && item.components().exact().test(stack);
        });
    }

    private Map<ICacheElement, Integer> collectElements(Predicate<ICacheElement> filter) {
        @Nullable Map<ICacheElement, Integer> available = null;
        for (ICacheElement element : this.elements) {
            if (this.cache.isAvailable(element) && filter.test(element)) {
                if (available == null) {
                    // 预留和回滚会改变可用槽位，只复用上次的命中数来估计容量。
                    available = new IdentityHashMap<>(this.previousMatchCount);
                }
                available.put(element, element.getCount());
            }
        }
        this.previousMatchCount = available == null ? 0 : available.size();
        return available == null ? Map.of() : Collections.unmodifiableMap(available);
    }
}
