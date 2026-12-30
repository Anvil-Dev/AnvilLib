package dev.anvilcraft.lib.v2.registrum.util;

import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.OrderedLane;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.PlacementKind;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering.ResolvedPlacement;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab.TabVisibility;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

class CreativeTabOrderingTest {
    private static final class ListLane implements OrderedLane<String, String> {
        private final List<String> entries;
        @Nullable
        private final ResourceLocation sectionTabId;

        private ListLane(List<String> initial) {
            this(initial, null);
        }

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
            if (this.entries.contains(entry)) {
                throw new IllegalArgumentException("Duplicate entry: " + entry);
            }
            this.entries.addFirst(entry);
            if (this.sectionTabId != null) {
                CreativeTabSections.onParentInsertFirst(this.sectionTabId);
            }
        }

        @Override
        public void insertBefore(String existingEntry, String newEntry) {
            int index = this.entries.indexOf(existingEntry);
            if (index < 0) {
                throw new IllegalArgumentException("Missing anchor: " + existingEntry);
            }
            if (this.entries.contains(newEntry)) {
                throw new IllegalArgumentException("Duplicate entry: " + newEntry);
            }
            this.entries.add(index, newEntry);
            if (this.sectionTabId != null) {
                CreativeTabSections.onParentInsertRelativeTo(this.sectionTabId, index);
            }
        }

        @Override
        public void insertAfter(String existingEntry, String newEntry) {
            int index = this.entries.indexOf(existingEntry);
            if (index < 0) {
                throw new IllegalArgumentException("Missing anchor: " + existingEntry);
            }
            if (this.entries.contains(newEntry)) {
                throw new IllegalArgumentException("Duplicate entry: " + newEntry);
            }
            this.entries.add(index + 1, newEntry);
            if (this.sectionTabId != null) {
                CreativeTabSections.onParentInsertRelativeTo(this.sectionTabId, index);
            }
        }
    }

    private static ResolvedPlacement<String, String> first(String entry, TabVisibility visibility) {
        return new ResolvedPlacement<>(PlacementKind.FIRST, null, entry, entry, visibility);
    }

    private static ResolvedPlacement<String, String> before(String anchor, String entry, TabVisibility visibility) {
        return new ResolvedPlacement<>(PlacementKind.BEFORE, anchor, entry, entry, visibility);
    }

    private static ResolvedPlacement<String, String> after(String anchor, String entry, TabVisibility visibility) {
        return new ResolvedPlacement<>(PlacementKind.AFTER, anchor, entry, entry, visibility);
    }

    @Test
    void firstPlacementsPreserveDeclarationOrder() {
        ListLane parent = new ListLane(List.of("A", "B"));
        ListLane search = new ListLane(List.of("A", "B"));

        CreativeTabOrdering.applyResolved(
            "test:tab",
            parent,
            search,
            List.of(
                first("F1", TabVisibility.PARENT_AND_SEARCH_TABS),
                first("F2", TabVisibility.PARENT_AND_SEARCH_TABS)
            )
        );

        Assertions.assertEquals(List.of("F1", "F2", "A", "B"), parent.entries());
        Assertions.assertEquals(List.of("F1", "F2", "A", "B"), search.entries());
    }

    @Test
    void beforeAndAfterPreserveDeclarationOrderForSameAnchor() {
        ListLane parent = new ListLane(List.of("A", "B", "C"));
        ListLane search = new ListLane(List.of("A", "B", "C"));

        CreativeTabOrdering.applyResolved(
            "test:tab",
            parent,
            search,
            List.of(
                before("B", "X1", TabVisibility.PARENT_AND_SEARCH_TABS),
                before("B", "X2", TabVisibility.PARENT_AND_SEARCH_TABS),
                after("B", "Y1", TabVisibility.PARENT_AND_SEARCH_TABS),
                after("B", "Y2", TabVisibility.PARENT_AND_SEARCH_TABS)
            )
        );

        Assertions.assertEquals(List.of("A", "X1", "X2", "B", "Y1", "Y2", "C"), parent.entries());
        Assertions.assertEquals(List.of("A", "X1", "X2", "B", "Y1", "Y2", "C"), search.entries());
    }

    @Test
    void forwardReferencesAndChainedAnchorsResolve() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of("A"));

        CreativeTabOrdering.applyResolved(
            "test:tab",
            parent,
            search,
            List.of(
                after("C", "D", TabVisibility.PARENT_AND_SEARCH_TABS),
                after("B", "C", TabVisibility.PARENT_AND_SEARCH_TABS),
                after("A", "B", TabVisibility.PARENT_AND_SEARCH_TABS),
                before("Y", "X", TabVisibility.PARENT_AND_SEARCH_TABS),
                before("A", "Y", TabVisibility.PARENT_AND_SEARCH_TABS),
                after("F1", "F1_NEXT", TabVisibility.PARENT_AND_SEARCH_TABS),
                first("F1", TabVisibility.PARENT_AND_SEARCH_TABS)
            )
        );

        Assertions.assertEquals(List.of("F1", "F1_NEXT", "X", "Y", "A", "B", "C", "D"), parent.entries());
        Assertions.assertEquals(List.of("F1", "F1_NEXT", "X", "Y", "A", "B", "C", "D"), search.entries());
    }

    @Test
    void missingAnchorThrowsIllegalStateExceptionWithDetails() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of("A"));

        IllegalStateException ex = Assertions.assertThrows(
            IllegalStateException.class,
            () -> CreativeTabOrdering.applyResolved(
                "test:missing_tab",
                parent,
                search,
                List.of(after("NO_SUCH_ITEM", "B", TabVisibility.PARENT_AND_SEARCH_TABS))
            )
        );

        Assertions.assertTrue(ex.getMessage().contains("test:missing_tab"));
        Assertions.assertTrue(ex.getMessage().contains("AFTER B relative to NO_SUCH_ITEM"));
    }

    @Test
    void cyclicDependencyThrowsIllegalStateException() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of("A"));

        IllegalStateException ex = Assertions.assertThrows(
            IllegalStateException.class,
            () -> CreativeTabOrdering.applyResolved(
                "test:cycle_tab",
                parent,
                search,
                List.of(
                    after("Y", "X", TabVisibility.PARENT_AND_SEARCH_TABS),
                    after("X", "Y", TabVisibility.PARENT_AND_SEARCH_TABS)
                )
            )
        );

        Assertions.assertTrue(ex.getMessage().contains("AFTER X relative to Y"));
        Assertions.assertTrue(ex.getMessage().contains("AFTER Y relative to X"));
    }

    @Test
    void singleLaneVisibilitiesStayIsolated() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of("A"));

        CreativeTabOrdering.applyResolved(
            "test:tab",
            parent,
            search,
            List.of(
                after("A", "P_ONLY", TabVisibility.PARENT_TAB_ONLY),
                before("A", "S_ONLY", TabVisibility.SEARCH_TAB_ONLY),
                first("F_PARENT", TabVisibility.PARENT_TAB_ONLY),
                first("F_SEARCH", TabVisibility.SEARCH_TAB_ONLY)
            )
        );

        Assertions.assertEquals(List.of("F_PARENT", "A", "P_ONLY"), parent.entries());
        Assertions.assertEquals(List.of("F_SEARCH", "S_ONLY", "A"), search.entries());
    }

    @Test
    void parentOnlyAnchorResolvesWithoutThrowingForDefaultVisibility() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of());

        CreativeTabOrdering.applyResolved(
            "test:tab",
            parent,
            search,
            List.of(
                after("A", "B", TabVisibility.PARENT_AND_SEARCH_TABS),
                after("B", "C", TabVisibility.PARENT_AND_SEARCH_TABS)
            )
        );

        Assertions.assertEquals(List.of("A", "B", "C"), parent.entries());
        Assertions.assertEquals(List.of(), search.entries());
    }

    @Test
    void searchOnlyAnchorResolvesWithoutThrowingForDefaultVisibility() {
        ListLane parent = new ListLane(List.of());
        ListLane search = new ListLane(List.of("A"));

        CreativeTabOrdering.applyResolved(
            "test:tab",
            parent,
            search,
            List.of(after("A", "B", TabVisibility.PARENT_AND_SEARCH_TABS))
        );

        Assertions.assertEquals(List.of(), parent.entries());
        Assertions.assertEquals(List.of("A", "B"), search.entries());
    }

    @Test
    void explicitSearchOnlyPlacementFailsWhenAnchorOnlyInParent() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of());

        Assertions.assertThrows(
            IllegalStateException.class,
            () -> CreativeTabOrdering.applyResolved(
                "test:tab",
                parent,
                search,
                List.of(after("A", "B", TabVisibility.SEARCH_TAB_ONLY))
            )
        );
    }

    @Test
    void partialDuplicateSkipsAlreadyPopulatedLaneWithoutThrowing() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of("A", "B", "F"));

        CreativeTabOrdering.applyResolved(
            "test:tab",
            parent,
            search,
            List.of(
                first("F", TabVisibility.PARENT_AND_SEARCH_TABS),
                after("A", "B", TabVisibility.PARENT_AND_SEARCH_TABS)
            )
        );

        Assertions.assertEquals(List.of("F", "A", "B"), parent.entries());
        Assertions.assertEquals(List.of("A", "B", "F"), search.entries());
    }

    @Test
    void duplicateInOneLaneStillFailsWhenAnchorMissingInOtherLane() {
        ListLane parent = new ListLane(List.of("A"));
        ListLane search = new ListLane(List.of("A", "B"));

        Assertions.assertThrows(
            IllegalStateException.class,
            () -> CreativeTabOrdering.applyResolved(
                "test:tab",
                parent,
                search,
                List.of(after("MISSING", "B", TabVisibility.PARENT_AND_SEARCH_TABS))
            )
        );
    }

    @Test
    void sectionBoundariesStaySynchronizedWithParentInsertions() {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath("test", "sectioned_tab");
        CreativeTabSection secA = CreativeTabSection.builder(ResourceLocation.fromNamespaceAndPath("test", "a"))
            .text(Component.literal("A"))
            .build();
        CreativeTabSection secB = CreativeTabSection.builder(ResourceLocation.fromNamespaceAndPath("test", "b"))
            .text(Component.literal("B"))
            .build();
        CreativeTabSection secC = CreativeTabSection.builder(ResourceLocation.fromNamespaceAndPath("test", "c"))
            .text(Component.literal("C"))
            .build();

        CreativeTabSections.setLayoutForTest(
            tabId,
            List.of(
                new CreativeTabSections.SectionStart(secA, 0),
                new CreativeTabSections.SectionStart(secB, 2),
                new CreativeTabSections.SectionStart(secC, 4)
            )
        );
        try {
            ListLane parent = new ListLane(List.of("A1", "A2", "B1", "B2", "C1", "C2"), tabId);
            ListLane search = new ListLane(List.of("A1", "A2", "B1", "B2", "C1", "C2"));

            CreativeTabOrdering.applyResolved(
                tabId.toString(),
                parent,
                search,
                List.of(
                    first("F1", TabVisibility.PARENT_AND_SEARCH_TABS),
                    before("A1", "A0", TabVisibility.PARENT_AND_SEARCH_TABS),
                    after("A2", "A3", TabVisibility.PARENT_AND_SEARCH_TABS),
                    before("B1", "B0", TabVisibility.PARENT_AND_SEARCH_TABS),
                    after("B1", "B1_5", TabVisibility.PARENT_AND_SEARCH_TABS),
                    after("B2", "B3", TabVisibility.PARENT_AND_SEARCH_TABS),
                    after("A1", "SEARCH_ONLY_ITEM", TabVisibility.SEARCH_TAB_ONLY)
                )
            );

            List<String> expectedParent = List.of("F1", "A0", "A1", "A2", "A3", "B0", "B1", "B1_5", "B2", "B3", "C1", "C2");
            Assertions.assertEquals(expectedParent, parent.entries());
            Assertions.assertEquals(List.of(1, 5, 10), CreativeTabSections.sectionStartIndices(tabId));

            List<Integer> starts = CreativeTabSections.sectionStartIndices(tabId);
            Assertions.assertEquals(List.of("F1"), expectedParent.subList(0, starts.get(0)));
            Assertions.assertEquals(List.of("A0", "A1", "A2", "A3"), expectedParent.subList(starts.get(0), starts.get(1)));
            Assertions.assertEquals(List.of("B0", "B1", "B1_5", "B2", "B3"), expectedParent.subList(starts.get(1), starts.get(2)));
            Assertions.assertEquals(List.of("C1", "C2"), expectedParent.subList(starts.get(2), expectedParent.size()));
        } finally {
            CreativeTabSections.clearLayoutForTest(tabId);
        }
    }
}
