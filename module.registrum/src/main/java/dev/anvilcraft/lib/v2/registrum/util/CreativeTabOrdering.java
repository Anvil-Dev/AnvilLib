/*
 *
 * Original work copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *
 */

package dev.anvilcraft.lib.v2.registrum.util;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Deterministic relative-ordering engine for {@link BuildCreativeModeTabContentsEvent}.
 *
 * <p>Resolves {@link PlacementKind#FIRST}, {@link PlacementKind#BEFORE}, and {@link PlacementKind#AFTER}
 * placements after normal unanchored entries have been populated, supporting:
 * <ul>
 *   <li>Cross-file forward references (an earlier-registered item anchored to a later-registered item)</li>
 *   <li>Chained anchors ({@code C} after {@code B} after {@code A})</li>
 *   <li>Declaration order preservation when multiple items share the same {@code tabAddAfter(X)} or {@code tabAddBefore(X)} anchor</li>
 *   <li>Independent per-visibility lane resolution ({@code PARENT_TAB_ONLY} and {@code SEARCH_TAB_ONLY}) so visibility mismatches
 *   or partial duplicates never leak unhandled NeoForge {@code IllegalArgumentException}s</li>
 *   <li>Synchronized boundary updates for {@link CreativeTabSections} when inserting into parent tab entries</li>
 *   <li>Fail-fast {@link IllegalStateException} if an anchor cannot be resolved in any requested lane or a cyclic dependency occurs</li>
 * </ul>
 */
public final class CreativeTabOrdering {
    /** Relative insertion kind for a creative tab placement rule. */
    public enum PlacementKind {
        /** Insert at the start of the creative tab. */
        FIRST,
        /** Insert immediately before the resolved anchor item. */
        BEFORE,
        /** Insert immediately after the resolved anchor item. */
        AFTER
    }

    /**
     * A deferred relative creative-tab placement rule evaluated during {@link BuildCreativeModeTabContentsEvent}.
     *
     * @param kind          The relative placement kind
     * @param anchor        The anchor item supplier (required when {@code kind != PlacementKind.FIRST})
     * @param stackSupplier Supplier producing the stack to insert
     * @param visibility    The {@link CreativeModeTab.TabVisibility} for the inserted stack
     */
    public record TabPlacement(
        PlacementKind kind,
        @Nullable Supplier<? extends ItemLike> anchor,
        Supplier<ItemStack> stackSupplier,
        CreativeModeTab.TabVisibility visibility
    ) {
        public TabPlacement {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(stackSupplier, "stackSupplier");
            Objects.requireNonNull(visibility, "visibility");
            if (kind != PlacementKind.FIRST && anchor == null) {
                throw new IllegalArgumentException("Anchor supplier is required for " + kind);
            }
        }
    }

    interface OrderedLane<K, E> {
        @Nullable
        E findByKey(K key);

        @Nullable
        E findSameEntry(E entry);

        boolean containsEntry(E entry);

        void insertFirst(E entry);

        void insertBefore(E existingEntry, E newEntry);

        void insertAfter(E existingEntry, E newEntry);
    }

    record ResolvedPlacement<K, E>(
        PlacementKind kind,
        @Nullable K anchorKey,
        K entryKey,
        E entry,
        CreativeModeTab.TabVisibility visibility
    ) {
    }

    private enum LaneOutcome {
        NOT_APPLICABLE,
        INSERTED,
        ALREADY_PRESENT,
        UNRESOLVED
    }

    private CreativeTabOrdering() {
    }

    /**
     * Applies all relative placements for a tab onto {@code event}.
     *
     * <p>Resolves parent and search tab lists independently according to each placement's
     * {@link CreativeModeTab.TabVisibility}, synchronizing {@link CreativeTabSections} boundaries for parent insertions.
     *
     * @param event      The NeoForge creative tab contents event
     * @param placements The ordered list of placement rules registered for this tab
     * @throws IllegalStateException if any placement cannot be resolved due to a missing anchor or cyclic dependency
     */
    public static void apply(BuildCreativeModeTabContentsEvent event, List<TabPlacement> placements) {
        if (placements.isEmpty()) {
            return;
        }
        List<ResolvedPlacement<Item, ItemStack>> resolved = new ArrayList<>(placements.size());
        for (TabPlacement placement : placements) {
            ItemStack stack = placement.stackSupplier().get();
            if (stack.isEmpty()) {
                continue;
            }
            Item anchorItem = placement.anchor() != null ? placement.anchor().get().asItem() : null;
            resolved.add(new ResolvedPlacement<>(
                placement.kind(),
                anchorItem,
                stack.getItem(),
                stack,
                placement.visibility()
            ));
        }
        if (resolved.isEmpty()) {
            return;
        }

        OrderedLane<Item, ItemStack> parentLane = new EventLane(
            event,
            CreativeModeTab.TabVisibility.PARENT_TAB_ONLY,
            true
        );
        OrderedLane<Item, ItemStack> searchLane = new EventLane(
            event,
            CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY,
            false
        );
        applyResolved(event.getTabKey().identifier().toString(), parentLane, searchLane, resolved);
    }

    static <K, E> void applyResolved(
        String tabDescription,
        OrderedLane<K, E> parentLane,
        OrderedLane<K, E> searchLane,
        List<ResolvedPlacement<K, E>> placements
    ) {
        if (placements.isEmpty()) {
            return;
        }

        applyFirsts(parentLane, placements, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
        applyFirsts(searchLane, placements, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY);

        LaneOutcome[] parentOutcomes = applyAnchored(parentLane, placements, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
        LaneOutcome[] searchOutcomes = applyAnchored(searchLane, placements, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY);

        List<String> details = new ArrayList<>();
        for (int i = 0; i < placements.size(); i++) {
            ResolvedPlacement<K, E> placement = placements.get(i);
            if (placement.kind() == PlacementKind.FIRST) {
                continue;
            }
            LaneOutcome parentOutcome = parentOutcomes[i];
            LaneOutcome searchOutcome = searchOutcomes[i];
            boolean hasUnresolved = parentOutcome == LaneOutcome.UNRESOLVED || searchOutcome == LaneOutcome.UNRESOLVED;
            boolean hasInserted = parentOutcome == LaneOutcome.INSERTED || searchOutcome == LaneOutcome.INSERTED;
            if (hasUnresolved && !hasInserted) {
                details.add(
                    placement.kind() + " " + placement.entryKey()
                        + " relative to " + placement.anchorKey()
                        + " (" + placement.visibility() + ")"
                );
            }
        }

        if (!details.isEmpty()) {
            throw new IllegalStateException(
                "Failed to resolve creative tab ordering in tab "
                    + tabDescription
                    + " (missing anchor or cyclic dependency): "
                    + String.join(", ", details)
            );
        }
    }

    private static <K, E> void applyFirsts(
        OrderedLane<K, E> lane,
        List<ResolvedPlacement<K, E>> placements,
        CreativeModeTab.TabVisibility laneVisibility
    ) {
        // Insert FIRST entries in reverse so declaration order [F1, F2] ends up as [F1, F2, ...].
        for (int i = placements.size() - 1; i >= 0; i--) {
            ResolvedPlacement<K, E> placement = placements.get(i);
            if (placement.kind() != PlacementKind.FIRST || !includesLane(placement.visibility(), laneVisibility)) {
                continue;
            }
            if (!lane.containsEntry(placement.entry())) {
                lane.insertFirst(placement.entry());
            }
        }
    }

    private static <K, E> LaneOutcome[] applyAnchored(
        OrderedLane<K, E> lane,
        List<ResolvedPlacement<K, E>> placements,
        CreativeModeTab.TabVisibility laneVisibility
    ) {
        LaneOutcome[] outcomes = new LaneOutcome[placements.size()];
        Arrays.fill(outcomes, LaneOutcome.NOT_APPLICABLE);

        List<Integer> pending = new ArrayList<>();
        for (int i = 0; i < placements.size(); i++) {
            ResolvedPlacement<K, E> placement = placements.get(i);
            if (placement.kind() != PlacementKind.FIRST && includesLane(placement.visibility(), laneVisibility)) {
                pending.add(i);
                outcomes[i] = LaneOutcome.UNRESOLVED;
            }
        }
        if (pending.isEmpty()) {
            return outcomes;
        }

        Map<K, E> afterTail = new HashMap<>();
        boolean progress = true;
        while (progress && !pending.isEmpty()) {
            progress = false;
            Iterator<Integer> iterator = pending.iterator();
            while (iterator.hasNext()) {
                int index = iterator.next();
                ResolvedPlacement<K, E> placement = placements.get(index);
                if (lane.containsEntry(placement.entry())) {
                    outcomes[index] = LaneOutcome.ALREADY_PRESENT;
                    iterator.remove();
                    continue;
                }
                K anchorKey = placement.anchorKey();
                if (anchorKey == null) {
                    iterator.remove();
                    continue;
                }
                E matched = findAnchor(lane, placement.kind(), anchorKey, afterTail);
                if (matched == null) {
                    continue;
                }
                if (placement.kind() == PlacementKind.BEFORE) {
                    lane.insertBefore(matched, placement.entry());
                } else {
                    lane.insertAfter(matched, placement.entry());
                    afterTail.put(anchorKey, placement.entry());
                }
                outcomes[index] = LaneOutcome.INSERTED;
                iterator.remove();
                progress = true;
            }
        }
        return outcomes;
    }

    private static <K, E> @Nullable E findAnchor(
        OrderedLane<K, E> lane,
        PlacementKind kind,
        K anchorKey,
        Map<K, E> afterTail
    ) {
        if (kind == PlacementKind.AFTER) {
            E tail = afterTail.get(anchorKey);
            if (tail != null) {
                E matchedTail = lane.findSameEntry(tail);
                if (matchedTail != null) {
                    return matchedTail;
                }
            }
        }
        return lane.findByKey(anchorKey);
    }

    private static boolean includesLane(
        CreativeModeTab.TabVisibility placementVisibility,
        CreativeModeTab.TabVisibility laneVisibility
    ) {
        return placementVisibility == CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            || placementVisibility == laneVisibility;
    }

    private static final class EventLane implements OrderedLane<Item, ItemStack> {
        private final BuildCreativeModeTabContentsEvent event;
        private final CreativeModeTab.TabVisibility laneVisibility;
        private final boolean trackSections;

        private EventLane(
            BuildCreativeModeTabContentsEvent event,
            CreativeModeTab.TabVisibility laneVisibility,
            boolean trackSections
        ) {
            this.event = event;
            this.laneVisibility = laneVisibility;
            this.trackSections = trackSections;
        }

        private Iterable<ItemStack> entries() {
            return this.laneVisibility == CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY
                ? this.event.getSearchEntries()
                : this.event.getParentEntries();
        }

        @Override
        public @Nullable ItemStack findByKey(Item key) {
            ItemStack defaultStack = key.getDefaultInstance();
            ItemStack itemFallback = null;
            for (ItemStack existing : this.entries()) {
                if (ItemStack.isSameItemSameComponents(existing, defaultStack)) {
                    return existing;
                }
                if (itemFallback == null && existing.is(key)) {
                    itemFallback = existing;
                }
            }
            return itemFallback;
        }

        @Override
        public @Nullable ItemStack findSameEntry(ItemStack entry) {
            for (ItemStack existing : this.entries()) {
                if (ItemStack.isSameItemSameComponents(existing, entry)) {
                    return existing;
                }
            }
            return null;
        }

        @Override
        public boolean containsEntry(ItemStack entry) {
            return this.findSameEntry(entry) != null;
        }

        @Override
        public void insertFirst(ItemStack entry) {
            this.event.insertFirst(entry, this.laneVisibility);
            if (this.trackSections && entry.isItemEnabled(this.event.getFlags())) {
                CreativeTabSections.onParentInsertFirst(this.event.getTabKey().identifier());
            }
        }

        @Override
        public void insertBefore(ItemStack existingEntry, ItemStack newEntry) {
            int anchorIndex = this.trackSections ? this.indexOfEnabled(existingEntry) : Integer.MIN_VALUE;
            this.event.insertBefore(existingEntry, newEntry, this.laneVisibility);
            if (this.trackSections && newEntry.isItemEnabled(this.event.getFlags()) && anchorIndex != Integer.MIN_VALUE) {
                CreativeTabSections.onParentInsertRelativeTo(this.event.getTabKey().identifier(), anchorIndex);
            }
        }

        @Override
        public void insertAfter(ItemStack existingEntry, ItemStack newEntry) {
            int anchorIndex = this.trackSections ? this.indexOfEnabled(existingEntry) : Integer.MIN_VALUE;
            this.event.insertAfter(existingEntry, newEntry, this.laneVisibility);
            if (this.trackSections && newEntry.isItemEnabled(this.event.getFlags()) && anchorIndex != Integer.MIN_VALUE) {
                CreativeTabSections.onParentInsertRelativeTo(this.event.getTabKey().identifier(), anchorIndex);
            }
        }

        private int indexOfEnabled(ItemStack target) {
            int enabledIndex = 0;
            for (ItemStack existing : this.entries()) {
                boolean enabled = existing.isItemEnabled(this.event.getFlags());
                if (existing == target || ItemStack.isSameItemSameComponents(existing, target)) {
                    return enabled ? enabledIndex : enabledIndex - 1;
                }
                if (enabled) {
                    enabledIndex++;
                }
            }
            return Integer.MIN_VALUE;
        }
    }
}
