package dev.anvilcraft.lib.v2.font.sdf.source;

import org.jetbrains.annotations.ApiStatus;

/**
 * 字形单元尺寸与边距参数；原点与基线均相对于未填充的字形单元。
 */
@ApiStatus.Internal
public record GlyphCell(int size, int padding, int originX, int baseline) {
    private static final float SDF_RADIUS = 8f;

    /**
     * 兼容旧版接收额外 SDF 半径参数的构造器；当前 SDF 半径固定，最后一个参数会被忽略。
     *
     * @deprecated 请改用 {@link GlyphCell#GlyphCell(int, int, int, int)}。
     */
    @Deprecated
    public GlyphCell(int size, int padding, int originX, int baseline, float ignoredRadius) {
        this(size, padding, originX, baseline);
    }

    public float radius() {
        return SDF_RADIUS;
    }

    public int paddedSize() {
        return this.size + 2 * this.padding;
    }
}