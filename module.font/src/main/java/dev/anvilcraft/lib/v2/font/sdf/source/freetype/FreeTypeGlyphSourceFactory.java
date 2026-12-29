package dev.anvilcraft.lib.v2.font.sdf.source.freetype;

import com.google.common.annotations.Beta;
import com.google.common.base.Supplier;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFileCache;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import dev.anvilcraft.lib.v2.font.shaping.freetype.FreeTypeTextShaper;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Face;

import java.io.IOException;
import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import java.nio.ByteBuffer;
import java.util.List;

import static org.lwjgl.util.freetype.FreeType.FT_Done_FreeType;
import static org.lwjgl.util.freetype.FreeType.FT_ENCODING_UNICODE;
import static org.lwjgl.util.freetype.FreeType.FT_HAS_KERNING;
import static org.lwjgl.util.freetype.FreeType.FT_HAS_MULTIPLE_MASTERS;
import static org.lwjgl.util.freetype.FreeType.FT_IS_SCALABLE;
import static org.lwjgl.util.freetype.FreeType.FT_IS_SFNT;
import static org.lwjgl.util.freetype.FreeType.FT_Init_FreeType;
import static org.lwjgl.util.freetype.FreeType.FT_Load_Sfnt_Table;
import static org.lwjgl.util.freetype.FreeType.FT_MAKE_TAG;
import static org.lwjgl.util.freetype.FreeType.FT_New_Memory_Face;
import static org.lwjgl.util.freetype.FreeType.FT_Select_Charmap;
import static org.lwjgl.util.freetype.FreeType.FT_Set_Char_Size;
import static org.lwjgl.util.freetype.FreeType.nFT_Done_Face;

@Beta
@Slf4j
public enum FreeTypeGlyphSourceFactory implements IGlyphSourceFactory {
    INSTANCE,
    /** Use only FreeType's own pair positioning, even for GPOS-only fonts. */
    WITHOUT_STB;

    private static final Cleaner CLEANER = Cleaner.create();

    @Override
    public @Nullable IGlyphSource create(FontSpec font) {
        return create(font, FontDiscoveryRegistry.discoveries());
    }

    @Override
    public @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries) {
        return create(font, discoveries, new FontFileCache());
    }

    @Override
    public @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries, FontFileCache files) {
        return FontFile.open(font, discoveries, (face, file) -> open(face, file, files));
    }

    private @Nullable IGlyphSource open(FontSpec font, FontFile file, FontFileCache files) {
        try {
            FreeTypeGlyphSource source = openFace(font.size(), file, files);
            if (source != null) {
                log.debug("Using FreeType for {} ({}#{})", font.name(), file.path(), file.index());
            }
            return source;
        } catch (IOException | RuntimeException | LinkageError e) {
            log.warn("Cannot open {} with FreeType", font.name(), e);
            return null;
        }
    }

    private @Nullable FreeTypeGlyphSource openFace(float size, FontFile file, FontFileCache files) throws IOException {
        if (file.index() < 0 || !Float.isFinite(size) || size <= 0) return null;
        ByteBuffer data = files.map(file.path());
        FT_Face face = openSizedFace(data, file.index(), size);
        if (face == null) return null;
        int unitsPerEm = Short.toUnsignedInt(face.units_per_EM());
        if (unitsPerEm == 0) return null;
        float missingAdvance = FreeTypeGlyphSource.glyphAdvance(face, 0);
        if (Float.isNaN(missingAdvance)) return null;
        // FT_Size_Metrics rounds height independently of ascent and descent, which can invent a negative gap.
        float scale = size / unitsPerEm;
        int ascent = (int) Math.ceil(face.ascender() * scale);
        int descent = (int) Math.ceil(-face.descender() * scale);
        int lineGap = Math.round((face.height() - face.ascender() + face.descender()) * scale);
        SdfFontMetrics fontMetrics = new SdfFontMetrics(ascent, descent, lineGap, Math.round(missingAdvance));
        return new FreeTypeGlyphSource(
            face, fontMetrics, shaper(face, size, file, files, data),
            () -> openSizedFace(data.duplicate(), file.index(), size)
        );
    }

    // Each face owns its library and glyph slot. Only the read-only mapped font bytes are shared.
    private static @Nullable FT_Face openSizedFace(ByteBuffer data, int index, float size) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer out = stack.mallocPointer(1);
            if (FT_Init_FreeType(out) != 0) return null;
            long library = out.get(0);
            long address = 0;
            boolean registered = false;
            try {
                if (FT_New_Memory_Face(library, data, index, out) != 0) return null;
                address = out.get(0);
                FT_Face face = FT_Face.create(address);
                if (!FT_IS_SCALABLE(face) || FT_Select_Charmap(face, FT_ENCODING_UNICODE) != 0) return null;
                if (FT_Set_Char_Size(face, 0, Math.round(size * 64f), 72, 72) != 0) return null;
                long handle = address;
                CLEANER.register(face, () -> release(library, handle, data));
                registered = true;
                return face;
            } finally {
                if (!registered) release(library, address, data);
            }
        }
    }

    private Supplier<ITextShaper> shaper(FT_Face face, float size, FontFile file, FontFileCache files, ByteBuffer data) {
        // Select once per face. A zero from the selected backend is a valid adjustment.
        if (FT_HAS_KERNING(face)) return () -> new FreeTypeTextShaper(face);
        if (this == INSTANCE && FT_IS_SFNT(face) && !FT_HAS_MULTIPLE_MASTERS(face)
            && hasTable(face, FT_MAKE_TAG('g', 'l', 'y', 'f')) && hasTable(face, FT_MAKE_TAG('G', 'P', 'O', 'S'))) {
            return StbGlyphSourceFactory.shaper(files, file, size, data);
        }
        return () -> ITextShaper.NONE;
    }

    private static boolean hasTable(FT_Face face, int tag) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var length = stack.callocCLong(1);
            return FT_Load_Sfnt_Table(face, tag, 0, null, length) == 0 && length.get(0) > 0;
        }
    }

    private static void release(long library, long face, ByteBuffer data) {
        try {
            if (face != 0) nFT_Done_Face(face);
        } finally {
            FT_Done_FreeType(library);
            // FT_New_Memory_Face borrows the mapping until the face is destroyed.
            Reference.reachabilityFence(data);
        }
    }
}