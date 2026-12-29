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
import java.util.HashMap;
import java.util.IdentityHashMap;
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
 *   <li>Fail-fast {@link IllegalStateException} if an anchor never appears or a cyclic dependency prevents resolution</li>
 * </ul>
 */
public final class CreativeTabOrdering {
    /**
     * Relative insertion kind for a creative tab placement rule.
     */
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

    /**
     * Minimal abstraction over a creative tab entry list so ordering logic can be tested
     * without constructing a live {@link BuildCreativeModeTabContentsEvent}.
     *
     * @param <K> Key type used to identify anchors and entries
     * @param <E> Entry type stored in the ordered sink
     */
    public interface OrderedSink<K, E> {
        /**
         * Finds an existing entry matching {@code key}, or {@code null} if not present.
         *
         * @param key The lookup key
         * @return The matching entry, or {@code null}
         */
        @Nullable
        E findByKey(K key);

        /**
         * Returns whether {@code entry} is already present in this sink.
         *
         * @param entry The entry to check
         * @return {@code true} if already present
         */
        boolean containsEntry(E entry);

        /**
         * Inserts {@code entry} at the beginning of this sink.
         *
         * @param entry The entry to insert
         */
        void insertFirst(E entry);

        /**
         * Inserts {@code newEntry} immediately before {@code existingEntry}.
         *
         * @param existingEntry The existing anchor entry
         * @param newEntry      The entry to insert
         */
        void insertBefore(E existingEntry, E newEntry);

        /**
         * Inserts {@code newEntry} immediately after {@code existingEntry}.
         *
         * @param existingEntry The existing anchor entry
         * @param newEntry      The entry to insert
         */
        void insertAfter(E existingEntry, E newEntry);
    }

    /**
     * Generic placement descriptor used by {@link #applyGeneric(OrderedSink, List)}.
     *
     * @param <K>       Key type used to identify anchors and entries
     * @param <E>       Entry type stored in the sink
     * @param kind      The relative placement kind
     * @param anchorKey The anchor key (may be {@code null} for {@link PlacementKind#FIRST})
     * @param entryKey  The key identifying this entry
     * @param entry     The entry value to insert
     */
    public record GenericPlacement<K, E>(
        PlacementKind kind,
        @Nullable K anchorKey,
        K entryKey,
        E entry
    ) {
    }

    private CreativeTabOrdering() {
    }

    /**
     * Applies all relative placements for a tab onto {@code event}.
     *
     * @param event      The NeoForge creative tab contents event
     * @param placements The ordered list of placement rules registered for this tab
     * @throws IllegalStateException if any placement cannot be resolved due to a missing anchor or cyclic dependency
     */
    public static void apply(BuildCreativeModeTabContentsEvent event, List<TabPlacement> placements) {
        if (placements.isEmpty()) {
            return;
        }
        List<TabPlacement> firsts = new ArrayList<>();
        List<TabPlacement> anchored = new ArrayList<>();
        for (TabPlacement placement : placements) {
            if (placement.kind() == PlacementKind.FIRST) {
                firsts.add(placement);
            } else {
                anchored.add(placement);
            }
        }

        // Insert FIRST entries in reverse so declaration order [F1, F2] ends up as [F1, F2, ...].
        for (int i = firsts.size() - 1; i >= 0; i--) {
            TabPlacement placement = firsts.get(i);
            ItemStack stack = placement.stackSupplier().get();
            if (stack.isEmpty() || containsInTab(event, stack, placement.visibility())) {
                continue;
            }
            event.insertFirst(stack, placement.visibility());
        }

        if (anchored.isEmpty()) {
            return;
        }

        List<TabPlacement> pending = new ArrayList<>(anchored);
        Map<Item, ItemStack> afterTail = new IdentityHashMap<>();

        boolean progress = true;
        while (progress && !pending.isEmpty()) {
            progress = false;
            Iterator<TabPlacement> iterator = pending.iterator();
            while (iterator.hasNext()) {
                TabPlacement placement = iterator.next();
                ItemStack newStack = placement.stackSupplier().get();
                if (newStack.isEmpty() || containsInTab(event, newStack, placement.visibility())) {
                    iterator.remove();
                    continue;
                }
                Supplier<? extends ItemLike> anchorSupplier = placement.anchor();
                if (anchorSupplier == null) {
                    iterator.remove();
                    continue;
                }
                Item anchorItem = anchorSupplier.get().asItem();
                ItemStack reference = placement.kind() == PlacementKind.AFTER
                    ? afterTail.getOrDefault(anchorItem, anchorItem.getDefaultInstance())
                    : anchorItem.getDefaultInstance();

                ItemStack matched = findMatching(event, reference, anchorItem, placement.visibility());
                if (matched == null) {
                    continue;
                }

                if (placement.kind() == PlacementKind.BEFORE) {
                    event.insertBefore(matched, newStack, placement.visibility());
                } else {
                    event.insertAfter(matched, newStack, placement.visibility());
                    afterTail.put(anchorItem, newStack);
                }
                iterator.remove();
                progress = true;
            }
        }

        if (!pending.isEmpty()) {
            List<String> details = new ArrayList<>();
            for (TabPlacement unresolved : pending) {
                ItemStack stack = unresolved.stackSupplier().get();
                if (stack.isEmpty() || containsInTab(event, stack, unresolved.visibility())) {
                    continue;
                }
                Item anchorItem = unresolved.anchor() != null ? unresolved.anchor().get().asItem() : null;
                details.add(unresolved.kind() + " " + stack.getItem() + " relative to " + anchorItem);
            }
            if (!details.isEmpty()) {
                throw new IllegalStateException(
                    "Failed to resolve creative tab ordering in tab "
                        + event.getTabKey().identifier()
                        + " (missing anchor or cyclic dependency): "
                        + String.join(", ", details)
                );
            }
        }
    }

    /**
     * Pure generic version of {@link #apply} for deterministic testing.
     *
     * @param <K>        Key type used to identify anchors and entries
     * @param <E>        Entry type stored in the sink
     * @param sink       The target ordered sink
     * @param placements The ordered list of placement rules to apply
     * @throws IllegalStateException if any placement cannot be resolved due to a missing anchor or cyclic dependency
     */
    public static <K, E> void applyGeneric(
        OrderedSink<K, E> sink,
        List<GenericPlacement<K, E>> placements
    ) {
        List<GenericPlacement<K, E>> firsts = new ArrayList<>();
        List<GenericPlacement<K, E>> anchored = new ArrayList<>();
        for (GenericPlacement<K, E> placement : placements) {
            if (placement.kind() == PlacementKind.FIRST) {
                firsts.add(placement);
            } else {
                anchored.add(placement);
            }
        }

        for (int i = firsts.size() - 1; i >= 0; i--) {
            GenericPlacement<K, E> placement = firsts.get(i);
            if (!sink.containsEntry(placement.entry())) {
                sink.insertFirst(placement.entry());
            }
        }

        List<GenericPlacement<K, E>> pending = new ArrayList<>(anchored);
        Map<K, K> afterTailKey = new HashMap<>();

        boolean progress = true;
        while (progress && !pending.isEmpty()) {
            progress = false;
            Iterator<GenericPlacement<K, E>> iterator = pending.iterator();
            while (iterator.hasNext()) {
                GenericPlacement<K, E> placement = iterator.next();
                if (sink.containsEntry(placement.entry())) {
                    iterator.remove();
                    continue;
                }
                K anchorKey = placement.anchorKey();
                if (anchorKey == null) {
                    iterator.remove();
                    continue;
                }
                K lookupKey = placement.kind() == PlacementKind.AFTER
                    ? afterTailKey.getOrDefault(anchorKey, anchorKey)
                    : anchorKey;
                E matched = sink.findByKey(lookupKey);
                if (matched == null) {
                    continue;
                }
                if (placement.kind() == PlacementKind.BEFORE) {
                    sink.insertBefore(matched, placement.entry());
                } else {
                    sink.insertAfter(matched, placement.entry());
                    afterTailKey.put(anchorKey, placement.entryKey());
                }
                iterator.remove();
                progress = true;
            }
        }

        if (!pending.isEmpty()) {
            List<String> details = new ArrayList<>();
            for (GenericPlacement<K, E> placement : pending) {
                if (!sink.containsEntry(placement.entry())) {
                    details.add(placement.kind() + " " + placement.entryKey() + " relative to " + placement.anchorKey());
                }
            }
            if (!details.isEmpty()) {
                throw new IllegalStateException(
                    "Failed to resolve creative tab ordering (missing anchor or cyclic dependency): "
                        + String.join(", ", details)
                );
            }
        }
    }

    private static boolean containsInTab(
        BuildCreativeModeTabContentsEvent event,
        ItemStack stack,
        CreativeModeTab.TabVisibility visibility
    ) {
        var entries = visibility == CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY
            ? event.getSearchEntries()
            : event.getParentEntries();
        for (ItemStack existing : entries) {
            if (ItemStack.isSameItemSameComponents(existing, stack)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable ItemStack findMatching(
        BuildCreativeModeTabContentsEvent event,
        ItemStack reference,
        Item anchorItem,
        CreativeModeTab.TabVisibility visibility
    ) {
        var entries = visibility == CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY
            ? event.getSearchEntries()
            : event.getParentEntries();
        ItemStack itemFallback = null;
        for (ItemStack existing : entries) {
            if (ItemStack.isSameItemSameComponents(existing, reference)) {
                return existing;
            }
            if (itemFallback == null && existing.is(anchorItem)) {
                itemFallback = existing;
            }
        }
        return itemFallback;
    }
}
