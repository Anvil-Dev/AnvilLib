package dev.anvilcraft.lib.v2.registrum.util;

import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.OrderedLane;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.PlacementKind;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.ResolvedPlacement;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSections.ArrangedResult;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSections.PlacedSection;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSections.SectionSpan;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSections.SectionedModifier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab.TabVisibility;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nullable;

class CreativeTabSectionsTest {
    private static final String EMPTY = "";

    private static CreativeTabSection section(String name) {
        return CreativeTabSection.builder(ResourceLocation.fromNamespaceAndPath("test", name))
            .text(Component.literal(name))
            .build();
    }

    private static SectionedModifier<List<String>> emit(@Nullable CreativeTabSection section, String... items) {
        return new SectionedModifier<>(section, list -> list.addAll(List.of(items)));
    }

    private static List<String> placedOrder(ArrangedResult<String> result) {
        return result.placedSections().stream()
            .map(placed -> placed.section().bannerTexture().getPath())
            .toList();
    }

    private static List<String> sectionSlice(ArrangedResult<String> result, int placedIdx) {
        PlacedSection current = result.placedSections().get(placedIdx);
        int start = current.itemIndex() + current.section().bannerLength();
        int end = placedIdx + 1 < result.placedSections().size()
            ? result.placedSections().get(placedIdx + 1).itemIndex()
            : result.items().size();
        List<String> slice = new ArrayList<>();
        for (int i = start; i < end; i++) {
            String value = result.items().get(i);
            if (!value.equals(EMPTY)) {
                slice.add(value);
            }
        }
        return slice;
    }

    private static final class ListLane implements OrderedLane<String, String> {
        private final List<String> entries;
        @Nullable
        private final ResourceLocation sectionTabId;

        private ListLane(List<String> initial, @Nullable ResourceLocation sectionTabId) {
            this.entries = new ArrayList<>(initial);
            this.sectionTabId = sectionTabId;
        }

        private List<String> entries() {
            return List.copyOf(this.entries);
        }

        @Override
        @Nullable
        public String findByKey(String key) {
            return this.entries.contains(key) ? key : null;
        }

        @Override
        @Nullable
        public String findSameEntry(String entry) {
            return this.entries.contains(entry) ? entry : null;
        }

        @Override
        public boolean containsEntry(String entry) {
            return this.entries.contains(entry);
        }

        @Override
        public void insertFirst(String entry) {
            this.entries.addFirst(entry);
            if (this.sectionTabId != null) {
                CreativeTabSections.onParentInsertFirst(this.sectionTabId);
            }
        }

        @Override
        public void insertBefore(String existingEntry, String newEntry) {
            int index = this.entries.indexOf(existingEntry);
            this.entries.add(index, newEntry);
            if (this.sectionTabId != null) {
                CreativeTabSections.onParentInsertRelativeTo(this.sectionTabId, index);
            }
        }

        @Override
        public void insertAfter(String existingEntry, String newEntry) {
            int index = this.entries.indexOf(existingEntry);
            this.entries.add(index + 1, newEntry);
            if (this.sectionTabId != null) {
                CreativeTabSections.onParentInsertRelativeTo(this.sectionTabId, index);
            }
        }
    }

    @Test
    void populateOrdersUnsectionedDeclaredAndUndeclaredSections() {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath("test", "ordered_sections");
        CreativeTabSection secA = section("a");
        CreativeTabSection secB = section("b");
        CreativeTabSection secEmpty = section("empty");
        CreativeTabSection secExtra = section("extra");

        try {
            List<String> items = new ArrayList<>();
            CreativeTabSections.populate(
                tabId,
                new Object(),
                true,
                List.of(secA, secEmpty, secB),
                List.of(
                    emit(secB, "B1"),
                    emit(secExtra, "E1"),
                    emit(null, "U1"),
                    emit(secA, "A1"),
                    emit(secB, "B2"),
                    emit(null, "U2"),
                    emit(secA, "A2"),
                    emit(secEmpty)
                ),
                items,
                items::size
            );

            Assertions.assertEquals(List.of("U1", "U2", "A1", "A2", "B1", "B2", "E1"), items);
            Assertions.assertEquals(List.of(secA, secB, secExtra), CreativeTabSections.sectionOrderForTest(tabId));
            Assertions.assertEquals(List.of(2, 4, 6), CreativeTabSections.sectionStartIndices(tabId));

            ArrangedResult<String> arranged = CreativeTabSections.arrangeForTest(tabId, items, list -> list, EMPTY);
            Assertions.assertEquals(List.of("a", "b", "extra"), placedOrder(arranged));
            Assertions.assertEquals(9, arranged.placedSections().get(0).itemIndex());
            Assertions.assertEquals(List.of("U1", "U2"), arranged.items().subList(0, 2));
            Assertions.assertEquals(List.of("A1", "A2"), sectionSlice(arranged, 0));
            Assertions.assertEquals(List.of("B1", "B2"), sectionSlice(arranged, 1));
            Assertions.assertEquals(List.of("E1"), sectionSlice(arranged, 2));
        } finally {
            CreativeTabSections.clear(tabId);
            CreativeTabSections.clearDeclaredSectionsForTest(tabId);
        }
    }

    @Test
    void repeatedRebuildsAreIdempotentWithOrdering() {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath("test", "rebuild_tab");
        CreativeTabSection secMaterials = section("materials");
        CreativeTabSection secStorage = section("storage");
        CreativeTabSection secTools = section("tools");

        List<SectionedModifier<List<String>>> modifiers = List.of(
            emit(secMaterials, "M1", "M2"),
            emit(secStorage, "S1", "S2"),
            emit(secTools, "T1")
        );
        List<ResolvedPlacement<String, String>> placements = List.of(
            new ResolvedPlacement<>(PlacementKind.FIRST, null, "F0", "F0", TabVisibility.PARENT_AND_SEARCH_TABS),
            new ResolvedPlacement<>(PlacementKind.BEFORE, "S1", "S0", "S0", TabVisibility.PARENT_AND_SEARCH_TABS),
            new ResolvedPlacement<>(PlacementKind.AFTER, "S2", "S3", "S3", TabVisibility.PARENT_AND_SEARCH_TABS),
            new ResolvedPlacement<>(PlacementKind.AFTER, "S3", "S4", "S4", TabVisibility.PARENT_AND_SEARCH_TABS)
        );

        try {
            CreativeTabSections.registerDeclaredSections(tabId, List.of(secMaterials, secStorage, secTools));
            for (int run = 0; run < 3; run++) {
                if (run == 1) {
                    // 第 2 轮模拟 buildContents 开头清理布局，第 3 轮验证不同 buildToken 覆盖旧布局。
                    CreativeTabSections.clear(tabId);
                    Assertions.assertTrue(CreativeTabSections.placedSections(tabId).isEmpty());
                }
                List<String> base = new ArrayList<>();
                CreativeTabSections.populate(
                    tabId,
                    new Object(),
                    true,
                    CreativeTabSections.declaredSections(tabId),
                    modifiers,
                    base,
                    base::size
                );

                ListLane parent = new ListLane(base, tabId);
                ListLane search = new ListLane(base, null);
                CreativeTabOrdering.applyResolved(tabId.toString(), parent, search, placements);

                List<String> expected = List.of("F0", "M1", "M2", "S0", "S1", "S2", "S3", "S4", "T1");
                List<CreativeTabSection> expectedOrder = List.of(secMaterials, secStorage, secTools);
                Assertions.assertEquals(expected, parent.entries(), "run " + run);
                Assertions.assertEquals(expected, search.entries(), "run " + run);
                Assertions.assertEquals(expectedOrder, CreativeTabSections.sectionOrderForTest(tabId), "run " + run);
                Assertions.assertEquals(List.of(1, 3, 8), CreativeTabSections.sectionStartIndices(tabId), "run " + run);

                ArrangedResult<String> arranged = CreativeTabSections.arrangeForTest(
                    tabId,
                    parent.entries(),
                    list -> list,
                    EMPTY
                );
                Assertions.assertEquals(List.of("materials", "storage", "tools"), placedOrder(arranged), "run " + run);
                Assertions.assertEquals(List.of("M1", "M2"), sectionSlice(arranged, 0), "run " + run);
                Assertions.assertEquals(List.of("S0", "S1", "S2", "S3", "S4"), sectionSlice(arranged, 1), "run " + run);
                Assertions.assertEquals(List.of("T1"), sectionSlice(arranged, 2), "run " + run);
                Assertions.assertEquals(3, CreativeTabSections.placedSections(tabId).size(), "run " + run);
            }
        } finally {
            CreativeTabSections.clear(tabId);
            CreativeTabSections.clearDeclaredSectionsForTest(tabId);
        }
    }

    @Test
    void multipleRegistrumsMergeDuplicateSectionsIsolateUnsectionedAndShareDeclaredOrder() {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath("test", "shared_tab");
        CreativeTabSection secA = section("a");
        CreativeTabSection secB = section("b");
        CreativeTabSection secC = section("c");
        CreativeTabSection secExtra = section("extra");

        try {
            CreativeTabSections.registerDeclaredSections(tabId, List.of(secA, secB, secC));
            // 模拟旧版 sectionedDisplayItems 已写入 secA 与 secC。
            List<String> items = new ArrayList<>(List.of("A1", "C1"));
            CreativeTabSections.setSpansForTest(
                tabId,
                List.of(
                    new SectionSpan(secA, 0, 1),
                    new SectionSpan(secC, 1, 2)
                )
            );

            Object sharedEventToken = new Object();
            // 首个 Registrum 仅有无分区条目，不应覆盖旧布局，也不应并入前一个分区。
            CreativeTabSections.populate(
                tabId,
                sharedEventToken,
                true,
                List.of(),
                List.of(emit(null, "U1")),
                items,
                items::size
            );
            // 第二个 Registrum 未传局部声明顺序，应复用全局声明顺序并合并同名分区。
            CreativeTabSections.populate(
                tabId,
                sharedEventToken,
                true,
                List.of(),
                List.of(
                    emit(secC, "C2"),
                    emit(secA, "A2"),
                    emit(secB, "B1"),
                    emit(secExtra, "E1")
                ),
                items,
                items::size
            );

            ArrangedResult<String> arranged = CreativeTabSections.arrangeForTest(tabId, items, list -> list, EMPTY);
            Assertions.assertEquals(List.of("a", "b", "c", "extra"), placedOrder(arranged));
            Assertions.assertEquals("U1", arranged.items().getFirst());
            Assertions.assertEquals(9, arranged.placedSections().getFirst().itemIndex());
            Assertions.assertEquals(List.of("A1", "A2"), sectionSlice(arranged, 0));
            Assertions.assertEquals(List.of("B1"), sectionSlice(arranged, 1));
            Assertions.assertEquals(List.of("C1", "C2"), sectionSlice(arranged, 2));
            Assertions.assertEquals(List.of("E1"), sectionSlice(arranged, 3));
        } finally {
            CreativeTabSections.clear(tabId);
            CreativeTabSections.clearDeclaredSectionsForTest(tabId);
        }
    }

    @Test
    void disabledItemsDoNotShiftSectionIndicesOrCreateEmptySections() {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath("test", "feature_filter_tab");
        CreativeTabSection secA = section("a");
        CreativeTabSection secDisabled = section("disabled");
        CreativeTabSection secB = section("b");

        try {
            List<String> rawParentEntries = new ArrayList<>();
            int[] enabledCount = {0};
            java.util.function.Consumer<String> accept = entry -> {
                rawParentEntries.add(entry);
                if (entry.startsWith("E:")) {
                    enabledCount[0]++;
                }
            };

            CreativeTabSections.populate(
                tabId,
                new Object(),
                true,
                List.of(secA, secDisabled, secB),
                List.of(
                    new SectionedModifier<>(null, out -> {
                        out.accept("D:U0");
                        out.accept("E:U1");
                    }),
                    new SectionedModifier<>(secA, out -> {
                        out.accept("E:A1");
                        out.accept("D:A2");
                    }),
                    new SectionedModifier<>(secDisabled, out -> out.accept("D:X1")),
                    new SectionedModifier<>(secB, out -> {
                        out.accept("D:B0");
                        out.accept("E:B1");
                    })
                ),
                accept,
                () -> enabledCount[0]
            );

            List<String> enabledDisplayItems = rawParentEntries.stream()
                .filter(entry -> entry.startsWith("E:"))
                .toList();
            Assertions.assertEquals(List.of(secA, secB), CreativeTabSections.sectionOrderForTest(tabId));
            Assertions.assertEquals(List.of(1, 2), CreativeTabSections.sectionStartIndices(tabId));

            ArrangedResult<String> arranged = CreativeTabSections.arrangeForTest(
                tabId,
                enabledDisplayItems,
                list -> list,
                EMPTY
            );
            Assertions.assertEquals(List.of("a", "b"), placedOrder(arranged));
            Assertions.assertEquals("E:U1", arranged.items().getFirst());
            Assertions.assertEquals(List.of("E:A1"), sectionSlice(arranged, 0));
            Assertions.assertEquals(List.of("E:B1"), sectionSlice(arranged, 1));
        } finally {
            CreativeTabSections.clear(tabId);
            CreativeTabSections.clearDeclaredSectionsForTest(tabId);
        }
    }

    @Test
    void arrangeFoldsVariantsPerSectionWithoutMergingAcrossBanners() {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath("test", "fold_tab");
        CreativeTabSection secA = section("a");
        CreativeTabSection secB = section("b");
        Function<List<String>, Collection<String>> folder = list -> {
            List<String> folded = new ArrayList<>();
            for (String item : list) {
                String base = item.contains("_") ? item.substring(0, item.indexOf('_')) : item;
                if (!folded.contains(base)) {
                    folded.add(base);
                }
            }
            return folded;
        };

        try {
            CreativeTabSections.setSpansForTest(
                tabId,
                List.of(
                    new SectionSpan(secA, 0, 2),
                    new SectionSpan(secB, 2, 4)
                )
            );
            ArrangedResult<String> arranged = CreativeTabSections.arrangeForTest(
                tabId,
                List.of("plank_1", "plank_2", "plank_3", "stone_1"),
                folder,
                EMPTY
            );
            Assertions.assertEquals(List.of("a", "b"), placedOrder(arranged));
            Assertions.assertEquals(List.of("plank"), sectionSlice(arranged, 0));
            Assertions.assertEquals(List.of("plank", "stone"), sectionSlice(arranged, 1));
        } finally {
            CreativeTabSections.clear(tabId);
        }
    }

    @Test
    void nonCategoryTabDoesNotRecordSectionLayout() {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath("minecraft", "search");
        CreativeTabSection secA = section("a");

        try {
            List<String> items = new ArrayList<>();
            CreativeTabSections.populate(
                tabId,
                new Object(),
                false,
                List.of(secA),
                List.of(emit(secA, "A1")),
                items,
                items::size
            );

            Assertions.assertEquals(List.of("A1"), items);
            Assertions.assertFalse(CreativeTabSections.hasSections(tabId));
            ArrangedResult<String> arranged = CreativeTabSections.arrangeForTest(tabId, items, list -> list, EMPTY);
            Assertions.assertEquals(List.of("A1"), arranged.items());
            Assertions.assertTrue(arranged.placedSections().isEmpty());
        } finally {
            CreativeTabSections.clear(tabId);
            CreativeTabSections.clearDeclaredSectionsForTest(tabId);
        }
    }
}
