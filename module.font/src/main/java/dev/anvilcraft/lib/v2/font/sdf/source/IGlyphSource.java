package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/// 单个字体面的度量与字形渲染接口。默认假设 `renderGlyph` 与 `render` 非并发安全，由调用方按实例串行化；线程安全实现可覆写 [IGlyphSource#supportsConcurrentRender] 返回 `true`。
@ApiStatus.Internal
public interface IGlyphSource {
    /// 返回该字体面的垂直度量信息。
    SdfFontMetrics metrics();

    /// 返回未取整的图集像素步进宽度；不支持该码点时返回 [Float#NaN]。禁止在此方法内执行光栅化，返回 `0` 属于合法值。
    float advance(int codepoint);

    /// 物理字体面是否使用像素点阵轮廓。
    default boolean isPixelFont() {
        return false;
    }

    /// 复合字体按码点查询实际提供字形的字体面。
    default boolean isPixelFont(int codepoint) {
        return this.isPixelFont();
    }

    /// 返回绑定到当前字体面、字号与变体的文本塑形器，在字形源生命周期内应复用同一实例。
    default ITextShaper shaper() {
        return ITextShaper.NONE;
    }

    /// 表明同一实例的字形渲染方法是否支持多线程并发调用；默认返回 `false`，由图集按实例加锁串行化调用。
    default boolean supportsConcurrentRender() {
        return false;
    }

    /// 返回以填充字形单元坐标系裁剪后的 SDF 位图；空白字形使用 [SdfGlyphRasterizeResult#blank]，不支持时返回 `null` 以尝试下一字形源。
    default @Nullable SdfGlyphRasterizeResult renderGlyph(int codepoint, GlyphCell cell) {
        byte[] legacy = this.render(codepoint, cell);
        if (legacy == null) {
            return null;
        }
        int size = cell.paddedSize();
        int expected = size * size;
        if (size <= 0 || legacy.length < expected) {
            return null;
        }
        byte[] pixels = legacy.length == expected ? legacy : Arrays.copyOf(legacy, expected);
        return new SdfGlyphRasterizeResult(0, 0, size, size, pixels).crop();
    }

    /// 兼容旧版方形 `byte[]` 接口的渲染方法。
    ///
    /// @deprecated 请改用 [IGlyphSource#renderGlyph(int, GlyphCell)]。
    @Deprecated(forRemoval = true)
    default byte @Nullable [] render(int codepoint, GlyphCell cell) {
        return null;
    }

    /// 渲染字体面自带的缺失字形；返回 `null` 时继续尝试其他字形源或内置方框。
    default @Nullable SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
        return null;
    }
}
