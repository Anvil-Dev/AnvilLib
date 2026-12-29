package dev.anvilcraft.lib.v2.font.sdf.source.freetype;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Face;

import java.lang.ref.Cleaner;
import java.util.List;

import static org.lwjgl.util.freetype.FreeType.FT_Done_Face;
import static org.lwjgl.util.freetype.FreeType.FT_Done_FreeType;
import static org.lwjgl.util.freetype.FreeType.FT_ENCODING_UNICODE;
import static org.lwjgl.util.freetype.FreeType.FT_IS_SCALABLE;
import static org.lwjgl.util.freetype.FreeType.FT_Init_FreeType;
import static org.lwjgl.util.freetype.FreeType.FT_New_Face;
import static org.lwjgl.util.freetype.FreeType.FT_Select_Charmap;
import static org.lwjgl.util.freetype.FreeType.FT_Set_Char_Size;

@Beta
@Slf4j
public enum FreeTypeGlyphSourceFactory implements IGlyphSourceFactory {
    INSTANCE;

    private static final Cleaner CLEANER = Cleaner.create();

    @Override
    public @Nullable IGlyphSource create(FontSpec font) {
        return create(font, FontDiscoveryRegistry.discoveries());
    }

    @Override
    public @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries) {
        return FontFile.open(font, discoveries, FreeTypeGlyphSourceFactory::open);
    }

    private static @Nullable IGlyphSource open(FontSpec font, FontFile file) {
        try {
            FreeTypeGlyphSource source = open(file, font.size());
            if (source != null) {
                log.debug("Using FreeType for {} ({}#{})", font.name(), file.path(), file.index());
            }
            return source;
        } catch (RuntimeException | LinkageError e) {
            log.warn("Cannot open {} with FreeType", font.name(), e);
            return null;
        }
    }

    private static @Nullable FreeTypeGlyphSource open(FontFile file, float size) {
        if (file.index() < 0 || !Float.isFinite(size) || size <= 0) return null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer out = stack.mallocPointer(1);
            if (FT_Init_FreeType(out) != 0) return null;
            long library = out.get(0);
            FT_Face face = null;
            FreeTypeGlyphSource source = null;
            try {
                if (FT_New_Face(library, file.path().toString(), file.index(), out) != 0) return null;
                face = FT_Face.create(out.get(0));
                source = configure(library, face, size);
                return source;
            } finally {
                if (source == null) release(library, face);
            }
        }
    }

    private static @Nullable FreeTypeGlyphSource configure(long library, FT_Face face, float size) {
        if (!FT_IS_SCALABLE(face) || FT_Select_Charmap(face, FT_ENCODING_UNICODE) != 0) return null;
        if (FT_Set_Char_Size(face, 0, Math.round(size * 64f), 72, 72) != 0) return null;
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
        FreeTypeGlyphSource source = new FreeTypeGlyphSource(face, fontMetrics);
        // Each face owns a library, so cleanup never races another face using the same library.
        CLEANER.register(source, () -> release(library, face));
        return source;
    }

    private static void release(long library, @Nullable FT_Face face) {
        try {
            if (face != null) FT_Done_Face(face);
        } finally {
            FT_Done_FreeType(library);
        }
    }
}