package dev.anvilcraft.lib.v2.recipe.util;

import dev.anvilcraft.lib.v2.recipe.cache.ItemCache;
import dev.anvilcraft.lib.v2.recipe.cache.item.ICacheElement;
import dev.anvilcraft.lib.v2.recipe.cache.item.ICacheInputOutputImpl;
import dev.anvilcraft.lib.v2.recipe.cache.item.ItemEntityCacheElement;
import dev.anvilcraft.lib.v2.recipe.predicate.IRecipePredicate;
import dev.anvilcraft.lib.v2.recipe.predicate.item.HasItemIngredient;
import dev.anvilcraft.lib.v2.util.predicate.ItemIngredientPredicate;
import net.minecraft.advancements.critereon.ItemAttributeModifiersPredicate;
import net.minecraft.advancements.critereon.ItemBundlePredicate;
import net.minecraft.advancements.critereon.ItemContainerPredicate;
import net.minecraft.advancements.critereon.ItemCustomDataPredicate;
import net.minecraft.advancements.critereon.ItemDamagePredicate;
import net.minecraft.advancements.critereon.ItemEnchantmentsPredicate;
import net.minecraft.advancements.critereon.ItemFireworkExplosionPredicate;
import net.minecraft.advancements.critereon.ItemFireworksPredicate;
import net.minecraft.advancements.critereon.ItemJukeboxPlayablePredicate;
import net.minecraft.advancements.critereon.ItemPotionsPredicate;
import net.minecraft.advancements.critereon.ItemSubPredicate;
import net.minecraft.advancements.critereon.ItemTrimPredicate;
import net.minecraft.advancements.critereon.ItemWritableBookPredicate;
import net.minecraft.advancements.critereon.ItemWrittenBookPredicate;
import net.minecraft.core.HolderSet;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 无序匹配器
 * <p>
 * 用于处理无序配方谓词的匹配逻辑，支持不兼容和兼容的匹配方式
 * </p>
 */
public class ShapelessMatcher {
    // 只认直接读取组件的实现。自定义子谓词即使使用相同的注册类型，也可能读取堆叠数量。
    private static final Set<Class<? extends ItemSubPredicate>> COMPONENT_ONLY = Set.of(
        ItemBundlePredicate.class, ItemContainerPredicate.class, ItemCustomDataPredicate.class,
        ItemEnchantmentsPredicate.StoredEnchantments.class, ItemFireworkExplosionPredicate.class,
        ItemFireworksPredicate.class, ItemJukeboxPlayablePredicate.class, ItemPotionsPredicate.class,
        ItemTrimPredicate.class, ItemWritableBookPredicate.class, ItemWrittenBookPredicate.class
    );

    // NeoForge 的物品实现和事件可以根据当前堆叠数量修改这三类查询的返回值。
    private static final Set<Class<? extends ItemSubPredicate>> STACK_HOOKS = Set.of(
        ItemDamagePredicate.class, ItemEnchantmentsPredicate.Enchantments.class, ItemAttributeModifiersPredicate.class
    );

    /**
     * 检查谓词列表是否不兼容（即是否存在一种排列使得所有谓词都能匹配）
     *
     * @param predicates 谓词列表
     * @param ctx        配方上下文
     * @return 是否不兼容
     */
    public static boolean incompatible(List<IRecipePredicate<?>> predicates, InWorldRecipeContext ctx) {
        // 单个条件无需检查槽位竞争，也没有可供回溯的其他排列。
        if (predicates.size() <= 1) {
            return ShapelessMatcher.compatible(predicates, ctx);
        }
        ItemMatchPlan plan = ShapelessMatcher.checkItemCapacity(predicates, ctx);
        if (plan == ItemMatchPlan.IMPOSSIBLE) {
            return false;
        }
        if (plan == ItemMatchPlan.PRECHECKED) {
            for (var predicate : predicates) {
                ctx.push(predicate);
            }
            return true;
        }
        if (plan == ItemMatchPlan.LINEAR) {
            return ShapelessMatcher.compatible(predicates, ctx);
        }
        return ShapelessMatcher.backtrack(predicates, ctx, new boolean[predicates.size()], predicates.size());
    }

    private static boolean backtrack(
        List<IRecipePredicate<?>> predicates, InWorldRecipeContext ctx, boolean[] used, int remaining
    ) {
        for (int i = 0; i < predicates.size(); i++) {
            if (used[i]) {
                continue;
            }
            IRecipePredicate<?> predicate = predicates.get(i);
            if (!predicate.test(ctx)) {
                continue;
            }
            ctx.push(predicate);
            used[i] = true;
            if (remaining == 1 || ShapelessMatcher.backtrack(predicates, ctx, used, remaining - 1)) {
                return true;
            }
            used[i] = false;
            ctx.pop(predicate);
        }
        return false;
    }

    private enum ItemMatchPlan {
        IMPOSSIBLE,
        PRECHECKED,
        LINEAR,
        BACKTRACK
    }

    private static ItemMatchPlan checkItemCapacity(List<IRecipePredicate<?>> predicates, InWorldRecipeContext ctx) {
        for (IRecipePredicate<?> predicate : predicates) {
            if (predicate.getClass() != HasItemIngredient.class) {
                return ItemMatchPlan.BACKTRACK;
            }
        }
        // 默认缓存的每个物理槽只存一种物品。自定义缓存可能让不同原料共享同一来源。
        boolean defaultCache = ctx.computeIfAbsent(ItemCache.ITEM_CACHE).getClass() == ItemCache.class;
        if (defaultCache && distinctSingleItems(predicates)) {
            for (var predicate : predicates) {
                if (!predicate.test(ctx)) {
                    return ItemMatchPlan.IMPOSSIBLE;
                }
            }
            // 不同物品不能占用同一槽位，后面的条件不会因前面的预留而失效。
            return ItemMatchPlan.PRECHECKED;
        }
        Map<ICacheElement, Integer> capacities = new IdentityHashMap<>();
        Map<Set<ICacheElement>, Long> demands = new HashMap<>();
        long totalDemand = 0;
        boolean dynamic = false;
        List<PendingIngredient> pending = List.of();
        for (int index = 0; index < predicates.size(); index++) {
            HasItemIngredient ingredient = (HasItemIngredient) predicates.get(index);
            // 范围重叠时按首次发现的顺序扣料，即使子谓词需要推迟判断，也要按配方顺序建立查询。
            var input = ingredient.getItem(ctx);
            var item = ingredient.getItem();
            Map<ICacheElement, Integer> slots;
            boolean countSensitive = defaultCache ? mayDependOnCount(item) : !item.subPredicates().isEmpty();
            if (!countSensitive) {
                var available = input.availableElements();
                if (available.isEmpty()) {
                    return ItemMatchPlan.BACKTRACK;
                }
                slots = available.orElseThrow();
            } else {
                dynamic = true;
                if (!defaultCache || !(input instanceof ICacheInputOutputImpl cached)) {
                    continue;
                }
                slots = cached.potentialElements(item);
            }
            if (slots.isEmpty()) {
                return ItemMatchPlan.IMPOSSIBLE;
            }
            Set<ICacheElement> candidates = Collections.newSetFromMap(new IdentityHashMap<>(slots.size()));
            long capacity = 0;
            @Nullable PendingIngredient uncertain = null;
            int lookups = ctx.identityLookups();
            for (Map.Entry<ICacheElement, Integer> entry : slots.entrySet()) {
                ICacheElement slot = entry.getKey();
                int available = entry.getValue();
                if (available <= 0) {
                    continue;
                }
                if (countSensitive) {
                    ItemStack stack = slot.getStack();
                    if (!item.testIgnoreCount(stack)) {
                        if (available <= 1) {
                            continue;
                        }
                        boolean sharedEarlier = capacities.containsKey(slot);
                        int last = sharedEarlier ? index : lastConsumer(predicates, index, stack, slot, ctx.getPos());
                        if (last < 0) {
                            continue;
                        }
                        available = afterShrink(predicates, index, stack);
                        if (available == 0) {
                            continue;
                        }
                        if (!sharedEarlier) {
                            if (uncertain == null) {
                                uncertain = new PendingIngredient();
                            }
                            uncertain.add(slot, available, last);
                        }
                    }
                }
                candidates.add(slot);
                // 使子谓词成立的那一件仍可供其他原料使用，物理库存不能跟着当前项的上限一起减少。
                capacities.put(slot, entry.getValue());
                capacity += available;
            }
            // 子谓词查询了其他原料时，其结果还取决于那些槽位的预留顺序。
            if (countSensitive && ctx.identityLookups() != lookups) {
                return ItemMatchPlan.BACKTRACK;
            }
            int count = item.count();
            if (count > capacity) {
                return ItemMatchPlan.IMPOSSIBLE;
            }
            // 在最后一项可能的扣料条件查完时立即排除独立的失败项，避免后续查询改变其他配方的来源顺序。
            for (int i = pending.size() - 1; i >= 0; i--) {
                PendingIngredient previous = pending.get(i);
                if (previous.confirmCapacity(candidates)) {
                    pending.remove(i);
                } else if (previous.last == index) {
                    return ItemMatchPlan.IMPOSSIBLE;
                }
            }
            if (uncertain != null && uncertain.needsSharing(capacity - count)) {
                if (pending.isEmpty()) {
                    pending = new ArrayList<>();
                }
                pending.add(uncertain);
            }
            demands.merge(candidates, (long) count, Long::sum);
            totalDemand += count;
        }
        long totalCapacity = 0;
        for (int capacity : capacities.values()) {
            totalCapacity += capacity;
        }
        if (totalDemand > totalCapacity) {
            return ItemMatchPlan.IMPOSSIBLE;
        }
        Set<ICacheElement> assigned = Collections.newSetFromMap(new IdentityHashMap<>(capacities.size()));
        Set<ICacheElement> shared = Collections.newSetFromMap(new IdentityHashMap<>(1));
        for (Map.Entry<Set<ICacheElement>, Long> group : demands.entrySet()) {
            long capacity = 0;
            for (ICacheElement element : group.getKey()) {
                capacity += capacities.get(element);
                if (!assigned.add(element)) {
                    shared.add(element);
                }
            }
            if (group.getValue() > capacity) {
                return ItemMatchPlan.IMPOSSIBLE;
            }
        }
        if (shared.isEmpty()) {
            return dynamic ? ItemMatchPlan.BACKTRACK : ItemMatchPlan.LINEAR;
        }

        // 专用槽中多出的原料无法满足其他组的需求。扣除这些余量可以在排列回溯前排除缺料配方。
        for (var group : demands.entrySet()) {
            long exclusive = 0;
            for (ICacheElement element : group.getKey()) {
                if (!shared.contains(element)) {
                    exclusive += capacities.get(element);
                }
            }
            totalCapacity -= Math.max(0, exclusive - group.getValue());
        }
        return totalDemand > totalCapacity ? ItemMatchPlan.IMPOSSIBLE : ItemMatchPlan.BACKTRACK;
    }

    private static boolean mayDependOnCount(ItemIngredientPredicate item) {
        for (var condition : item.subPredicates().values()) {
            if (!COMPONENT_ONLY.contains(condition.getClass())) {
                return true;
            }
        }
        return false;
    }

    private static int afterShrink(List<IRecipePredicate<?>> predicates, int index, ItemStack stack) {
        var item = ((HasItemIngredient) predicates.get(index)).getItem();
        int count = stack.getCount();
        boolean hasHook = false;
        for (var condition : item.subPredicates().values()) {
            if (COMPONENT_ONLY.contains(condition.getClass())) {
                if (!condition.matches(stack)) {
                    return 0;
                }
            } else if (STACK_HOOKS.contains(condition.getClass())) {
                hasHook = true;
            }
        }
        // 至少需要其他原料先扣一件。未知条件只估算上限，不对假设数量执行自定义回调。
        if (!hasHook || count > Item.ABSOLUTE_MAX_STACK_SIZE) {
            return count - 1;
        }
        int minimum = count;
        for (int other = 0; other < predicates.size() && minimum > 1; other++) {
            var candidate = ((HasItemIngredient) predicates.get(other)).getItem();
            if (other != index && accepts(candidate, stack)) {
                minimum = Math.max(1, minimum - candidate.count());
            }
        }
        // 仅在槽位副本上检查其他原料扣料后可能剩余的数量。
        for (int remaining = count - 1; remaining >= minimum; remaining--) {
            stack.setCount(remaining);
            if (matchesHooks(item, stack)) {
                return remaining;
            }
        }
        return 0;
    }

    private static boolean matchesHooks(ItemIngredientPredicate item, ItemStack stack) {
        for (var condition : item.subPredicates().values()) {
            if (STACK_HOOKS.contains(condition.getClass()) && !condition.matches(stack)) {
                return false;
            }
        }
        return true;
    }

    private static boolean accepts(ItemIngredientPredicate item, ItemStack stack) {
        return (item.items().isEmpty() || stack.is(item.items().get())) && item.components().test(stack);
    }

    // 只记录当前不满足条件、且尚未确认与其他原料共享的槽位。
    private static final class PendingIngredient {
        private final Map<ICacheElement, Integer> slots = new IdentityHashMap<>(1);
        private long missing;
        private int last;

        private void add(ICacheElement slot, int count, int index) {
            this.slots.put(slot, count);
            this.missing += count;
            this.last = Math.max(this.last, index);
        }

        private boolean needsSharing(long surplus) {
            // 超过需求的部分可以全部来自不满足条件的槽位，只需确认剩余缺口。
            this.missing -= surplus;
            return this.missing > 0;
        }

        private boolean confirmCapacity(Set<ICacheElement> candidates) {
            for (var slot : candidates) {
                // 同一个槽位可能被后续多项原料命中，首次确认后移除，避免重复计入容量。
                @Nullable Integer count = this.slots.remove(slot);
                if (count != null) {
                    this.missing -= count;
                    if (this.missing <= 0) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static int lastConsumer(
        List<IRecipePredicate<?>> predicates, int index, ItemStack stack, ICacheElement slot, Vec3 pos
    ) {
        for (int other = predicates.size() - 1; other > index; other--) {
            var ingredient = (HasItemIngredient) predicates.get(other);
            if (!accepts(ingredient.getItem(), stack)) {
                continue;
            }
            // 掉落物只有一个位置，容器的其他入口可能要等后面的查询才能发现。
            if (!(slot instanceof ItemEntityCacheElement)
                || Range.of(pos.add(ingredient.getOffset()), ingredient.getRange()).cross(slot.getPos(), slot.getRange())) {
                return other;
            }
        }
        return -1;
    }

    private static boolean distinctSingleItems(List<IRecipePredicate<?>> predicates) {
        Set<Item> seen = Collections.newSetFromMap(new IdentityHashMap<>(predicates.size()));
        for (var predicate : predicates) {
            var ingredient = ((HasItemIngredient) predicate).getItem();
            if (mayDependOnCount(ingredient) || !(ingredient.items().orElse(null) instanceof HolderSet.Direct<Item> types)
                || types.size() != 1 || !types.get(0).isBound() || !seen.add(types.get(0).value())) {
                return false;
            }
        }
        return true;
    }

    /**
     * 检查谓词列表是否兼容（即所有谓词都能同时匹配）
     *
     * @param predicates 谓词列表
     * @param ctx        配方上下文
     * @return 是否兼容
     */
    public static boolean compatible(List<IRecipePredicate<?>> predicates, InWorldRecipeContext ctx) {
        if (predicates.isEmpty()) {
            return true;
        }
        if (predicates.size() == 1) {
            IRecipePredicate<?> predicate = predicates.getFirst();
            if (!predicate.test(ctx)) {
                return false;
            }
            ctx.push(predicate);
            return true;
        }
        for (IRecipePredicate<?> predicate : predicates) {
            if (!predicate.test(ctx)) {
                return false;
            }
            ctx.push(predicate);
        }
        return true;
    }
}