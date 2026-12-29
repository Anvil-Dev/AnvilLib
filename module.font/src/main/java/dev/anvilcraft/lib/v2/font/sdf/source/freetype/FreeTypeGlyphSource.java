package dev.anvilcraft.lib.v2.font.sdf.source.freetype;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import dev.anvilcraft.lib.v2.font.sdf.source.AbstractEdtaa3GlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;
import org.lwjgl.CLongBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;

import static org.lwjgl.util.freetype.FreeType.FT_GLYPH_FORMAT_OUTLINE;
import static org.lwjgl.util.freetype.FreeType.FT_Get_Advance;
import static org.lwjgl.util.freetype.FreeType.FT_Get_Char_Index;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_BITMAP;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_HINTING;
import static org.lwjgl.util.freetype.FreeType.FT_Load_Glyph;
import static org.lwjgl.util.freetype.FreeType.FT_PIXEL_MODE_GRAY;
import static org.lwjgl.util.freetype.FreeType.FT_RENDER_MODE_NORMAL;
import static org.lwjgl.util.freetype.FreeType.FT_Render_Glyph;

@ApiStatus.Internal
public final class FreeTypeGlyphSource extends AbstractEdtaa3GlyphSource {
    private static final int LOAD_FLAGS = FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP;

    // Loading another glyph invalidates the slot and its bitmap. EDTAA3 runs after we release this lock.
    private final FT_Face face;
    private final SdfFontMetrics metrics;
    private final Supplier<ITextShaper> shaper;

    FreeTypeGlyphSource(FT_Face face, SdfFontMetrics metrics, Supplier<ITextShaper> shaper) {
        this.face = face;
        this.metrics = metrics;
        this.shaper = Suppliers.memoize(shaper);
    }

    @Override
    public ITextShaper shaper() {
        return this.shaper.get();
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
    protected boolean rasterize(int codepoint, GlyphCell cell, byte[] coverage) {
        return Character.isValidCodePoint(codepoint) && paint(codepoint, cell, coverage);
    }

    @Override
    public byte @Nullable [] renderMissingGlyph(GlyphCell cell, int advance) {
        byte[] coverage = new byte[cell.paddedSize() * cell.paddedSize()];
        return paint(-1, cell, coverage) ? toSdf(cell, coverage) : null;
    }

    // A negative codepoint requests glyph index zero (.notdef) directly.
    private boolean paint(int codepoint, GlyphCell cell, byte[] coverage) {
        try {
            synchronized (this.face) {
                int glyph = codepoint < 0 ? 0 : FT_Get_Char_Index(this.face, codepoint);
                if (glyph == 0 && codepoint >= 0) return false;
                if (FT_Load_Glyph(this.face, glyph, LOAD_FLAGS) != 0) return false;
                FT_GlyphSlot slot = this.face.glyph();
                if (slot == null || slot.format() != FT_GLYPH_FORMAT_OUTLINE) return false;
                if (FT_Render_Glyph(slot, FT_RENDER_MODE_NORMAL) != 0) return false;
                return copyBitmap(slot, cell, coverage);
            }
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    private static boolean copyBitmap(FT_GlyphSlot slot, GlyphCell cell, byte[] coverage) {
        FT_Bitmap bitmap = slot.bitmap();
        int width = bitmap.width();
        int rows = bitmap.rows();
        if (width == 0 || rows == 0) return true;
        if (bitmap.pixel_mode() != FT_PIXEL_MODE_GRAY || bitmap.num_grays() != 256) return false;

        int size = cell.paddedSize();
        int left = cell.padding() + cell.originX() + slot.bitmap_left();
        int top = cell.padding() + cell.baseline() - slot.bitmap_top();
        int startX = Math.max(0, left);
        int startY = Math.max(0, top);
        int endX = Math.min(size, left + width);
        int endY = Math.min(size, top + rows);
        if (startX >= endX || startY >= endY) return true;

        int pitch = bitmap.pitch();
        int stride = Math.abs(pitch);
        if (stride < width || stride > Integer.MAX_VALUE / rows) return false;
        ByteBuffer pixels = bitmap.buffer(stride * rows);
        if (pixels == null) return false;
        for (int y = startY; y < endY; y++) {
            int row = y - top;
            if (pitch < 0) row = rows - 1 - row;
            pixels.get(row * stride + startX - left, coverage, y * size + startX, endX - startX);
        }
        return true;
    }
}