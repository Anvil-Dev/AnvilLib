package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;

/**
 * 以填充字形单元左上角为原点、行优先紧密排列的 R8 像素位图。
 */
@ApiStatus.Internal
public record SdfGlyphRasterizeResult(int left, int top, int width, int height, byte[] pixels) {
    /**
     * 校验位图宽高与像素数组长度一致。
     */
    public SdfGlyphRasterizeResult {
        if (width <= 0 || height <= 0 || pixels.length != (long) width * height) {
            throw new IllegalArgumentException("Incorrect glyph raster size");
        }
    }

    /**
     * 返回用于表示已支持但不可见字形（如空格）的空白 1x1 占位结果。
     */
    public static SdfGlyphRasterizeResult blank() {
        return new SdfGlyphRasterizeResult(0, 0, 1, 1, new byte[1]);
    }

    /**
     * 在原生缓冲区被复用或释放前拷贝位图数据并裁剪至单元边界。
     */
    public static SdfGlyphRasterizeResult copyBitmap(
        ByteBuffer source, int left, int top, int width, int height, int pitch, int size
    ) {
        int x = Math.max(0, left);
        int y = Math.max(0, top);
        int w = Math.min(size, left + width) - x;
        int h = Math.min(size, top + height) - y;
        if (w <= 0 || h <= 0) {
            return blank();
        }

        byte[] pixels = new byte[w * h];
        int stride = Math.abs(pitch);
        int firstRow = pitch < 0 ? height - 1 - (y - top) : y - top;
        int start = firstRow * stride + x - left;
        if (pitch == w) {
            source.get(start, pixels);
        } else {
            for (int row = 0; row < h; row++) {
                source.get(start + row * pitch, pixels, row * w, w);
            }
        }
        return new SdfGlyphRasterizeResult(x, y, w, h, pixels);
    }

    /**
     * 单元坐标系下的矩形边界。
     */
    public record Bounds(int left, int top, int width, int height) {
    }

    /**
     * 计算非零采样像素外扩 {@code margin} 并裁剪至单元 {@code size} 后的边界，全透明时返回 {@code null}。
     */
    public @Nullable Bounds bounds(int margin, int size) {
        Bounds ink = this.inkBounds();
        if (ink == null) {
            return null;
        }
        int x = Math.max(0, ink.left - margin);
        int y = Math.max(0, ink.top - margin);
        int endX = Math.min(size, ink.left + ink.width + margin);
        int endY = Math.min(size, ink.top + ink.height + margin);
        if (x >= endX || y >= endY) {
            return null;
        }
        return new Bounds(x, y, endX - x, endY - y);
    }

    private @Nullable Bounds inkBounds() {
        int x0 = this.width;
        int y0 = this.height;
        int x1 = 0;
        int y1 = 0;
        for (int y = 0; y < this.height; y++) {
            int start = y * this.width;
            int x = 0;
            while (x < this.width && this.pixels[start + x] == 0) {
                x++;
            }
            if (x == this.width) {
                continue;
            }
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            y1 = y + 1;
            int end = this.width;
            while (this.pixels[start + end - 1] == 0) {
                end--;
            }
            x1 = Math.max(x1, end);
        }
        if (y1 == 0) {
            return null;
        }
        return new Bounds(this.left + x0, this.top + y0, x1 - x0, y1 - y0);
    }

    /**
     * 裁剪四周零值边界，同时保留相对于填充字形单元的原始坐标。
     */
    public SdfGlyphRasterizeResult crop() {
        Bounds bounds = this.inkBounds();
        if (bounds == null) {
            return blank();
        }
        if (bounds.width == this.width && bounds.height == this.height) {
            return this;
        }
        byte[] result = new byte[bounds.width * bounds.height];
        int start = (bounds.top - this.top) * this.width + bounds.left - this.left;
        for (int y = 0; y < bounds.height; y++) {
            System.arraycopy(this.pixels, start + y * this.width, result, y * bounds.width, bounds.width);
        }
        return new SdfGlyphRasterizeResult(bounds.left, bounds.top, bounds.width, bounds.height, result);
    }

    /**
     * 按 {@code left} 与 {@code top} 偏移展开回 {@code cell.paddedSize()} 方形字节数组，供旧版 {@code byte[]} 兼容接口使用。
     */
    public byte[] toPaddedBytes(GlyphCell cell) {
        int size = cell.paddedSize();
        byte[] padded = new byte[size * size];
        int startX = Math.max(0, this.left);
        int startY = Math.max(0, this.top);
        int endX = Math.min(size, this.left + this.width);
        int endY = Math.min(size, this.top + this.height);
        for (int y = startY; y < endY; y++) {
            System.arraycopy(
                this.pixels,
                (y - this.top) * this.width + startX - this.left,
                padded,
                y * size + startX,
                endX - startX
            );
        }
        return padded;
    }
}
