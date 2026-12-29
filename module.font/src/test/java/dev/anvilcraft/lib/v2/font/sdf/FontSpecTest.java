package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontManager;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.LogicalGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class FontSpecTest {
    @Test
    void logicalAndPhysicalNamesRoundTripIncludingFractionalSize() {
        for (LogicalFont family : LogicalFont.values()) {
            for (int style = 0; style < 4; style++) {
                FontSpec spec = family.at(style, 17.5f);
                assertSame(family, spec.logicalFamily());
                Font awt = FontSpec.toAwt(spec);
                assertEquals(17.5f, awt.getSize2D());
                assertEquals(style, awt.getStyle());
                assertEquals(spec, FontSpec.fromAwt(awt));
            }
        }
        FontSpec face = new FontSpec("Example Sans", FontSpec.BOLD, 22.25f);
        assertNull(face.logicalFamily());
        assertEquals(face, FontSpec.fromAwt(FontSpec.toAwt(face)));
        assertNull(FontFile.find(face), "an unavailable face must not resolve to a physical Dialog substitute");
    }

    @Test
    @SuppressWarnings("removal")
    void logicalFaceAliasesAreDecodedOnlyOnImport() {
        String[] suffixes = {"plain", "bold", "italic", "bolditalic"};
        for (LogicalFont family : LogicalFont.values()) {
            for (int style = 0; style < suffixes.length; style++) {
                String name = family.family() + "." + suffixes[style];
                FontSpec spec = FontSpec.fromAwt(new Font(name, Font.PLAIN, 12));
                assertEquals(family.at(style, 12), spec);
                assertEquals(family.at(FontSpec.PLAIN, 12), spec.withStyle(FontSpec.PLAIN));
                assertEquals(spec, FontSpec.fromAwt(FontSpec.toAwt(spec)));
                assertEquals(spec.withSize(1), FontManager.INSTANCE.getFontSpec(name));
            }
        }
        FontSpec combined = FontSpec.fromAwt(new Font("Dialog.bold", Font.ITALIC, 12));
        assertEquals(LogicalFont.DIALOG.at(FontSpec.BOLD | FontSpec.ITALIC, 12), combined);
        FontSpec literal = new FontSpec("Dialog.bold", FontSpec.PLAIN, 12);
        assertNull(literal.logicalFamily());
        assertEquals(FontSpec.PLAIN, literal.style());
        assertEquals("Example.bold", FontSpec.fromAwt(new Font("Example.bold", Font.PLAIN, 12)).name());
        assertSame(SdfGlyphAtlas.forFont(FontSpec.DEFAULT).join(),
            SdfGlyphAtlas.getOrCreate(new Font("Dialog.plain", Font.PLAIN, 48)).join());
    }

    @Test
    void importedStyleCanBeClearedWithoutLosingTheTransform() {
        AffineTransform transform = AffineTransform.getScaleInstance(0.75, 1);
        Font original = new Font("Dialog.bold", Font.PLAIN, 18).deriveFont(transform);
        FontSpec imported = FontSpec.fromAwt(original);
        assertEquals("Dialog", imported.name());
        assertEquals(FontSpec.BOLD, imported.style());
        Font plain = FontSpec.toAwt(imported.withStyle(FontSpec.PLAIN));
        assertTrue(plain.isPlain());
        assertEquals("Dialog.plain", plain.getFontName(java.util.Locale.ENGLISH));
        assertEquals(transform, plain.getTransform());
    }

    @Test
    void customAwtAttributesSurviveDerivationAndDoNotAliasTheNamedFont() {
        FontSpec plain = LogicalFont.DIALOG.at(0, 64);
        for (Font font : List.of(
            FontSpec.toAwt(plain).deriveFont(AffineTransform.getScaleInstance(0.75, 1)),
            FontSpec.toAwt(plain).deriveFont(Map.of(TextAttribute.TRACKING, 0.2f))
        )) {
            FontSpec imported = FontSpec.fromAwt(font);
            assertSame(font, FontSpec.toAwt(imported));
            assertNotEquals(plain, imported);
            assertNotEquals(imported, plain);
            assertNull(FontFile.find(imported));
            assertEquals(font.deriveFont(Font.BOLD, 47.5f), FontSpec.toAwt(imported.withStyle(FontSpec.BOLD).withSize(47.5f)));
        }
    }

    @Test
    @SuppressWarnings("removal")
    void fontSpecLambdaAndLegacyAtlasEntryShareTheCache() {
        FontSpec spec = LogicalFont.SERIF.at(FontSpec.ITALIC, 1);
        AtomicReference<FontSpec> request = new AtomicReference<>();
        IGlyphSourceFactory factory = font -> {
            request.set(font);
            return AwtGlyphSourceFactory.INSTANCE.create(font);
        };
        var factories = List.of(factory);
        var atlas = SdfGlyphAtlas.forFont(spec, factories).join();
        assertSame(atlas, SdfGlyphAtlas.getOrCreate(FontSpec.toAwt(spec), factories).join());
        assertSame(atlas, SdfGlyphAtlas.readyFor(spec, factories));
        assertEquals(spec.withSize(48), atlas.fontSpec());
        assertSame(atlas.fontSpec(), request.get());
        assertSame(atlas, SdfGlyphAtlas.forFont(spec.withSize(48), factories).join());
        assertEquals(spec.withSize(64), SdfGlyphAtlas.forFont(spec.withSize(64), factories).join().fontSpec());
        assertNotSame(atlas, SdfGlyphAtlas.forFont(spec.withStyle(FontSpec.BOLD), factories).join());
        assertSame(SdfGlyphAtlas.forFont(FontSpec.DEFAULT).join(), SdfGlyphAtlas.getOrCreate(null).join());
    }

    @Test
    void nativeBackendsCanRenderLogicalFamiliesIndependently() {
        for (LogicalFont family : LogicalFont.values()) {
            FontSpec spec = family.at(FontSpec.PLAIN, 64);
            for (var factory : List.of(FreeTypeGlyphSourceFactory.INSTANCE, StbGlyphSourceFactory.INSTANCE)) {
                var source = assertInstanceOf(LogicalGlyphSource.class, factory.create(spec), family.toString());
                if (factory == FreeTypeGlyphSourceFactory.INSTANCE) {
                    assertInstanceOf(FreeTypeGlyphSource.class, source.primary());
                } else {
                    assertInstanceOf(StbGlyphSource.class, source.primary());
                }
                assertNull(source.primaryFont().logicalFamily());
                assertTrue(source.advance('A') > 0);
                assertTrue(Float.isNaN(source.advance(0x10FFFF)));
                GlyphCell cell = new GlyphCell(100, 16, 2, 75);
                var raster = source.render('A', cell);
                assertNotNull(raster);
                assertTrue(hasInk(raster.pixels()));
                assertSame(raster, raster.crop());
                var space = source.render(' ', cell);
                assertNotNull(space);
                assertArrayEquals(new byte[]{0}, space.pixels());
                assertTrue(source.advance(' ') > 0);
                if (source.fallback() != null && !Float.isNaN(source.fallback().advance('中'))) {
                    assertEquals(source.fallback().advance('中'), source.advance('中'));
                    assertTrue(hasInk(source.render('中', cell).pixels()));
                }
            }
        }
    }

    private static boolean hasInk(byte[] pixels) {
        for (byte pixel : pixels) if ((pixel & 255) >= 128) return true;
        return false;
    }
}
