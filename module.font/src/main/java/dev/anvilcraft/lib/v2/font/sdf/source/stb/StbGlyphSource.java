package dev.anvilcraft.lib.v2.font.sdf.source.stb;

import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.PixelFontDetector;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import dev.anvilcraft.lib.v2.font.shaping.stb.StbTextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.system.MemoryStack;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.stb.STBTruetype.STBTT_vline;
import static org.lwjgl.stb.STBTruetype.STBTT_vmove;
import static org.lwjgl.stb.STBTruetype.stbtt_FindGlyphIndex;
import static org.lwjgl.stb.STBTruetype.stbtt_FreeSDF;
import static org.lwjgl.stb.STBTruetype.stbtt_FreeShape;
import static org.lwjgl.stb.STBTruetype.stbtt_GetCodepointShape;
import static org.lwjgl.stb.STBTruetype.stbtt_GetFontVMetrics;
import static org.lwjgl.stb.STBTruetype.stbtt_GetGlyphHMetrics;
import static org.lwjgl.stb.STBTruetype.stbtt_GetGlyphSDF;
import static org.lwjgl.stb.STBTruetype.stbtt_IsGlyphEmpty;
import static org.lwjgl.stb.STBTruetype.stbtt_ScaleForMappingEmToPixels;

@ApiStatus.Internal
public final class StbGlyphSource implements IGlyphSource {
    // stbtt_fontinfo points into this mapping; it does not own the font bytes.
    private final ByteBuffer data;
    private final STBTTFontinfo info;
    private final boolean pixelFont;
    private final float scale;
    private final ITextShaper shaper;

    StbGlyphSource(ByteBuffer data, STBTTFontinfo info, float size) {
        this.data = data;
        this.info = info;
        this.pixelFont = PixelFontDetector.detect(
            cp -> stbtt_FindGlyphIndex(info, cp) != 0,
            cp -> isRectilinear(info, cp)
        );
        this.scale = stbtt_ScaleForMappingEmToPixels(info, size);
        this.shaper = new StbTextShaper(data, info, this.scale);
    }

    @Override
    public boolean isPixelFont() {
        return this.pixelFont;
    }

    @Override
    public ITextShaper shaper() {
        return this.shaper;
    }

    @Override
    public SdfFontMetrics metrics() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer ascent = stack.mallocInt(1);
            IntBuffer descent = stack.mallocInt(1);
            IntBuffer lineGap = stack.mallocInt(1);
            stbtt_GetFontVMetrics(this.info, ascent, descent, lineGap);
            return new SdfFontMetrics(
                (int) Math.ceil(ascent.get(0) * this.scale),
                (int) Math.ceil(-descent.get(0) * this.scale),
                Math.round(lineGap.get(0) * this.scale),
                Math.round(this.glyphAdvance(0, stack))
            );
        } finally {
            Reference.reachabilityFence(this.data);
        }
    }

    @Override
    public float advance(int codepoint) {
        if (!Character.isValidCodePoint(codepoint)) return Float.NaN;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int glyph = stbtt_FindGlyphIndex(this.info, codepoint);
            return glyph == 0 ? Float.NaN : this.glyphAdvance(glyph, stack);
        } finally {
            Reference.reachabilityFence(this.data);
        }
    }

    private float glyphAdvance(int glyph, MemoryStack stack) {
        IntBuffer advance = stack.mallocInt(1);
        stbtt_GetGlyphHMetrics(this.info, glyph, advance, null);
        return advance.get(0) * this.scale;
    }

    @Override
    public boolean supportsConcurrentRender() {
        return true;
    }

    @Override
    public @Nullable SdfGlyphRasterizeResult renderGlyph(int codepoint, GlyphCell cell) {
        return Character.isValidCodePoint(codepoint) ? this.renderFace(codepoint, cell) : null;
    }

    @Override
    @Deprecated(forRemoval = true)
    public byte @Nullable [] render(int codepoint, GlyphCell cell) {
        SdfGlyphRasterizeResult result = this.renderGlyph(codepoint, cell);
        return result == null ? null : result.toPaddedBytes(cell);
    }

    @Override
    public @Nullable SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
        return this.renderFace(-1, cell);
    }

    private static boolean isRectilinear(STBTTFontinfo info, int codepoint) {
        var shape = stbtt_GetCodepointShape(info, codepoint);
        if (shape == null) return false;
        try {
            for (int i = 0; i < shape.remaining(); i++) {
                var vertex = shape.get(i);
                if (vertex.type() == STBTT_vmove) continue;
                if (vertex.type() != STBTT_vline || i == 0) return false;
                var previous = shape.get(i - 1);
                if (vertex.x() != previous.x() && vertex.y() != previous.y()) return false;
            }
            return shape.remaining() > 1;
        } finally {
            stbtt_FreeShape(info, shape);
        }
    }

    // A negative codepoint requests glyph index zero (.notdef) directly.
    private @Nullable SdfGlyphRasterizeResult renderFace(int codepoint, GlyphCell cell) {
        int size = cell.paddedSize();
        float radius = cell.radius();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int glyph = codepoint < 0 ? 0 : stbtt_FindGlyphIndex(this.info, codepoint);
            if (glyph == 0 && codepoint >= 0) return null;
            if (stbtt_IsGlyphEmpty(this.info, glyph)) return SdfGlyphRasterizeResult.blank();
            IntBuffer width = stack.mallocInt(1);
            IntBuffer height = stack.mallocInt(1);
            IntBuffer x = stack.mallocInt(1);
            IntBuffer y = stack.mallocInt(1);
            ByteBuffer sdf = stbtt_GetGlyphSDF(
                this.info, this.scale, glyph, (int) Math.ceil(radius),
                (byte) 128, 128f / radius, width, height, x, y
            );
            if (sdf == null) return null;
            try {
                int left = cell.padding() + cell.originX() + x.get(0);
                int top = cell.padding() + cell.baseline() + y.get(0);
                int stride = width.get(0);
                return SdfGlyphRasterizeResult.copyBitmap(sdf, left, top, stride, height.get(0), stride, size).crop();
            } finally {
                stbtt_FreeSDF(sdf);
            }
        } finally {
            Reference.reachabilityFence(this.data);
        }
    }
}