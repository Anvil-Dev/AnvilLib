package dev.anvilcraft.lib.v2.registrum.util;

import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.OrderedLane;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.PlacementKind;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.ResolvedPlacement;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSections.SectionedModifier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab.TabVisibility;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class CreativeTabSectionsTest {
    private static CreativeTabSection section(String name) {
        return CreativeTabSection.builder(Identifier.fromNamespaceAndPath("test", name))
            .text(Component.literal(name))
            .build();
    }

    private static SectionedModifier<List<String>> emit(@Nullable CreativeTabSection section, String... items) {
        return new SectionedModifier<>(section, list -> list.addAll(List.of(items)));
    }

    private static final class ListLane implements OrderedLane<String, String> {
        private final List<String> entries;
        private final @Nullable Identifier sectionTabId;

        private ListLane(List<String> initial, @Nullable Identifier sectionTabId) {
            this.entries = new ArrayList<>(initial);
            this.sectionTabId = sectionTabId;
        }

        private List<String> entries() {
            return List.copyOf(this.entries);
        }

        @Override
        public @Nullable String findByKey(String key) {
            return this.entries.contains(key) ? key : null;
        }

        @Override
        public @Nullable String findSameEntry(String entry) {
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
        Identifier tabId = Identifier.fromNamespaceAndPath("test", "ordered_sections");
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
                    emit(secEmpty) // emits 0 items
                ),
                items,
                items::size
            );

            Assertions.assertEquals(List.of("U1", "U2", "A1", "A2", "B1", "B2", "E1"), items);
            Assertions.assertEquals(List.of(secA, secB, secExtra), CreativeTabSections.sectionOrderForTest(tabId));
            Assertions.assertEquals(List.of(2, 4, 6), CreativeTabSections.sectionStartIndices(tabId));
        } finally {
            CreativeTabSections.clear(tabId);
        }
    }

    @Test
    void repeatedRebuildsAreIdempotentWithOrdering() {
        Identifier tabId = Identifier.fromNamespaceAndPath("test", "rebuild_tab");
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
            for (int run = 0; run < 3; run++) {
                if (run == 1) {
                    // Simulate CreativeModeTab.buildContents HEAD reset on run 1, and distinct buildToken without clear on run 2.
                    CreativeTabSections.clear(tabId);
                }
                List<String> base = new ArrayList<>();
                CreativeTabSections.populate(
                    tabId,
                    new Object(),
                    true,
                    List.of(secMaterials, secStorage, secTools),
                    modifiers,
                    base,
                    base::size
                );

                ListLane parent = new ListLane(base, tabId);
                ListLane search = new ListLane(base, null);
                CreativeTabOrdering.applyResolved(tabId.toString(), parent, search, placements);

                List<String> expected = List.of("F0", "M1", "M2", "S0", "S1", "S2", "S3", "S4", "T1");
                Assertions.assertEquals(expected, parent.entries(), "run " + run);
                Assertions.assertEquals(expected, search.entries(), "run " + run);
                Assertions.assertEquals(List.of(secMaterials, secStorage, secTools), CreativeTabSections.sectionOrderForTest(tabId), "run " + run);
                Assertions.assertEquals(List.of(1, 3, 8), CreativeTabSections.sectionStartIndices(tabId), "run " + run);
            }
        } finally {
            CreativeTabSections.clear(tabId);
        }
    }

    @Test
    void multipleRegistrumsShareSameBuildTokenAndPreserveLegacyLayout() {
        Identifier tabId = Identifier.fromNamespaceAndPath("test", "shared_tab");
        CreativeTabSection secLegacy = section("legacy");
        CreativeTabSection secMain = section("main");
        CreativeTabSection secAddon = section("addon");

        try {
            // Simulate legacy sectionedDisplayItems already populating 2 items under secLegacy.
            List<String> items = new ArrayList<>(List.of("L1", "L2"));
            CreativeTabSections.setLayoutForTest(tabId, List.of(new CreativeTabSections.SectionStart(secLegacy, 0)));

            Object sharedEventToken = new Object();
            // First registrum has only unsectioned items: must not clobber legacy layout.
            CreativeTabSections.populate(
                tabId,
                sharedEventToken,
                true,
                List.of(),
                List.of(emit(null, "U1")),
                items,
                items::size
            );
            Assertions.assertEquals(List.of(secLegacy), CreativeTabSections.sectionOrderForTest(tabId));
            Assertions.assertEquals(List.of(0), CreativeTabSections.sectionStartIndices(tabId));

            // Second registrum appends secMain, third registrum appends secAddon in the same event.
            CreativeTabSections.populate(
                tabId,
                sharedEventToken,
                true,
                List.of(secMain),
                List.of(emit(secMain, "M1", "M2")),
                items,
                items::size
            );
            CreativeTabSections.populate(
                tabId,
                sharedEventToken,
                true,
                List.of(secAddon),
                List.of(emit(secAddon, "A1")),
                items,
                items::size
            );

            Assertions.assertEquals(List.of("L1", "L2", "U1", "M1", "M2", "A1"), items);
            Assertions.assertEquals(List.of(secLegacy, secMain, secAddon), CreativeTabSections.sectionOrderForTest(tabId));
            Assertions.assertEquals(List.of(0, 3, 5), CreativeTabSections.sectionStartIndices(tabId));
        } finally {
            CreativeTabSections.clear(tabId);
        }
    }

    @Test
    void nonCategoryTabDoesNotRecordSectionLayout() {
        Identifier tabId = Identifier.fromNamespaceAndPath("minecraft", "search");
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
        } finally {
            CreativeTabSections.clear(tabId);
        }
    }
}
