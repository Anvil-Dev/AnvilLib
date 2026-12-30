package dev.anvilcraft.lib.v2.registrum.util;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;

public final class CreativeTabSections implements CreativeModeTab.Output {
    private static final int COLUMN_COUNT = 9;
    private static final Map<ResourceLocation, Layout> LAYOUTS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, List<PlacedSection>> PLACEMENTS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, List<CreativeTabSection>> DECLARED_SECTIONS = new ConcurrentHashMap<>();

    private final CreativeModeTab.ItemDisplayParameters parameters;
    private final CreativeModeTab.Output output;
    private final List<SectionSpan> sections = new ArrayList<>();
    private int parentItemCount;

    private CreativeTabSections(
        CreativeModeTab.ItemDisplayParameters parameters,
        CreativeModeTab.Output output
    ) {
        this.parameters = parameters;
        this.output = output;
    }

    public static void build(
        ResourceLocation tabId,
        CreativeModeTab.ItemDisplayParameters parameters,
        CreativeModeTab.Output output,
        Consumer<CreativeTabSections> contents
    ) {
        Objects.requireNonNull(tabId, "tabId");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(contents, "contents");
        CreativeTabSections sectionOutput = new CreativeTabSections(parameters, output);
        contents.accept(sectionOutput);
        if (sectionOutput.sections.isEmpty()) {
            LAYOUTS.remove(tabId);
            PLACEMENTS.remove(tabId);
            return;
        }
        LAYOUTS.put(tabId, new Layout(List.copyOf(sectionOutput.sections)));
    }

    public void section(CreativeTabSection section, Consumer<CreativeTabSections> contents) {
        CreativeTabSection nonNullSection = Objects.requireNonNull(section, "section");
        Objects.requireNonNull(contents, "contents");
        int startIndex = this.parentItemCount;
        contents.accept(this);
        if (this.parentItemCount > startIndex) {
            this.sections.add(new SectionSpan(nonNullSection, startIndex, this.parentItemCount));
        }
    }

    @Override
    public void accept(ItemStack stack, CreativeModeTab.TabVisibility visibility) {
        this.output.accept(stack, visibility);
        if (visibility != CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY
            && stack.isItemEnabled(this.parameters.enabledFeatures())) {
            this.parentItemCount++;
        }
    }

    public static Collection<ItemStack> arrange(ResourceLocation tabId, Collection<ItemStack> items) {
        return arrange(tabId, items, false);
    }

    /**
     * 按分区区间合并同分区条目，并将无分区条目隔离在分区横幅之前；开启 {@code foldVariants} 时按分区边界分别折叠变体。
     *
     * @param tabId        创造栏标签页 ID
     * @param items        原始展示物品集合
     * @param foldVariants 是否在每个分区内独立执行变体折叠
     * @return 插入横幅占位与换行空格后的展示物品集合
     */
    public static Collection<ItemStack> arrange(ResourceLocation tabId, Collection<ItemStack> items, boolean foldVariants) {
        Layout layout = LAYOUTS.get(tabId);
        if (layout == null) {
            PLACEMENTS.remove(tabId);
            return foldVariants ? CreativeVariantPickerRegistry.fold(items) : items;
        }
        List<ItemStack> original = List.copyOf(items);
        ArrangedResult<ItemStack> result = arrangeItems(
            layout,
            DECLARED_SECTIONS.getOrDefault(tabId, List.of()),
            original,
            list -> fold(list, foldVariants),
            ItemStack.EMPTY
        );
        PLACEMENTS.put(tabId, result.placedSections());
        return result.items();
    }

    private static Collection<ItemStack> fold(Collection<ItemStack> items, boolean enabled) {
        return enabled ? CreativeVariantPickerRegistry.fold(items) : items;
    }

    /**
     * 判断指定创造栏标签页是否记录了分区布局。
     *
     * @param tabId 创造栏标签页 ID
     * @return 已记录分区布局时返回 {@code true}
     */
    public static boolean hasSections(ResourceLocation tabId) {
        return LAYOUTS.containsKey(tabId);
    }

    public static List<PlacedSection> placedSections(ResourceLocation tabId) {
        return PLACEMENTS.getOrDefault(tabId, List.of());
    }

    /**
     * 清理指定标签页的当前分区布局与横幅位置缓存，保留全局声明顺序供重建复用。
     *
     * @param tabId 创造栏标签页 ID
     */
    @ApiStatus.Internal
    public static void clear(ResourceLocation tabId) {
        Objects.requireNonNull(tabId, "tabId");
        LAYOUTS.remove(tabId);
        PLACEMENTS.remove(tabId);
    }

    /**
     * 注册并合并指定标签页的全局分区声明顺序，供跨 {@code AbstractRegistrum} 共享使用。
     *
     * @param tabId    创造栏标签页 ID
     * @param sections 按期望展示顺序排列的分区集合
     */
    @ApiStatus.Internal
    public static void registerDeclaredSections(ResourceLocation tabId, Collection<CreativeTabSection> sections) {
        Objects.requireNonNull(tabId, "tabId");
        Objects.requireNonNull(sections, "sections");
        List<CreativeTabSection> validated = new ArrayList<>(sections.size());
        for (CreativeTabSection section : sections) {
            validated.add(Objects.requireNonNull(section, "section"));
        }
        if (validated.isEmpty()) {
            return;
        }
        DECLARED_SECTIONS.compute(
            tabId,
            (ignored, existing) -> mergeDistinct(existing, validated)
        );
    }

    /**
     * 查询指定标签页已注册的全局分区声明顺序。
     *
     * @param tabId 创造栏标签页 ID
     * @return 不可变分区顺序列表
     */
    @ApiStatus.Internal
    public static List<CreativeTabSection> declaredSections(ResourceLocation tabId) {
        Objects.requireNonNull(tabId, "tabId");
        return DECLARED_SECTIONS.getOrDefault(tabId, List.of());
    }

    /**
     * 先输出无分区条目，再按声明顺序分组输出分区条目，并在 {@code recordSections} 为真时记录各分区启用条目的半开区间。
     *
     * @param <M>              修饰器回调参数类型
     * @param tabId            创造栏标签页 ID
     * @param buildToken       同一次构建事件的身份标识，用于合并多来源分区
     * @param recordSections   是否记录分区布局区间
     * @param declaredSections 当前调用方提供的局部声明顺序
     * @param modifiers        待执行的带分区修饰器集合
     * @param modifier         修饰器回调参数
     * @param parentEntryCount 返回当前父列表已启用条目数的供给函数
     */
    @ApiStatus.Internal
    public static <M> void populate(
        ResourceLocation tabId,
        Object buildToken,
        boolean recordSections,
        List<CreativeTabSection> declaredSections,
        Collection<SectionedModifier<M>> modifiers,
        M modifier,
        IntSupplier parentEntryCount
    ) {
        Objects.requireNonNull(tabId, "tabId");
        Objects.requireNonNull(buildToken, "buildToken");
        Objects.requireNonNull(declaredSections, "declaredSections");
        Objects.requireNonNull(modifiers, "modifiers");
        Objects.requireNonNull(modifier, "modifier");
        Objects.requireNonNull(parentEntryCount, "parentEntryCount");
        if (modifiers.isEmpty()) {
            return;
        }

        List<Consumer<M>> unsectioned = new ArrayList<>();
        Map<CreativeTabSection, List<Consumer<M>>> bySection = new LinkedHashMap<>();
        for (SectionedModifier<M> entry : modifiers) {
            if (entry.section() == null) {
                unsectioned.add(entry.modifier());
            } else {
                bySection.computeIfAbsent(entry.section(), ignored -> new ArrayList<>()).add(entry.modifier());
            }
        }

        for (Consumer<M> consumer : unsectioned) {
            consumer.accept(modifier);
        }

        if (bySection.isEmpty()) {
            return;
        }

        List<CreativeTabSection> effectiveDeclared = mergeDistinct(DECLARED_SECTIONS.get(tabId), declaredSections);
        List<CreativeTabSection> orderedSections = orderSections(bySection.keySet(), effectiveDeclared);

        List<SectionSpan> sectionSpans = recordSections ? new ArrayList<>(orderedSections.size()) : List.of();
        for (CreativeTabSection section : orderedSections) {
            int startIndex = recordSections ? parentEntryCount.getAsInt() : 0;
            for (Consumer<M> consumer : bySection.get(section)) {
                consumer.accept(modifier);
            }
            if (recordSections) {
                int endIndex = parentEntryCount.getAsInt();
                if (endIndex > startIndex) {
                    sectionSpans.add(new SectionSpan(section, startIndex, endIndex));
                }
            }
        }

        if (recordSections && !sectionSpans.isEmpty()) {
            appendSections(tabId, buildToken, effectiveDeclared, sectionSpans);
        }
    }

    private static <T> ArrangedResult<T> arrangeItems(
        Layout layout,
        List<CreativeTabSection> globalDeclaredSections,
        List<T> original,
        Function<List<T>, Collection<T>> folder,
        T emptyElement
    ) {
        int size = original.size();
        List<T> unsectioned = new ArrayList<>();
        Map<CreativeTabSection, List<T>> grouped = new LinkedHashMap<>();
        int cursor = 0;

        for (SectionSpan span : layout.sections()) {
            int start = Math.max(cursor, Math.min(span.startIndex(), size));
            int end = Math.max(start, Math.min(span.endIndex(), size));
            if (start > cursor) {
                unsectioned.addAll(original.subList(cursor, start));
            }
            if (end > start) {
                grouped.computeIfAbsent(span.section(), ignored -> new ArrayList<>()).addAll(original.subList(start, end));
            }
            cursor = end;
        }
        if (cursor < size) {
            unsectioned.addAll(original.subList(cursor, size));
        }

        List<T> arranged = new ArrayList<>(size);
        List<PlacedSection> placedSections = new ArrayList<>(grouped.size());
        arranged.addAll(folder.apply(unsectioned));

        List<CreativeTabSection> effectiveDeclared = mergeDistinct(globalDeclaredSections, layout.declaredOrder());
        List<CreativeTabSection> orderedSections = orderSections(grouped.keySet(), effectiveDeclared);
        for (CreativeTabSection section : orderedSections) {
            Collection<T> contents = folder.apply(grouped.get(section));
            if (contents.isEmpty()) {
                continue;
            }
            while (arranged.size() % COLUMN_COUNT != 0) {
                arranged.add(emptyElement);
            }
            int bannerIndex = arranged.size();
            for (int cell = 0; cell < section.bannerLength(); cell++) {
                arranged.add(emptyElement);
            }
            placedSections.add(new PlacedSection(section, bannerIndex));
            arranged.addAll(contents);
        }

        return new ArrangedResult<>(List.copyOf(arranged), List.copyOf(placedSections));
    }

    private static List<CreativeTabSection> orderSections(
        Set<CreativeTabSection> presentSections,
        List<CreativeTabSection> declaredOrder
    ) {
        List<CreativeTabSection> ordered = new ArrayList<>(presentSections.size());
        Set<CreativeTabSection> seen = new LinkedHashSet<>();
        for (CreativeTabSection declared : declaredOrder) {
            if (presentSections.contains(declared) && seen.add(declared)) {
                ordered.add(declared);
            }
        }
        for (CreativeTabSection section : presentSections) {
            if (seen.add(section)) {
                ordered.add(section);
            }
        }
        return ordered;
    }

    private static List<CreativeTabSection> mergeDistinct(
        @Nullable Collection<CreativeTabSection> first,
        @Nullable Collection<CreativeTabSection> second
    ) {
        Set<CreativeTabSection> merged = new LinkedHashSet<>();
        if (first != null) {
            merged.addAll(first);
        }
        if (second != null) {
            merged.addAll(second);
        }
        return merged.isEmpty() ? List.of() : List.copyOf(merged);
    }

    private static void appendSections(
        ResourceLocation tabId,
        Object buildToken,
        List<CreativeTabSection> declaredOrder,
        List<SectionSpan> sections
    ) {
        if (sections.isEmpty()) {
            return;
        }
        LAYOUTS.compute(tabId, (ignored, existing) -> {
            if (existing == null) {
                return new Layout(List.copyOf(sections), declaredOrder, new WeakReference<>(buildToken));
            }
            WeakReference<Object> existingToken = existing.buildToken();
            if (existingToken == null || existingToken.get() == buildToken) {
                List<SectionSpan> combined = new ArrayList<>(existing.sections().size() + sections.size());
                combined.addAll(existing.sections());
                combined.addAll(sections);
                List<CreativeTabSection> combinedOrder = mergeDistinct(existing.declaredOrder(), declaredOrder);
                return new Layout(List.copyOf(combined), combinedOrder, new WeakReference<>(buildToken));
            }
            return new Layout(List.copyOf(sections), declaredOrder, new WeakReference<>(buildToken));
        });
    }

    static void onParentInsertFirst(ResourceLocation tabId) {
        LAYOUTS.computeIfPresent(tabId, (ignored, layout) -> shiftSections(layout, -1));
    }

    static void onParentInsertRelativeTo(ResourceLocation tabId, int anchorIndex) {
        LAYOUTS.computeIfPresent(tabId, (ignored, layout) -> shiftSections(layout, anchorIndex));
    }

    static void setLayoutForTest(ResourceLocation tabId, List<SectionStart> sections) {
        if (sections.isEmpty()) {
            clear(tabId);
            return;
        }
        List<SectionSpan> spans = new ArrayList<>(sections.size());
        for (int i = 0; i < sections.size(); i++) {
            SectionStart current = sections.get(i);
            int endIndex = i + 1 < sections.size() ? sections.get(i + 1).itemIndex() : Integer.MAX_VALUE;
            spans.add(new SectionSpan(current.section(), current.itemIndex(), endIndex));
        }
        LAYOUTS.put(tabId, new Layout(List.copyOf(spans)));
    }

    static void setSpansForTest(ResourceLocation tabId, List<SectionSpan> spans) {
        if (spans.isEmpty()) {
            clear(tabId);
            return;
        }
        LAYOUTS.put(tabId, new Layout(List.copyOf(spans)));
    }

    static <T> ArrangedResult<T> arrangeForTest(
        ResourceLocation tabId,
        List<T> items,
        Function<List<T>, Collection<T>> folder,
        T emptyElement
    ) {
        Layout layout = LAYOUTS.get(tabId);
        if (layout == null) {
            PLACEMENTS.remove(tabId);
            return new ArrangedResult<>(List.copyOf(folder.apply(items)), List.of());
        }
        ArrangedResult<T> result = arrangeItems(
            layout,
            DECLARED_SECTIONS.getOrDefault(tabId, List.of()),
            items,
            folder,
            emptyElement
        );
        PLACEMENTS.put(tabId, result.placedSections());
        return result;
    }

    static void clearLayoutForTest(ResourceLocation tabId) {
        clear(tabId);
    }

    static void clearDeclaredSectionsForTest(ResourceLocation tabId) {
        DECLARED_SECTIONS.remove(tabId);
    }

    static List<Integer> sectionStartIndices(ResourceLocation tabId) {
        Layout layout = LAYOUTS.get(tabId);
        if (layout == null) {
            return List.of();
        }
        return layout.sections().stream().map(SectionSpan::startIndex).toList();
    }

    static List<CreativeTabSection> sectionOrderForTest(ResourceLocation tabId) {
        Layout layout = LAYOUTS.get(tabId);
        if (layout == null) {
            return List.of();
        }
        Set<CreativeTabSection> present = new LinkedHashSet<>();
        for (SectionSpan span : layout.sections()) {
            present.add(span.section());
        }
        List<CreativeTabSection> effectiveDeclared = mergeDistinct(DECLARED_SECTIONS.get(tabId), layout.declaredOrder());
        return List.copyOf(orderSections(present, effectiveDeclared));
    }

    private static Layout shiftSections(Layout layout, int shiftAfterIndex) {
        List<SectionSpan> updated = new ArrayList<>(layout.sections().size());
        for (SectionSpan span : layout.sections()) {
            int nextStart = span.startIndex() > shiftAfterIndex ? span.startIndex() + 1 : span.startIndex();
            int nextEnd = span.endIndex() != Integer.MAX_VALUE && span.endIndex() > shiftAfterIndex
                ? span.endIndex() + 1
                : span.endIndex();
            updated.add(new SectionSpan(span.section(), nextStart, nextEnd));
        }
        return new Layout(List.copyOf(updated), layout.declaredOrder(), layout.buildToken());
    }

    /**
     * 绑定可选分区信息的创造栏修饰器条目。
     *
     * @param <M>      修饰器回调参数类型
     * @param section  目标分区；为 {@code null} 时表示无分区条目
     * @param modifier 实际输出条目的修饰器回调
     */
    @ApiStatus.Internal
    public record SectionedModifier<M>(
        @Nullable CreativeTabSection section,
        Consumer<M> modifier
    ) {
        public SectionedModifier {
            Objects.requireNonNull(modifier, "modifier");
        }
    }

    public record PlacedSection(CreativeTabSection section, int itemIndex) {
    }

    record ArrangedResult<T>(List<T> items, List<PlacedSection> placedSections) {
    }

    private record Layout(
        List<SectionSpan> sections,
        List<CreativeTabSection> declaredOrder,
        @Nullable WeakReference<Object> buildToken
    ) {
        private Layout(List<SectionSpan> sections) {
            this(sections, List.of(), null);
        }
    }

    record SectionSpan(CreativeTabSection section, int startIndex, int endIndex) {
    }

    record SectionStart(CreativeTabSection section, int itemIndex) {
    }
}
