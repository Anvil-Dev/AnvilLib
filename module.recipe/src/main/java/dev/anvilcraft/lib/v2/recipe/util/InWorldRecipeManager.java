package dev.anvilcraft.lib.v2.recipe.util;

import com.google.common.collect.Iterables;
import com.google.common.collect.Multimap;
import com.google.common.collect.MapMaker;
import com.google.common.collect.Multimaps;
import dev.anvilcraft.lib.v2.recipe.AnvilLibRecipe;
import dev.anvilcraft.lib.v2.recipe.InWorldRecipe;
import dev.anvilcraft.lib.v2.recipe.cache.BlockCache;
import dev.anvilcraft.lib.v2.recipe.event.InWorldRecipeCommittedEvent;
import dev.anvilcraft.lib.v2.recipe.event.InWorldRecipeEvent;
import dev.anvilcraft.lib.v2.recipe.predicate.IRecipePredicate;
import dev.anvilcraft.lib.v2.recipe.predicate.block.HasBlockBase;
import dev.anvilcraft.lib.v2.recipe.trigger.IRecipeTrigger;
import dev.anvilcraft.lib.v2.util.predicate.BlockStatePredicate;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * 按触发器管理世界内配方。候选顺序和方块约束索引取自同一份快照，
 * 每次触发只记录当前上下文排除的配方，避免嵌套触发或异常影响下次匹配。
 */
public class InWorldRecipeManager {
    private static final Comparator<RecipeHolder<InWorldRecipe>> RECIPE_ORDER = Comparator
        .<RecipeHolder<InWorldRecipe>>comparingInt(holder -> holder.value().priority()).reversed()
        .thenComparing(RecipeHolder::id);

    private final Map<IRecipeTrigger, PrunePlan> plans = new HashMap<>();

    // 同一实例可直接写入其他触发器，只有注册所在的触发器能使用其方块约束。
    private final Map<IRecipeTrigger, Set<RecipeHolder<InWorldRecipe>>> registered = new HashMap<>();

    /** 附属模组可直接修改候选集合及其视图，改动后下一次查询会按新顺序重建索引。 */
    public final Multimap<IRecipeTrigger, RecipeHolder<InWorldRecipe>> recipeHolders = Multimaps.newSortedSetMultimap(
        new HashMap<>(), () -> new RecipeSet<>(new TreeSet<>(RECIPE_ORDER), this.plans::clear)
    );

    /** 注册成功的配方才参与方块剪枝，直接写入集合的配方始终执行完整匹配。 */
    public void register(RecipeHolder<InWorldRecipe> recipe) {
        IRecipeTrigger trigger = recipe.value().trigger();
        if (this.recipeHolders.put(trigger, recipe)) {
            // RecipeHolder 仅按 ID 判等。弱键按实例区分同名配方，并允许移除的实例被回收。
            this.registered.computeIfAbsent(trigger, ignored -> Collections.newSetFromMap(new MapMaker().weakKeys().makeMap()))
                .add(recipe);
        }
    }

    private PrunePlan plan(IRecipeTrigger trigger) {
        PrunePlan plan = this.plans.get(trigger);
        if (plan == null) {
            Collection<RecipeHolder<InWorldRecipe>> holders = this.recipeHolders.get(trigger);
            if (holders.isEmpty()) {
                return PrunePlan.EMPTY;
            }
            plan = new PrunePlan(List.copyOf(holders), this.registered.getOrDefault(trigger, Set.of()));
            this.plans.put(trigger, plan);
        }
        return plan;
    }

    /** 依次尝试仍可能满足方块条件的配方，首个成功配方按批次上限执行。 */
    public void trigger(IRecipeTrigger trigger, InWorldRecipeContext ctx) {
        if (ctx.getLevel().isClientSide()) {
            return;
        }
        PrunePlan plan = this.plan(trigger);
        if (plan.holders.isEmpty()) {
            return;
        }
        BitSet excluded = plan.resolve(ctx);
        for (int index = excluded.nextClearBit(0); index < plan.holders.size(); index = excluded.nextClearBit(index + 1)) {
            RecipeHolder<InWorldRecipe> holder = plan.holders.get(index);
            InWorldRecipe recipe = holder.value();
            boolean accept = false;
            for (int i = 0; i < AnvilLibRecipe.CONFIG.inWorldRecipeMaxEfficiency; i++) {
                if (i >= recipe.maxEfficiency()) {
                    break;
                }
                if (!recipe.matches(ctx, ctx.getLevel())) {
                    if (!accept) {
                        break;
                    }
                    return;
                }
                accept = true;
                recipe.assemble(ctx, ctx.getLevel().registryAccess());
                NeoForge.EVENT_BUS.post(new InWorldRecipeEvent(recipe.getType(), holder.id(), recipe, ctx));
                long batchId = ctx.getBatchId();
                ctx.afterCommit(() -> NeoForge.EVENT_BUS.post(new InWorldRecipeCommittedEvent(
                    recipe.getType(), holder.id(), recipe, ctx, batchId
                )));
            }
            if (accept) {
                break;
            }
        }
    }

    /**
     * 触发指定的配方触发器并执行匹配的配方
     *
     * @param trigger 配方触发器
     * @param ctx     配方上下文
     */
    public void trigger(Supplier<IRecipeTrigger> trigger, InWorldRecipeContext ctx) {
        this.trigger(trigger.get(), ctx);
    }

    private record NodeKey(Vec3 offset, BlockSetKey blocks) {
        private NodeKey {
            offset = new Vec3(
                offset.x == 0 ? 0 : offset.x,
                offset.y == 0 ? 0 : offset.y,
                offset.z == 0 ? 0 : offset.z
            );
        }
    }

    private record BlockSetKey(Object key) {
        private static BlockSetKey of(HolderSet<Block> blocks) {
            return blocks.unwrap().map(
                BlockSetKey::new,
                holders -> {
                    List<ResourceLocation> ids = new ArrayList<>(holders.size());
                    for (Holder<Block> holder : holders) {
                        if (holder.unwrapKey().isEmpty()) {
                            return new BlockSetKey(blocks);
                        }
                        ids.add(holder.unwrapKey().orElseThrow().location());
                    }
                    ids.sort(null);
                    return new BlockSetKey(List.copyOf(ids));
                }
            );
        }
    }

    private static final class PrunePlan {
        private static final PrunePlan EMPTY = new PrunePlan(List.of(), Set.of());

        private final List<RecipeHolder<InWorldRecipe>> holders;
        private final Map<Vec3, List<JudgeNode>> groups = new LinkedHashMap<>();

        private PrunePlan(List<RecipeHolder<InWorldRecipe>> holders, Set<RecipeHolder<InWorldRecipe>> registered) {
            this.holders = holders;
            Map<NodeKey, JudgeNode> nodes = new HashMap<>();
            for (int index = 0; index < holders.size(); index++) {
                RecipeHolder<InWorldRecipe> holder = holders.get(index);
                if (!registered.contains(holder)) {
                    continue;
                }
                InWorldRecipe recipe = holder.value();
                for (IRecipePredicate<?> predicate : Iterables.concat(recipe.nonConflicting(), recipe.conflicting())) {
                    if (!(predicate instanceof HasBlockBase<?> block)) {
                        continue;
                    }
                    HolderSet<Block> blocks = block.getPredicate().getBlocks();
                    // 与 BlockStatePredicate.cannotMatch 一致，空标签仍然是一项约束。
                    if (blocks instanceof HolderSet.Direct<?> && blocks.size() == 0) {
                        continue;
                    }
                    NodeKey key = new NodeKey(block.getOffset(), BlockSetKey.of(blocks));
                    JudgeNode node = nodes.computeIfAbsent(key, k -> {
                        JudgeNode created = new JudgeNode(block.getPredicate(), new IntArrayList());
                        this.groups.computeIfAbsent(k.offset(), ignored -> new ArrayList<>()).add(created);
                        return created;
                    });
                    node.add(index);
                }
            }
        }

        private BitSet resolve(InWorldRecipeContext ctx) {
            BitSet excluded = new BitSet(this.holders.size());
            if (this.groups.isEmpty()) {
                return excluded;
            }
            BlockCache cache = ctx.computeIfAbsent(BlockCache.BLOCK_CACHE);
            int first = 0;
            for (var group : this.groups.entrySet()) {
                BlockState state = cache.getBlockState(BlockPos.containing(ctx.getPos().add(group.getKey())));
                for (JudgeNode node : group.getValue()) {
                    if (node.judge.cannotMatch(state)) {
                        node.exclude(excluded);
                    }
                }
                first = excluded.nextClearBit(first);
                if (first >= this.holders.size()) {
                    break;
                }
            }
            return excluded;
        }
    }

    // 同一工作台的配方往往连续排列。记录左闭右开区间，整段排除时只需一次位图操作。
    private record JudgeNode(BlockStatePredicate judge, IntArrayList ranges) {
        private void add(int index) {
            int end = this.ranges.size() - 1;
            // 同一配方可在相同位置多次检查同一组方块，序号已经包含在最后一个区间中。
            if (end >= 0 && this.ranges.getInt(end) > index) {
                return;
            }
            if (end >= 0 && this.ranges.getInt(end) == index) {
                this.ranges.set(end, index + 1);
            } else {
                this.ranges.add(index);
                this.ranges.add(index + 1);
            }
        }

        private void exclude(BitSet excluded) {
            for (int i = 0; i < this.ranges.size(); i += 2) {
                excluded.set(this.ranges.getInt(i), this.ranges.getInt(i + 1));
            }
        }
    }
}
