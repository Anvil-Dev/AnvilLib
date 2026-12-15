package dev.anvilcraft.lib.v2.recipe.util;

import dev.anvilcraft.lib.v2.recipe.cache.ItemCache;
import dev.anvilcraft.lib.v2.recipe.cache.item.ICacheElement;
import dev.anvilcraft.lib.v2.recipe.cache.item.ICacheInputOutputImpl;
import dev.anvilcraft.lib.v2.recipe.cache.item.ItemEntityCacheElement;
import dev.anvilcraft.lib.v2.recipe.data.advancement.predicate.item.AndPredicate;
import dev.anvilcraft.lib.v2.recipe.data.advancement.predicate.item.NotPredicate;
import dev.anvilcraft.lib.v2.recipe.data.advancement.predicate.item.OrPredicate;
import dev.anvilcraft.lib.v2.recipe.predicate.IRecipePredicate;
import dev.anvilcraft.lib.v2.recipe.predicate.item.HasItemIngredient;
import dev.anvilcraft.lib.v2.util.predicate.ItemIngredientPredicate;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.predicates.AnyValue;
import net.minecraft.core.component.predicates.AttributeModifiersPredicate;
import net.minecraft.core.component.predicates.BundlePredicate;
import net.minecraft.core.component.predicates.ContainerPredicate;
import net.minecraft.core.component.predicates.CustomDataPredicate;
import net.minecraft.core.component.predicates.DamagePredicate;
import net.minecraft.core.component.predicates.DataComponentPredicate;
import net.minecraft.core.component.predicates.EnchantmentsPredicate;
import net.minecraft.core.component.predicates.FireworkExplosionPredicate;
import net.minecraft.core.component.predicates.FireworksPredicate;
import net.minecraft.core.component.predicates.JukeboxPlayablePredicate;
import net.minecraft.core.component.predicates.PotionsPredicate;
import net.minecraft.core.component.predicates.TrimPredicate;
import net.minecraft.core.component.predicates.VillagerTypePredicate;
import net.minecraft.core.component.predicates.WritableBookPredicate;
import net.minecraft.core.component.predicates.WrittenBookPredicate;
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
    // 仅将已知只读组件的原版实现视为静态。自定义部分匹配可从 DataComponentGetter 读取堆叠数量。
    private static final Set<Class<? extends DataComponentPredicate>> STATIC_COMPONENT_PREDICATES = Set.of(
        AnyValue.class, AttributeModifiersPredicate.class, BundlePredicate.class, ContainerPredicate.class,
        CustomDataPredicate.class, DamagePredicate.class, EnchantmentsPredicate.Enchantments.class,
        EnchantmentsPredicate.StoredEnchantments.class, FireworkExplosionPredicate.class,
        FireworksPredicate.class, JukeboxPlayablePredicate.class, PotionsPredicate.class,
        TrimPredicate.class, VillagerTypePredicate.class, WritableBookPredicate.class, WrittenBookPredicate.class
    );

    /**
     * 检查冲突谓词是否存在可行的匹配顺序
     *
     * @param predicates 谓词列表
     * @param ctx        配方上下文
     * @return 存在可行顺序时返回 true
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
            boolean countSensitive = defaultCache ? mayDependOnCount(item) : !item.components().partial().isEmpty();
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
            for (Map.Entry<ICacheElement, Integer> entry : slots.entrySet()) {
                ICacheElement slot = entry.getKey();
                int available = entry.getValue();
                if (available <= 0) {
                    continue;
                }
                if (countSensitive) {
                    ItemStack stack = slot.getStack();
                    if (!item.testIgnoreCount(stack)) {
                        if (available <= 1 || !matchesStaticConditions(item, stack)) {
                            continue;
                        }
                        boolean sharedEarlier = capacities.containsKey(slot);
                        int last = sharedEarlier ? index : lastConsumer(predicates, index, stack, slot, ctx.getPos());
                        if (last < 0) {
                            continue;
                        }
                        // 至少需要其他原料先扣一件，扣料后该槽位最多剩余 available - 1 件供当前原料使用。
                        available--;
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
        for (var condition : item.components().partial().values()) {
            if (mayDependOnCount(condition)) {
                return true;
            }
        }
        return false;
    }

    private static boolean mayDependOnCount(DataComponentPredicate condition) {
        if (STATIC_COMPONENT_PREDICATES.contains(condition.getClass())) {
            return false;
        }
        if (condition instanceof AndPredicate and) {
            for (var entry : and.subPredicates()) {
                if (mayDependOnCount(entry.getValue())) {
                    return true;
                }
            }
            return false;
        }
        if (condition instanceof OrPredicate or) {
            for (var entry : or.subPredicates()) {
                if (mayDependOnCount(entry.getValue())) {
                    return true;
                }
            }
            return false;
        }
        if (condition instanceof NotPredicate not) {
            return mayDependOnCount(not.subPredicate());
        }
        return true;
    }

    private static boolean matchesStaticConditions(ItemIngredientPredicate item, ItemStack stack) {
        for (var condition : item.components().partial().values()) {
            if (!matchesStatic(condition, stack)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesStatic(DataComponentPredicate condition, ItemStack stack) {
        if (!mayDependOnCount(condition)) {
            return condition.matches(stack);
        }
        if (condition instanceof AndPredicate and) {
            for (var entry : and.subPredicates()) {
                if (!matchesStatic(entry.getValue(), stack)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean accepts(ItemIngredientPredicate item, ItemStack stack) {
        return (item.items().isEmpty() || stack.is(item.items().get()))
            && item.components().exact().test(stack);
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