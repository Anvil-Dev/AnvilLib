package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFileCache;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class NativeTextShapingTest {
    private static final FontSpec ALIAS = new FontSpec("Test Alias", FontSpec.PLAIN, 64);
    private static final List<IGlyphSourceFactory> NATIVE = List.of(
        FreeTypeGlyphSourceFactory.INSTANCE, StbGlyphSourceFactory.INSTANCE
    );

    private record Discovery(FontFile file) implements IFontDiscovery {
        @Override
        public List<DiscoveredFont> discover() {
            return fail("Opening a known file must not enumerate fonts");
        }

        @Override
        public FontFile find(FontSpec font) {
            return file;
        }
    }

    private static FontFile installed(String family) {
        FontFile file = FontFile.find(new FontSpec(family, FontSpec.PLAIN, 64));
        assumeTrue(file != null, family + " is not installed");
        return file;
    }

    private static SdfGlyphAtlas atlas(IGlyphSourceFactory factory, FontSpec font, FontFile file) {
        var source = factory.create(font, List.of(new Discovery(file)));
        assertNotNull(source);
        assertSame(source.shaper(), source.shaper());
        return new SdfGlyphAtlas(font, List.of(_ -> source), new SharedGlyphStorage());
    }

    @Test
    void aliasesOfTheSameFaceApplyLegacyKerningOnce() {
        var file = installed("Liberation Serif");
        var name = new FontSpec("Liberation Serif", FontSpec.PLAIN, 64);
        for (var factory : List.of(FreeTypeGlyphSourceFactory.INSTANCE, FreeTypeGlyphSourceFactory.WITHOUT_STB,
            StbGlyphSourceFactory.INSTANCE)) {
            var named = atlas(factory, name, file);
            var alias = atlas(factory, ALIAS, file);
            assertEquals(-8.25f, alias.kerning('A', 'V'), 0.001f);
            assertEquals(84.1875f, alias.textAdvance("AV"), 0.001f);
            assertEquals(named.textAdvance("AV To"), alias.textAdvance("AV To"));
        }
    }

    @Test
    void gposPairsUseTheResolvedFileAndEmScaleUnlessDisabled() {
        var file = installed("Noto Sans");
        for (var factory : NATIVE) {
            var atlas = atlas(factory, ALIAS, file);
            assertEquals(-2.56f, atlas.kerning('A', 'V'), 0.001f);
            assertEquals(-4.48f, atlas.kerning('T', 'o'), 0.001f);
            assertEquals(-1.28f, atlas(factory, ALIAS.withSize(32), file).kerning('A', 'V'), 0.001f);
        }
        var disabled = atlas(FreeTypeGlyphSourceFactory.WITHOUT_STB, ALIAS, file);
        assertEquals(0, disabled.kerning('A', 'V'));
    }

    @Test
    void gposReusesTheStbFaceInEitherFactoryOrderAndSeparatesSizes() {
        List<IFontDiscovery> discovery = List.of(new Discovery(installed("Noto Sans")));
        for (var first : NATIVE) {
            var files = new FontFileCache();
            var second = first == NATIVE.getFirst() ? NATIVE.getLast() : NATIVE.getFirst();
            var a = first.create(ALIAS, discovery, files);
            var b = second.create(ALIAS, discovery, files);
            assertNotNull(a);
            assertNotNull(b);
            assertSame(a.shaper(), b.shaper());
            var smaller = first.create(ALIAS.withSize(32), discovery, files);
            assertNotNull(smaller);
            assertNotSame(a.shaper(), smaller.shaper());
            assertEquals(-1.28f, smaller.shaper().pairAdjustment('A', 'V'), 0.001f);
        }
    }

    @Test
    void concurrentRasterizationKeepsGlyphSlotsIndependentOfMeasurementAndKerning() throws Exception {
        var discovery = new Discovery(installed("Liberation Serif"));
        var factory = FreeTypeGlyphSourceFactory.INSTANCE;
        var reference = factory.create(ALIAS, List.of(discovery));
        var shared = factory.create(ALIAS, List.of(discovery));
        assertNotNull(reference);
        assertNotNull(shared);
        var cell = new GlyphCell(100, 16, 2, 75);
        var chars = "AVijgÉ.".codePoints().toArray();
        var expected = IntStream.of(chars).mapToObj(cp -> reference.render(cp, cell)).toList();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(8)) {
            var tasks = IntStream.range(0, 8).mapToObj(worker -> workers.submit(() -> {
                start.await();
                for (int i = 0; i < 24; i++) {
                    int index = (i + worker) % chars.length;
                    int cp = chars[index];
                    assertEquals(reference.advance(cp), shared.advance(cp));
                    assertEquals(-8.25f, shared.shaper().pairAdjustment('A', 'V'), 0.001f);
                    var glyph = shared.render(cp, cell);
                    assertNotNull(glyph);
                    var target = expected.get(index);
                    assertEquals(target.left(), glyph.left());
                    assertEquals(target.top(), glyph.top());
                    assertEquals(target.width(), glyph.width());
                    assertEquals(target.height(), glyph.height());
                    assertArrayEquals(target.pixels(), glyph.pixels());
                }
                return null;
            })).toList();
            start.countDown();
            for (var task : tasks) task.get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows locks mapped files against replacement")
    void lazyShapingKeepsTheOpenedFileAfterReplacement(@TempDir Path directory) throws IOException {
        Path path = Files.write(directory.resolve("font.ttf"), standaloneFont("Noto Sans"));
        Path replacement = Files.write(directory.resolve("new.ttf"), standaloneFont("Noto Serif"));
        List<IFontDiscovery> discovery = List.of(new Discovery(new FontFile(path, 0)));
        var factory = FreeTypeGlyphSourceFactory.INSTANCE;
        var opened = factory.create(ALIAS, discovery);
        assertNotNull(opened);
        float width = opened.advance('A');
        var cell = new GlyphCell(100, 16, 2, 75);
        var reference = factory.create(ALIAS, discovery);
        assertNotNull(reference);
        var expected = reference.render('A', cell);
        assertNotNull(expected);
        Files.move(replacement, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        assertEquals(-2.56f, opened.shaper().pairAdjustment('A', 'V'), 0.001f);
        assertEquals(width, opened.advance('A'));
        // The first raster face is created after replacement and must still borrow the original mapping.
        var actual = opened.render('A', cell);
        assertNotNull(actual);
        assertArrayEquals(expected.pixels(), actual.pixels());
        var fresh = factory.create(ALIAS, discovery);
        assertNotNull(fresh);
        assertEquals(-5.12f, fresh.shaper().pairAdjustment('A', 'V'), 0.001f);
    }

    @Test
    void gposUsesTheSelectedCollectionIndex(@TempDir Path directory) throws IOException {
        Path collection = directory.resolve("faces.ttc");
        byte[] sans = standaloneFont("Noto Sans");
        byte[] serif = standaloneFont("Noto Serif");
        int second = 20 + ((sans.length + 3) & ~3);
        ByteBuffer ttc = ByteBuffer.allocate(second + serif.length);
        ttc.putInt(0x74746366).putInt(0x00010000).putInt(2).putInt(20).putInt(second);
        putFace(ttc, sans);
        putFace(ttc.position(second), serif);
        Files.write(collection, ttc.array());
        for (var factory : NATIVE) {
            var first = atlas(factory, ALIAS, new FontFile(collection, 0));
            var other = atlas(factory, ALIAS, new FontFile(collection, 1));
            assertEquals(-2.56f, first.kerning('A', 'V'), 0.001f);
            assertEquals(-5.12f, other.kerning('A', 'V'), 0.001f);
        }
    }

    private static byte[] standaloneFont(String family) throws IOException {
        byte[] bytes = Files.readAllBytes(installed(family).path());
        assumeTrue(ByteBuffer.wrap(bytes).getInt() == 0x00010000, "Test collection requires standalone TrueType faces");
        return bytes;
    }

    private static void putFace(ByteBuffer ttc, byte[] font) {
        // TTC table offsets are relative to the start of the collection, even for unshared tables.
        int start = ttc.position();
        ttc.put(font);
        int tables = Short.toUnsignedInt(ttc.getShort(start + 4));
        for (int i = 0; i < tables; i++) {
            int offset = start + 12 + i * 16 + 8;
            ttc.putInt(offset, start + ttc.getInt(offset));
        }
    }
}
