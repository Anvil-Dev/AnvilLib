package dev.anvilcraft.lib.v2.font.sdf.source.freetype;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.sdf.source.AbstractEdtaa3GlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.PixelFontDetector;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;
import org.lwjgl.CLongBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

import static org.lwjgl.util.freetype.FreeType.FT_CURVE_TAG_ON;
import static org.lwjgl.util.freetype.FreeType.FT_GLYPH_FORMAT_OUTLINE;
import static org.lwjgl.util.freetype.FreeType.FT_Get_Advance;
import static org.lwjgl.util.freetype.FreeType.FT_Get_Char_Index;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_BITMAP;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_HINTING;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_SCALE;
import static org.lwjgl.util.freetype.FreeType.FT_Load_Glyph;
import static org.lwjgl.util.freetype.FreeType.FT_PIXEL_MODE_GRAY;
import static org.lwjgl.util.freetype.FreeType.FT_RENDER_MODE_NORMAL;
import static org.lwjgl.util.freetype.FreeType.FT_Render_Glyph;

@ApiStatus.Internal
@Slf4j
public final class FreeTypeGlyphSource extends AbstractEdtaa3GlyphSource {
    private static final int MAX_RASTER_FACES = 4;
    private static final int LOAD_FLAGS = FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP;

    // Measurement and kerning share this face. Rasterization uses it only as a fallback.
    private final FT_Face face;
    private final boolean pixelFont;
    private final SdfFontMetrics metrics;
    private final Supplier<ITextShaper> shaper;

    private final Supplier<@Nullable FT_Face> openRasterFace;
    private final ArrayDeque<FT_Face> idleFaces = new ArrayDeque<>();
    private int remainingFaces = Math.min(SdfGlyphAtlas.GLYPH_WORKERS, MAX_RASTER_FACES);

    FreeTypeGlyphSource(
        FT_Face face, SdfFontMetrics metrics, Supplier<ITextShaper> shaper, Supplier<@Nullable FT_Face> openRasterFace
    ) {
        this.openRasterFace = openRasterFace;
        this.face = face;
        this.pixelFont = PixelFontDetector.detect(cp -> FT_Get_Char_Index(face, cp) != 0, cp -> isRectilinear(face, cp));
        this.metrics = metrics;
        this.shaper = Suppliers.memoize(shaper);
    }

    @Override
    public ITextShaper shaper() {
        return this.shaper.get();
    }

    @Override
    public boolean supportsConcurrentRender() {
        return true;
    }

    @Override
    public SdfFontMetrics metrics() {
        return this.metrics;
    }

    @Override
    public float advance(int codepoint) {
        if (!Character.isValidCodePoint(codepoint)) return Float.NaN;
        try {
            synchronized (this.face) {
                int glyph = FT_Get_Char_Index(this.face, codepoint);
                return glyph == 0 ? Float.NaN : glyphAdvance(this.face, glyph);
            }
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    static float glyphAdvance(FT_Face face, int glyph) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            CLongBuffer advance = stack.mallocCLong(1);
            if (FT_Get_Advance(face, glyph, LOAD_FLAGS, advance) != 0) return Float.NaN;
            // Scaled FT_Get_Advance results are 16.16, unlike the 26.6 size metrics.
            return advance.get(0) / 65536f;
        }
    }

    @Override
    protected @Nullable SdfGlyphRasterizeResult rasterize(int codepoint, GlyphCell cell) {
        return Character.isValidCodePoint(codepoint) ? this.paint(codepoint, cell) : null;
    }

    @Override
    public @Nullable SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
        SdfGlyphRasterizeResult coverage = this.paint(-1, cell);
        return coverage == null ? null : toSdf(cell, coverage);
    }

    @Override
    public boolean isPixelFont() {
        return this.pixelFont;
    }

    private @Nullable FT_Face acquireRasterFace() {
        synchronized (this.idleFaces) {
            FT_Face idle = this.idleFaces.pollFirst();
            if (idle != null) return idle;
            if (this.remainingFaces == 0) return null;
            this.remainingFaces--;
        }
        // Do not hold the pool lock during native initialization or rasterization.
        try {
            FT_Face opened = this.openRasterFace.get();
            if (opened != null) return opened;
        } catch (RuntimeException | LinkageError e) {
            log.warn("Cannot open an additional FreeType face", e);
        }
        synchronized (this.idleFaces) {
            this.remainingFaces = 0;
        }
        return null;
    }

    private @Nullable SdfGlyphRasterizeResult paint(int codepoint, GlyphCell cell) {
        FT_Face rasterFace = this.acquireRasterFace();
        if (rasterFace == null) {
            synchronized (this.face) {
                return paint(this.face, codepoint, cell);
            }
        }
        try {
            return paint(rasterFace, codepoint, cell);
        } finally {
            // The slot can be reused as soon as its bitmap has been copied, before EDTAA3.
            synchronized (this.idleFaces) {
                this.idleFaces.addFirst(rasterFace);
            }
        }
    }

    // A negative codepoint requests glyph index zero (.notdef) directly.
    private static @Nullable SdfGlyphRasterizeResult paint(FT_Face face, int codepoint, GlyphCell cell) {
        int glyph = codepoint < 0 ? 0 : FT_Get_Char_Index(face, codepoint);
        if (glyph == 0 && codepoint >= 0) return null;
        if (FT_Load_Glyph(face, glyph, LOAD_FLAGS) != 0) return null;
        FT_GlyphSlot slot = face.glyph();
        if (slot == null || slot.format() != FT_GLYPH_FORMAT_OUTLINE) return null;
        if (FT_Render_Glyph(slot, FT_RENDER_MODE_NORMAL) != 0) return null;
        return copyBitmap(slot, cell);
    }

    private static @Nullable SdfGlyphRasterizeResult copyBitmap(FT_GlyphSlot slot, GlyphCell cell) {
        FT_Bitmap bitmap = slot.bitmap();
        int width = bitmap.width();
        int rows = bitmap.rows();
        if (width == 0 || rows == 0) return SdfGlyphRasterizeResult.blank();
        if (bitmap.pixel_mode() != FT_PIXEL_MODE_GRAY || bitmap.num_grays() != 256) return null;

        int size = cell.paddedSize();
        int left = cell.padding() + cell.originX() + slot.bitmap_left();
        int top = cell.padding() + cell.baseline() - slot.bitmap_top();
        int pitch = bitmap.pitch();
        int stride = Math.abs(pitch);
        if (stride < width || stride > Integer.MAX_VALUE / rows) return null;
        ByteBuffer pixels = bitmap.buffer(stride * rows);
        if (pixels == null) return null;
        return SdfGlyphRasterizeResult.copyBitmap(pixels, left, top, width, rows, pitch, size);
    }

    private static boolean isRectilinear(FT_Face face, int codepoint) {
        int glyph = FT_Get_Char_Index(face, codepoint);
        if (FT_Load_Glyph(face, glyph, LOAD_FLAGS | FT_LOAD_NO_SCALE) != 0) return false;
        FT_GlyphSlot slot = face.glyph();
        if (slot == null || slot.format() != FT_GLYPH_FORMAT_OUTLINE) return false;
        var outline = slot.outline();
        if (outline.n_points() <= 0 || outline.n_contours() <= 0) return false;
        var points = outline.points();
        var tags = outline.tags();
        var contours = outline.contours();
        int start = 0;
        for (int c = 0; c < outline.n_contours(); c++) {
            int end = Short.toUnsignedInt(contours.get(c));
            for (int i = start; i <= end; i++) {
                if ((tags.get(i) & FT_CURVE_TAG_ON) == 0) return false;
                var a = points.get(i == start ? end : i - 1);
                var b = points.get(i);
                if (a.x() != b.x() && a.y() != b.y()) return false;
            }
            start = end + 1;
        }
        return true;
    }
}
