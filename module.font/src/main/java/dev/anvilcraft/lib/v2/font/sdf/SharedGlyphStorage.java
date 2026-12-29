package dev.anvilcraft.lib.v2.font.sdf;

import org.jetbrains.annotations.ApiStatus;

import java.util.HashMap;
import java.util.Map;

/** Fixed grids shared by fonts with the same padded cell size. Full pages stay owned by their referencing atlases. */
@ApiStatus.Internal
public final class SharedGlyphStorage {
    private final Map<Integer, Grid> openGrids = new HashMap<>();

    // Only reservation needs the pool lock. Workers copy pixels under the individual page lock.
    public synchronized Slot reserve(int size) {
        if (size <= 0 || size > SdfGlyphAtlas.PAGE_SIZE) {
            throw new IllegalArgumentException("Invalid glyph slot size: " + size);
        }
        Grid grid = this.openGrids.computeIfAbsent(size, Grid::new);
        int index = grid.nextSlot++;
        int side = SdfGlyphAtlas.PAGE_SIZE / size;
        if (grid.nextSlot == side * side) this.openGrids.remove(size);
        return new Slot(grid.page, index % side * size, index / side * size);
    }

    public record Slot(SdfGlyphPage page, int x, int y) {}

    private static final class Grid {
        private final SdfGlyphPage page;
        private int nextSlot;

        private Grid(int size) {
            this.page = new SdfGlyphPage(size);
        }
    }
}
