package dev.anvilcraft.lib.v2.registrum.util;

import net.minecraft.resources.Identifier;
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
import java.util.function.IntSupplier;

public final class CreativeTabSections implements CreativeModeTab.Output {
    private static final int COLUMN_COUNT = 9;
    private static final Map<Identifier, Layout> LAYOUTS = new ConcurrentHashMap<>();
    private static final Map<Identifier, List<PlacedSection>> PLACEMENTS = new ConcurrentHashMap<>();

    private final CreativeModeTab.ItemDisplayParameters parameters;
    private final CreativeModeTab.Output output;
    private final List<SectionStart> sections = new ArrayList<>();
    private int parentItemCount;

    private CreativeTabSections(
        CreativeModeTab.ItemDisplayParameters parameters,
        CreativeModeTab.Output output
    ) {
        this.parameters = parameters;
        this.output = output;
    }

    public static void build(
        Identifier tabId,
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
        this.sections.add(new SectionStart(Objects.requireNonNull(section, "section"), this.parentItemCount));
        Objects.requireNonNull(contents, "contents").accept(this);
    }

    @Override
    public void accept(ItemStack stack, CreativeModeTab.TabVisibility visibility) {
        this.output.accept(stack, visibility);
        if (visibility != CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY
            && stack.isItemEnabled(this.parameters.enabledFeatures())) {
            this.parentItemCount++;
        }
    }

    public static Collection<ItemStack> arrange(Identifier tabId, Collection<ItemStack> items) {
        return arrange(tabId, items, false);
    }

    /** 按原始分区边界分别折叠变体，避免前一区缩短后吞掉后续横幅。 */
    public static Collection<ItemStack> arrange(Identifier tabId, Collection<ItemStack> items, boolean foldVariants) {
        Layout layout = LAYOUTS.get(tabId);
        if (layout == null) return foldVariants ? CreativeVariantPickerRegistry.fold(items) : items;
        List<ItemStack> original = List.copyOf(items);
        List<ItemStack> arranged = new ArrayList<>(original.size());
        List<PlacedSection> placedSections = new ArrayList<>(layout.sections().size());
        int originalIndex = 0;

        for (int index = 0; index < layout.sections().size(); index++) {
            SectionStart sectionStart = layout.sections().get(index);
            int sectionItemIndex = Math.max(
                originalIndex,
                Math.min(sectionStart.itemIndex(), original.size())
            );
            arranged.addAll(fold(original.subList(originalIndex, sectionItemIndex), foldVariants));
            int nextSectionItemIndex = index + 1 < layout.sections().size()
                ? Math.max(
                    sectionItemIndex,
                    Math.min(layout.sections().get(index + 1).itemIndex(), original.size())
                )
                : original.size();
            Collection<ItemStack> contents = fold(original.subList(sectionItemIndex, nextSectionItemIndex), foldVariants);
            if (!contents.isEmpty()) {
                while (arranged.size() % COLUMN_COUNT != 0) {
                    arranged.add(ItemStack.EMPTY);
                }
                int bannerIndex = arranged.size();
                for (int cell = 0; cell < sectionStart.section().bannerLength(); cell++) {
                    arranged.add(ItemStack.EMPTY);
                }
                placedSections.add(new PlacedSection(sectionStart.section(), bannerIndex));
            }
            arranged.addAll(contents);
            originalIndex = nextSectionItemIndex;
        }

        arranged.addAll(fold(original.subList(originalIndex, original.size()), foldVariants));
        PLACEMENTS.put(tabId, List.copyOf(placedSections));
        return arranged;
    }

    private static Collection<ItemStack> fold(Collection<ItemStack> items, boolean enabled) {
        return enabled ? CreativeVariantPickerRegistry.fold(items) : items;
    }

    public static boolean hasSections(Identifier tabId) {
        return LAYOUTS.containsKey(tabId);
    }

    public static List<PlacedSection> placedSections(Identifier tabId) {
        return PLACEMENTS.getOrDefault(tabId, List.of());
    }

    @ApiStatus.Internal
    public static void clear(Identifier tabId) {
        Objects.requireNonNull(tabId, "tabId");
        LAYOUTS.remove(tabId);
        PLACEMENTS.remove(tabId);
    }

    @ApiStatus.Internal
    public static <M> void populate(
        Identifier tabId,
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
                bySection.computeIfAbsent(entry.section(), _ -> new ArrayList<>()).add(entry.modifier());
            }
        }

        for (Consumer<M> consumer : unsectioned) {
            consumer.accept(modifier);
        }

        if (bySection.isEmpty()) {
            return;
        }

        List<CreativeTabSection> orderedSections = new ArrayList<>(bySection.size());
        Set<CreativeTabSection> seen = new LinkedHashSet<>();
        for (CreativeTabSection declared : declaredSections) {
            if (bySection.containsKey(declared) && seen.add(declared)) {
                orderedSections.add(declared);
            }
        }
        for (CreativeTabSection section : bySection.keySet()) {
            if (seen.add(section)) {
                orderedSections.add(section);
            }
        }

        List<SectionStart> sectionStarts = recordSections ? new ArrayList<>(orderedSections.size()) : List.of();
        for (CreativeTabSection section : orderedSections) {
            int startIndex = recordSections ? parentEntryCount.getAsInt() : 0;
            for (Consumer<M> consumer : bySection.get(section)) {
                consumer.accept(modifier);
            }
            if (recordSections && parentEntryCount.getAsInt() > startIndex) {
                sectionStarts.add(new SectionStart(section, startIndex));
            }
        }

        if (recordSections && !sectionStarts.isEmpty()) {
            appendSections(tabId, buildToken, sectionStarts);
        }
    }

    private static void appendSections(Identifier tabId, Object buildToken, List<SectionStart> sections) {
        if (sections.isEmpty()) {
            return;
        }
        LAYOUTS.compute(tabId, (_, existing) -> {
            if (existing == null) {
                return new Layout(List.copyOf(sections), new WeakReference<>(buildToken));
            }
            WeakReference<Object> existingToken = existing.buildToken();
            if (existingToken == null || existingToken.get() == buildToken) {
                List<SectionStart> combined = new ArrayList<>(existing.sections().size() + sections.size());
                combined.addAll(existing.sections());
                combined.addAll(sections);
                return new Layout(List.copyOf(combined), new WeakReference<>(buildToken));
            }
            return new Layout(List.copyOf(sections), new WeakReference<>(buildToken));
        });
    }

    static void onParentInsertFirst(Identifier tabId) {
        LAYOUTS.computeIfPresent(tabId, (_, layout) -> shiftSections(layout, -1));
    }

    static void onParentInsertRelativeTo(Identifier tabId, int anchorIndex) {
        LAYOUTS.computeIfPresent(tabId, (_, layout) -> shiftSections(layout, anchorIndex));
    }

    static void setLayoutForTest(Identifier tabId, List<SectionStart> sections) {
        if (sections.isEmpty()) {
            LAYOUTS.remove(tabId);
            PLACEMENTS.remove(tabId);
            return;
        }
        LAYOUTS.put(tabId, new Layout(List.copyOf(sections)));
    }

    static void clearLayoutForTest(Identifier tabId) {
        LAYOUTS.remove(tabId);
        PLACEMENTS.remove(tabId);
    }

    static List<Integer> sectionStartIndices(Identifier tabId) {
        Layout layout = LAYOUTS.get(tabId);
        if (layout == null) {
            return List.of();
        }
        return layout.sections().stream().map(SectionStart::itemIndex).toList();
    }

    static List<CreativeTabSection> sectionOrderForTest(Identifier tabId) {
        Layout layout = LAYOUTS.get(tabId);
        if (layout == null) {
            return List.of();
        }
        return layout.sections().stream().map(SectionStart::section).toList();
    }

    private static Layout shiftSections(Layout layout, int shiftAfterIndex) {
        List<SectionStart> updated = new ArrayList<>(layout.sections().size());
        for (SectionStart sectionStart : layout.sections()) {
            int nextIndex = sectionStart.itemIndex() > shiftAfterIndex
                ? sectionStart.itemIndex() + 1
                : sectionStart.itemIndex();
            updated.add(new SectionStart(sectionStart.section(), nextIndex));
        }
        return new Layout(List.copyOf(updated), layout.buildToken());
    }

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

    private record Layout(List<SectionStart> sections, @Nullable WeakReference<Object> buildToken) {
        private Layout(List<SectionStart> sections) {
            this(sections, null);
        }
    }

    record SectionStart(CreativeTabSection section, int itemIndex) {
    }
}
