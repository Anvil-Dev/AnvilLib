package dev.anvilcraft.lib.v2.font.sdf;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Random;

class SkylinePackerTest {
    @Test
    void lowestThenLeftmostMatchesExhaustiveSearch() {
        var random = new Random(42);
        for (int trial = 0; trial < 30; trial++) {
            int width = 64;
            int height = 93;
            var packer = new SkylinePacker(width, height);
            int[] top = new int[width];
            for (int i = 0; i < 120; i++) {
                int w = 1 + random.nextInt(24);
                int h = 1 + random.nextInt(20);
                int bestX = -1;
                int bestY = height - h + 1;
                for (int x = 0; x <= width - w; x++) {
                    int y = 0;
                    for (int j = x; j < x + w; j++) {
                        y = Math.max(y, top[j]);
                    }
                    if (y < bestY) {
                        bestY = y;
                        bestX = x;
                    }
                }
                var pos = packer.tryPlace(w, h);
                if (bestX < 0) {
                    Assertions.assertNull(pos);
                } else {
                    Assertions.assertEquals(new SkylinePacker.Position(bestX, bestY), pos);
                    Arrays.fill(top, bestX, bestX + w, bestY + h);
                }
            }
        }
    }

    @Test
    void variableRectanglesAndGuardsNeverOverlapAcrossPages() {
        var storage = new SharedGlyphStorage();
        var occupied = new IdentityHashMap<SdfGlyphPage, BitSet>();
        var random = new Random(17);
        int guard = SharedGlyphStorage.GUARD;
        int size = SdfGlyphAtlas.PAGE_SIZE;
        for (int i = 0; i < 700; i++) {
            int w = 1 + random.nextInt(121);
            int h = 1 + random.nextInt(109);
            var slot = storage.reserve(w, h);
            var bits = occupied.computeIfAbsent(slot.page(), ignored -> new BitSet(size * size));
            int x = slot.x() - guard;
            int end = slot.x() + w + guard;
            Assertions.assertTrue(x >= 0 && end <= size);
            Assertions.assertTrue(slot.y() >= guard && slot.y() + h + guard <= size);
            for (int row = slot.y() - guard; row < slot.y() + h + guard; row++) {
                int next = bits.nextSetBit(row * size + x);
                Assertions.assertTrue(next < 0 || next >= row * size + end);
                bits.set(row * size + x, row * size + end);
            }
        }
        Assertions.assertTrue(occupied.size() > 1);
    }

    @Test
    void smallGlyphsReuseEarlierPagesAndOversizeRequestsFail() {
        var storage = new SharedGlyphStorage();
        var first = storage.reserve(740, 740);
        Assertions.assertThrows(IllegalArgumentException.class, () -> storage.reserve(1025, 1));
        Assertions.assertThrows(IllegalArgumentException.class, () -> storage.reserve(1, 0));
        var second = storage.reserve(1024, 1024);
        Assertions.assertNotSame(first.page(), second.page());
        Assertions.assertEquals(0, second.x());
        Assertions.assertEquals(0, second.y());
        Assertions.assertSame(first.page(), storage.reserve(120, 160).page());
    }
}
