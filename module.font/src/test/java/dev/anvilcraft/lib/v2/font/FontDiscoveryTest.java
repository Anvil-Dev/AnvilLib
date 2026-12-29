package dev.anvilcraft.lib.v2.font;

import com.google.common.util.concurrent.Uninterruptibles;
import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.discovery.awt.AwtFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class FontDiscoveryTest {
    private static final FontSpec FACE = new FontSpec("Custom", FontSpec.BOLD, 1);
    private static final FontFile FILE = new FontFile(Path.of("custom.ttc"), 3);

    private record Backend(FontSpec spec, FontFile file) implements IFontDiscovery {
        @Override
        public List<DiscoveredFont> discover() {
            return List.of(new DiscoveredFont("display name", "Custom Family", spec));
        }

        @Override
        public @Nullable FontFile find(FontSpec font) {
            return spec.name().equals(font.name()) ? file : null;
        }
    }

    @AfterEach
    void restoreDefaults() {
        FontDiscoveryRegistry.reset();
    }

    @Test
    void catalogAndFileLookupFollowDiscoveryPriorityWithoutUsingAwt() {
        assertEquals(List.of(AwtFontDiscovery.INSTANCE), FontDiscoveryRegistry.discoveries());
        var first = new Backend(FACE, FILE);
        var second = new Backend(FACE.withStyle(FontSpec.PLAIN), new FontFile(FILE.path(), 0));
        FontDiscoveryRegistry.setDiscoveries(List.of(second));
        var old = FontManager.INSTANCE.getFontSpecs();
        FontDiscoveryRegistry.register(first, 0);
        assertEquals(Set.of("Custom Family"), FontManager.INSTANCE.getFamilyNames());
        assertEquals(Set.of("display name"), FontManager.INSTANCE.getFamilyFontNames("Custom Family"));
        assertSame(FACE, FontManager.INSTANCE.getFontSpec("display name"));
        assertEquals("display name", new AnvilLibFontConfig().getFont());
        assertSame(FILE, FontFile.find(FACE.withSize(64)));
        assertNull(FontFile.find(FontSpec.DEFAULT));
        assertSame(second.spec(), old.get("display name"));
        assertTrue(FontDiscoveryRegistry.unregister(first));
        assertFalse(FontDiscoveryRegistry.unregister(first));
        assertSame(second.spec(), FontManager.INSTANCE.getDefaultFontSpec());
        assertSame(second.file(), FontFile.find(FACE));
        assertThrows(IllegalArgumentException.class, () -> FontDiscoveryRegistry.unregister(second));
        assertThrows(IllegalArgumentException.class, () -> FontDiscoveryRegistry.setDiscoveries(List.of()));
        assertThrows(UnsupportedOperationException.class, () -> FontDiscoveryRegistry.discoveries().clear());
    }

    @Test
    void brokenDiscoveryFallsThrough() {
        IFontDiscovery broken = new IFontDiscovery() {
            @Override
            public List<DiscoveredFont> discover() {
                throw new IllegalStateException("discovery failed");
            }

            @Override
            public FontFile find(FontSpec font) {
                throw new UnsatisfiedLinkError("native library unavailable");
            }
        };
        FontDiscoveryRegistry.setDiscoveries(List.of(broken, new Backend(FACE, FILE)));
        assertSame(FACE, FontManager.INSTANCE.getDefaultFontSpec());
        assertSame(FILE, FontFile.find(FACE));
    }

    @Test
    void nativeFactoriesUseTheSuppliedFilesEvenForUnknownFamilyNames() {
        FontFile installed = FontFile.find(FontSpec.DEFAULT);
        assertNotNull(installed);
        FontDiscoveryRegistry.setDiscoveries(List.of(
            new Backend(FACE, FILE), new Backend(FACE, installed)
        ));
        var custom = FACE.withSize(64);
        var ft = FreeTypeGlyphSourceFactory.INSTANCE.create(custom);
        assertNotNull(ft);
        assertTrue(ft.advance('A') > 0);
        var stb = StbGlyphSourceFactory.INSTANCE.create(custom);
        assertNotNull(stb);
        assertTrue(stb.advance('A') > 0);
    }

    @Test
    void pendingAtlasKeepsItsDiscoverySnapshot() throws Exception {
        var calls = new CopyOnWriteArrayList<Integer>();
        class Recorder implements IFontDiscovery {
            private final int id;

            Recorder(int id) {
                this.id = id;
            }

            @Override
            public List<DiscoveredFont> discover() {
                return fail("file resolution must not require enumeration");
            }

            @Override
            public @Nullable FontFile find(FontSpec font) {
                calls.add(this.id);
                return null;
            }
        }
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        IGlyphSourceFactory pause = font -> {
            started.countDown();
            Uninterruptibles.awaitUninterruptibly(resume);
            return null;
        };
        var factories = List.of(pause, FreeTypeGlyphSourceFactory.INSTANCE);
        FontDiscoveryRegistry.setDiscoveries(List.of(new Recorder(1)));
        var pending = SdfGlyphAtlas.forFont(FACE, factories);
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS));
            FontDiscoveryRegistry.setDiscoveries(List.of(new Recorder(2)));
        } finally {
            resume.countDown();
        }
        var previous = pending.get(10, TimeUnit.SECONDS);
        var current = SdfGlyphAtlas.forFont(FACE, factories).get(10, TimeUnit.SECONDS);
        assertNotSame(previous, current);
        assertSame(current, SdfGlyphAtlas.readyFor(FACE, factories));
        assertEquals(List.of(1, 2), calls);
    }
}
