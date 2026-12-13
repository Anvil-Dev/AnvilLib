package dev.anvilcraft.lib.v2.recipe.util;

import com.google.common.collect.Iterables;
import com.google.common.collect.Multimap;
import com.google.common.collect.MultimapBuilder;
import dev.anvilcraft.lib.v2.recipe.AnvilLibRecipe;
import dev.anvilcraft.lib.v2.recipe.InWorldRecipe;
import dev.anvilcraft.lib.v2.recipe.cache.BlockCache;
import dev.anvilcraft.lib.v2.recipe.event.InWorldRecipeCommittedEvent;
import dev.anvilcraft.lib.v2.recipe.event.InWorldRecipeEvent;
import dev.anvilcraft.lib.v2.recipe.predicate.IRecipePredicate;
import dev.anvilcraft.lib.v2.recipe.predicate.block.HasBlockBase;
import dev.anvilcraft.lib.v2.recipe.trigger.IRecipeTrigger;
import dev.anvilcraft.lib.v2.util.predicate.BlockStatePredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 世界内配方管理器类，用于管理和触发世界内配方
 * <p>
 * 该类负责注册配方和根据触发器执行相应的配方。
 * 注册时为每个触发器构建 {@link PrunePlan} 剪枝计划：
 * 相同位置偏移与方块集合限制的约束合并为共享判定节点，
 * 触发查找时每个节点至多判定一次实际方块状态，
 * 判定失败沿连线一票否决全部相连配方，全部失效时立即终止
 * </p>
 */
public class InWorldRecipeManager {
    /**
     * 配方排序器，与 {@link #recipeHolders} 候选集的排序保持一致，确保剪枝不改变执行顺序
     * <p>
     * 优先级相等时以配方 id 决胜：{@link IPrioritized#compareTo} 对同优先级的不同对象恒返回 1
     * （不满足比较器对称性），追加确定性的 id 决胜以保证集合行为与遍历顺序确定
     * </p>
     */
    private static final Comparator<RecipeHolder<InWorldRecipe>> RECIPE_ORDER = Comparator
        .comparing(RecipeHolder<InWorldRecipe>::value)
        .thenComparing(RecipeHolder::id);

    /**
     * 存储配方的映射表，键为配方触发器，值为配方集合
     */
    public final Multimap<IRecipeTrigger, RecipeHolder<InWorldRecipe>> recipeHolders = MultimapBuilder.hashKeys()
        .treeSetValues(RECIPE_ORDER)
        .build();

    /**
     * 各触发器对应的方块约束剪枝计划，随注册逐步构建
     */
    private final Map<IRecipeTrigger, PrunePlan> prunePlans = new HashMap<>();

    /**
     * 各触发器候选集的不可变快照，触发时直接遍历，免去 {@link Multimap} 包装视图迭代器逐次的校验开销
     * <p>
     * {@link #recipeHolders} 是公开字段，允许绕过 {@link #register} 直接写入，
     * 因此快照除随注册失效外，每次取用还要校验候选集数量（见 {@link #snapshot}）
     * </p>
     */
    private final Map<IRecipeTrigger, List<RecipeHolder<InWorldRecipe>>> holderSnapshots = new HashMap<>();

    /**
     * 构造一个新的世界内配方管理器，并注册一个默认配方
     */
    public InWorldRecipeManager() {
    }

    /**
     * 注册一个世界内配方，并将其方块约束并入对应触发器的剪枝计划
     * <p>
     * 直接写入 {@link #recipeHolders} 而绕过此方法的配方不会进入剪枝计划，
     * 查找时将被保守放行（不做剪枝），行为与未引入剪枝前一致
     * </p>
     *
     * @param recipe 要注册的配方
     */
    public void register(RecipeHolder<InWorldRecipe> recipe) {
        recipeHolders.put(recipe.value().trigger(), recipe);
        // 候选集已变化，立即作废快照，不等下一次取用时再靠数量校验发现
        this.holderSnapshots.remove(recipe.value().trigger());
        this.prunePlans.computeIfAbsent(recipe.value().trigger(), trigger -> new PrunePlan())
            .add(recipe, InWorldRecipeManager.extractBlockConstraints(recipe.value()));
    }

    /**
     * 从配方中提取方块剪枝约束
     * <p>
     * 仅提取限定了方块集合（blocks 非空）的 {@link HasBlockBase} 类谓词；
     * 未限制对应位置方块的谓词不产生约束，所在配方不会被剪枝。
     * 该提取假设继承 {@link HasBlockBase} 的谓词在 test 时按基类契约检查
     * 其 offset 位置的方块状态是否满足 predicate 的方块限制
     * </p>
     *
     * @param recipe 世界内配方
     * @return 方块剪枝约束列表（不可变）
     */
    private static List<BlockConstraint> extractBlockConstraints(InWorldRecipe recipe) {
        List<BlockConstraint> constraints = new ArrayList<>();
        for (IRecipePredicate<?> predicate : Iterables.concat(recipe.nonConflicting(), recipe.conflicting())) {
            if (!(predicate instanceof HasBlockBase<?> hasBlock)) continue;
            if (hasBlock.getPredicate().getBlocks().size() == 0) continue; // 不限制对应位置的方块：不产生约束，禁止剪枝
            constraints.add(new BlockConstraint(hasBlock.getOffset(), hasBlock.getPredicate()));
        }
        return List.copyOf(constraints);
    }

    /**
     * 触发指定的配方触发器并执行匹配的配方
     * <p>
     * 先经剪枝计划批量失效所有不可能匹配的配方，仅对幸存候选依次执行完整匹配；
     * 幸存候选的顺序与未引入剪枝时的遍历顺序完全一致。
     * 候选集取自 {@link #snapshot} 缓存的不可变快照，不再逐次经过 {@link Multimap} 视图的迭代校验
     * </p>
     *
     * @param trigger 配方触发器
     * @param ctx     配方上下文
     */
    public void trigger(IRecipeTrigger trigger, InWorldRecipeContext ctx) {
        if (ctx.getLevel().isClientSide()) return;
        List<RecipeHolder<InWorldRecipe>> holders = this.snapshot(trigger);
        if (holders.isEmpty()) return;

        PrunePlan plan = this.prunePlans.get(trigger);
        List<RecipeHolder<InWorldRecipe>> candidates;
        if (plan == null) {
            candidates = new ArrayList<>(holders); // 无剪枝计划：全量放行
        } else {
            candidates = plan.resolve(holders, ctx);
            if (candidates.isEmpty()) return;
        }

        for (RecipeHolder<InWorldRecipe> holder : candidates) {
            InWorldRecipe recipe = holder.value();
            boolean accept = false;
            for (int i = 0; i < AnvilLibRecipe.CONFIG.inWorldRecipeMaxEfficiency; i++) {
                if (i >= recipe.maxEfficiency()) break;
                if (!recipe.matches(ctx, ctx.getLevel())) {
                    if (!accept) break;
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
            if (accept) break;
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

    /**
     * 获取指定触发器下的全部配方持有者
     * <p>
     * 返回的列表不可修改，顺序与候选集一致，并随 {@link #register} 和候选集数量变化自动刷新。
     * 外部遍历配方请使用本方法，不要直接迭代 {@link #recipeHolders} 的视图，
     * 视图迭代每次都要经过包装器的校验，是触发查找的热点。
     * 以绕过 {@link #register} 的方式增删配方且数量不变时，请随后调用 {@link #invalidateRecipeHolders}
     * </p>
     *
     * @param trigger 配方触发器
     * @return 该触发器下的配方持有者快照，触发器下没有配方时为空列表
     */
    public List<RecipeHolder<InWorldRecipe>> getRecipeHolders(IRecipeTrigger trigger) {
        return this.snapshot(trigger);
    }

    /**
     * 使指定触发器的配方持有者快照失效，下一次取用时重建
     * <p>
     * 快照只随 {@link #register} 和候选集数量变化刷新；
     * 候选集数量不变的一删一加不会被数量校验察觉，这类改动之后必须调用本方法
     * </p>
     *
     * @param trigger 配方触发器
     */
    public void invalidateRecipeHolders(IRecipeTrigger trigger) {
        this.holderSnapshots.remove(trigger);
    }

    /**
     * 取得指定触发器候选集的快照，快照不存在或数量与候选集不符时重建
     * <p>
     * 快照按候选集既有顺序复制且不可修改。候选集是公开的 {@link Multimap} 视图，
     * 可能被绕过 {@link #register} 直接写入，所以除注册时失效外，每次取用还要校验候选集数量。
     * 调试开关 {@code AnvilLibRecipe.CONFIG.validateRecipeLookup} 开启时，
     * 每次取用都把实时视图与快照逐元素按引用比对，不一致立即抛出 {@link IllegalStateException}
     * </p>
     *
     * @param trigger 配方触发器
     * @return 该触发器下的配方持有者快照，没有配方时为空列表
     */
    private List<RecipeHolder<InWorldRecipe>> snapshot(IRecipeTrigger trigger) {
        Collection<RecipeHolder<InWorldRecipe>> holders = this.recipeHolders.get(trigger);
        List<RecipeHolder<InWorldRecipe>> snapshot = this.holderSnapshots.get(trigger);
        if (snapshot == null || snapshot.size() != holders.size()) {
            snapshot = List.copyOf(holders);
            this.holderSnapshots.put(trigger, snapshot);
        }
        if (AnvilLibRecipe.CONFIG.validateRecipeLookup) {
            InWorldRecipeManager.verifySnapshot(trigger, holders, snapshot);
        }
        return snapshot;
    }

    /**
     * 校验快照与候选集实时视图逐元素为同一实例，仅由调试开关开启时的 {@link #snapshot} 调用
     *
     * @param trigger  配方触发器
     * @param holders  候选集实时视图
     * @param snapshot 待校验的快照
     */
    private static void verifySnapshot(
        IRecipeTrigger trigger,
        Collection<RecipeHolder<InWorldRecipe>> holders,
        List<RecipeHolder<InWorldRecipe>> snapshot
    ) {
        int index = 0;
        for (RecipeHolder<InWorldRecipe> holder : holders) {
            if (index >= snapshot.size() || snapshot.get(index) != holder) {
                throw new IllegalStateException(
                    "Recipe holder snapshot of trigger " + trigger + " differs from the live view at index " + index
                );
            }
            index++;
        }
        if (index != snapshot.size()) {
            throw new IllegalStateException(
                "Recipe holder snapshot of trigger " + trigger + " has " + snapshot.size()
                    + " elements but the live view has " + index
            );
        }
    }

    /**
     * 方块剪枝约束：配方在某相对位置上的方块状态谓词
     *
     * @param offset    相对配方触发点的位置偏移
     * @param predicate 方块状态谓词（提取时已保证其方块集合非空）
     */
    private record BlockConstraint(Vec3 offset, BlockStatePredicate predicate) {
    }

    /**
     * 共享判定节点的键：相同的位置偏移与方块集合限制合并为同一节点
     * <p>
     * 位置偏移在构造时归一化（-0.0 归为 0.0），避免数学上相同的偏移因浮点表示差异而无法合并
     * </p>
     *
     * @param offset 相对配方触发点的位置偏移
     * @param blocks 允许方块集合的规范化键
     */
    private record NodeKey(Vec3 offset, BlockSetKey blocks) {
        private NodeKey {
            offset = new Vec3(
                offset.x == 0 ? 0 : offset.x,
                offset.y == 0 ? 0 : offset.y,
                offset.z == 0 ? 0 : offset.z
            );
        }
    }

    /**
     * 方块集合的规范化键：标签按其 {@link TagKey} 值相等合并，
     * 直接集合按排序后的方块 id 列表值相等合并；
     * 含无键 Holder 的集合无法规范化，以 {@link HolderSet} 实例身份兜底（不合并，仅降低共享率）
     *
     * @param key 规范化后的键（TagKey / 排序后的 ResourceLocation 列表 / HolderSet 实例）
     */
    private record BlockSetKey(Object key) {
        private static BlockSetKey of(HolderSet<Block> blocks) {
            return blocks.unwrap().map(
                BlockSetKey::new,
                holders -> {
                    List<ResourceLocation> ids = new ArrayList<>(holders.size());
                    for (Holder<Block> holder : holders) {
                        if (holder.unwrapKey().isEmpty()) return new BlockSetKey(blocks); // 无键 Holder：实例身份兜底
                        ids.add(holder.unwrapKey().orElseThrow().location());
                    }
                    ids.sort(null);
                    return new BlockSetKey(List.copyOf(ids));
                }
            );
        }
    }

    /**
     * 单个触发器的剪枝计划：判定节点与配方槽位构成的二部连线结构
     * <p>
     * 仅在服务端主线程访问，不做同步
     * </p>
     */
    private static final class PrunePlan {
        /**
         * 共享判定节点，仅用于注册时按 {@link NodeKey} 去重；解析时按 {@link #groups} 遍历
         */
        private final Map<NodeKey, JudgeNode> nodes = new LinkedHashMap<>();

        /**
         * 按位置偏移分组的判定节点，按注册顺序排列以保证确定性的读取次序；
         * 解析时每组只读取一次世界，组内节点共享该次读取
         */
        private final Map<Vec3, OffsetGroup> groups = new LinkedHashMap<>();

        /**
         * 配方槽位映射，用于解析时识别未经 {@link InWorldRecipeManager#register} 注册的配方并保守放行
         * <p>
         * 当前不存在配方移除路径，本映射与 {@link #nodes} 只增不减；
         * 若未来支持移除配方，必须同步清理二者，否则 alive 初值偏大会使提前终止静默失效
         * （正确性不受影响，仅损失性能）
         * </p>
         */
        private final Map<RecipeHolder<InWorldRecipe>, Slot> slotMap = new HashMap<>();

        /**
         * 配方槽位的身份索引，解析时免去 {@link RecipeHolder} 结构哈希（即整条配方的哈希）的计算
         * <p>
         * 键是经 {@link InWorldRecipeManager#register} 登记的配方实例，值与 {@link #slotMap} 是同一批 {@link Slot}。
         * 绕过注册直接写入候选集的配方没有身份记录，只能靠结构相等在 {@link #slotMap} 中找到槽位，
         * 因此解析时身份查找未命中仍要回落到 {@link #slotMap}；
         * 若未来支持移除配方，本索引须与 {@link #slotMap} 同步清理
         * </p>
         */
        private final Map<RecipeHolder<InWorldRecipe>, Slot> slotIndex = new IdentityHashMap<>();

        /**
         * 向计划中添加一个配方及其方块约束连线
         *
         * @param holder      配方持有者
         * @param constraints 方块剪枝约束列表
         */
        void add(RecipeHolder<InWorldRecipe> holder, List<BlockConstraint> constraints) {
            Slot slot = new Slot();
            for (BlockConstraint constraint : constraints) {
                NodeKey key = new NodeKey(constraint.offset(), BlockSetKey.of(constraint.predicate().getBlocks()));
                JudgeNode node = this.nodes.get(key);
                if (node == null) {
                    node = new JudgeNode(key, constraint.predicate());
                    this.nodes.put(key, node);
                    this.groups.computeIfAbsent(key.offset(), OffsetGroup::new).nodes.add(node);
                }
                node.edges.add(slot); // 建立节点到配方的连线
            }
            this.slotMap.put(holder, slot);
            this.slotIndex.put(holder, slot);
        }

        /**
         * 解析当前上下文下的幸存候选配方
         * <p>
         * 流程：按 offset 分组逐组判定（每组一次世界读取，组内节点共享）→
         * 失效沿连线传播（一票否决）→ 全部失效时立即返回 →
         * 按候选集既有顺序收集幸存者并对未注册配方兜底放行。
         * 判定经 {@link BlockStatePredicate#cannotMatch} 进行：返回 true 时对应谓词必然失败，
         * 否决健全；返回 false 时不做结论（属性与 NBT 条件留给完整匹配检查）
         * </p>
         *
         * @param holders 该触发器下的全部配方持有者快照（含可能绕过注册的直接写入）
         * @param ctx     配方上下文
         * @return 幸存候选列表，顺序与候选集遍历顺序一致；全部失效时为空列表
         */
        List<RecipeHolder<InWorldRecipe>> resolve(
            List<RecipeHolder<InWorldRecipe>> holders,
            InWorldRecipeContext ctx
        ) {
            try {
                if (!this.groups.isEmpty()) {
                    int alive = this.slotMap.size();
                    // 存在未经注册直接写入候选集的配方时不做整体提前终止，保证其被保守放行
                    boolean fullyIndexed = this.slotMap.size() >= holders.size();
                    BlockCache cache = ctx.computeIfAbsent(BlockCache.BLOCK_CACHE);
                    for (OffsetGroup group : this.groups.values()) {
                        BlockState state = cache.getBlockState(BlockPos.containing(ctx.getPos().add(group.offset)));
                        for (JudgeNode node : group.nodes) {
                            if (!node.judge.cannotMatch(state)) continue; // 节点判定通过
                            // 节点失效：沿连线一票否决全部相连配方
                            for (Slot edge : node.edges) {
                                if (edge.fails++ == 0 && --alive == 0 && fullyIndexed) {
                                    return Collections.emptyList();
                                }
                            }
                        }
                    }
                }
                List<RecipeHolder<InWorldRecipe>> candidates = new ArrayList<>();
                for (RecipeHolder<InWorldRecipe> holder : holders) {
                    // 先查身份索引；未登记身份的配方（如绕过注册直接写入）只能靠结构相等回落查找
                    Slot slot = this.slotIndex.get(holder);
                    if (slot == null) {
                        slot = this.slotMap.get(holder);
                    } else if (AnvilLibRecipe.CONFIG.validateRecipeLookup) {
                        // 结构相等的另一个实例重复登记时两张表会指向不同槽位，这种情况只要求两边的存活结论一致
                        Slot structural = this.slotMap.get(holder);
                        if (structural != slot && (structural == null || structural.fails != slot.fails)) {
                            throw new IllegalStateException(
                                "Identity slot lookup disagrees with the structural lookup for recipe " + holder.id()
                            );
                        }
                    }
                    // 未建立索引的配方保守放行；已索引的仅当无任何约束节点失效时保留
                    if (slot == null || slot.fails == 0) candidates.add(holder);
                }
                return candidates;
            } finally {
                this.reset(); // 复位计数（含异常路径），等待下次触发
            }
        }

        /**
         * 复位全部配方槽位的失效计数
         */
        private void reset() {
            for (Slot slot : this.slotMap.values()) slot.fails = 0;
        }
    }

    /**
     * 位置偏移分组：同一归一化 offset 下的全部判定节点，共享一次世界读取
     */
    private static final class OffsetGroup {
        /**
         * 归一化后的位置偏移（即组内节点的 {@link NodeKey#offset}）
         */
        private final Vec3 offset;

        /**
         * 本偏移下的判定节点，按注册顺序排列
         */
        private final List<JudgeNode> nodes = new ArrayList<>();

        /**
         * 构造一个位置偏移分组
         *
         * @param offset 归一化后的位置偏移
         */
        private OffsetGroup(Vec3 offset) {
            this.offset = offset;
        }
    }

    /**
     * 共享判定节点：聚合相同 (offset, blocks) 约束的判定与受影响配方连线
     */
    private static final class JudgeNode {
        /**
         * 节点键：位置偏移与允许方块集合的规范化键
         */
        private final NodeKey key;

        /**
         * 判定用代表谓词：合并到本节点的所有谓词方块集合相同，
         * 任取其一经 {@link BlockStatePredicate#cannotMatch} 判定即可
         */
        private final BlockStatePredicate judge;

        /**
         * 连线到的配方槽位
         */
        private final List<Slot> edges = new ArrayList<>();

        /**
         * 构造一个判定节点
         *
         * @param key   节点键
         * @param judge 判定用代表谓词
         */
        private JudgeNode(NodeKey key, BlockStatePredicate judge) {
            this.key = key;
            this.judge = judge;
        }
    }

    /**
     * 配方槽位：记录配方在当前触发中的失效计数
     */
    private static final class Slot {
        /**
         * 已失效的约束边数，0 表示尚无任何约束节点判定失败（即存活）
         */
        private int fails;
    }
}
