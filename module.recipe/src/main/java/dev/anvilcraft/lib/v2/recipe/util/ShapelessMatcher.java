package dev.anvilcraft.lib.v2.recipe.util;

import dev.anvilcraft.lib.v2.recipe.cache.ItemCache;
import dev.anvilcraft.lib.v2.recipe.cache.item.ICacheElement;
import dev.anvilcraft.lib.v2.recipe.cache.item.ICacheInputOutputImpl;
import dev.anvilcraft.lib.v2.recipe.predicate.IRecipePredicate;
import dev.anvilcraft.lib.v2.recipe.predicate.item.HasItemIngredient;
import net.minecraft.advancements.critereon.ItemDamagePredicate;
import net.minecraft.advancements.critereon.ItemSubPredicates;
import net.minecraft.core.HolderSet;
import net.minecraft.world.item.Item;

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
            return ItemMatchPlan.LINEAR;
        }
        Map<ICacheElement, Integer> capacities = new IdentityHashMap<>();
        Map<Set<ICacheElement>, Long> demands = new HashMap<>();
        long totalDemand = 0;
        boolean dynamic = false;
        for (IRecipePredicate<?> predicate : predicates) {
            HasItemIngredient ingredient = (HasItemIngredient) predicate;
            // 范围重叠时按首次发现的顺序扣料，即使子谓词需要推迟判断，也要按配方顺序建立查询。
            var input = ingredient.getItem(ctx);
            var item = ingredient.getItem();
            Map<ICacheElement, Integer> slots;
            if (item.subPredicates().isEmpty()) {
                var available = input.availableElements();
                if (available.isEmpty()) {
                    return ItemMatchPlan.BACKTRACK;
                }
                slots = available.orElseThrow();
            } else {
                // 扣料只能减少同类物品的数量，但可能让子谓词成立。这里只计算上限，回溯时再判断完整条件。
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
            for (Map.Entry<ICacheElement, Integer> entry : slots.entrySet()) {
                if (entry.getValue() <= 0) {
                    continue;
                }
                candidates.add(entry.getKey());
                capacities.put(entry.getKey(), entry.getValue());
                capacity += entry.getValue();
            }
            int count = item.count();
            if (count > capacity) {
                return ItemMatchPlan.IMPOSSIBLE;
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

    private static boolean distinctSingleItems(List<IRecipePredicate<?>> predicates) {
        Set<Item> seen = Collections.newSetFromMap(new IdentityHashMap<>(predicates.size()));
        for (var predicate : predicates) {
            var ingredient = ((HasItemIngredient) predicate).getItem();
            if (!(ingredient.items().orElse(null) instanceof HolderSet.Direct<Item> types)
                || types.size() != 1 || !types.get(0).isBound() || !seen.add(types.get(0).value())) {
                return false;
            }
            // 其他原料只会扣除不同物品，无法改变这件工具的耐久。自定义子谓词仍需回溯。
            var conditions = ingredient.subPredicates();
            if (!conditions.isEmpty()
                && (conditions.size() != 1 || !(conditions.get(ItemSubPredicates.DAMAGE) instanceof ItemDamagePredicate))) {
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