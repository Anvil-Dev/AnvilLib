package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/**
 * 使用 EDTAA3 将抗锯齿字形覆盖度转换为有向距离场（SDF）的基类。
 */
@ApiStatus.Internal
public abstract class AbstractEdtaa3GlyphSource implements IGlyphSource {
    private static final float SQRT_TWO = (float) Math.sqrt(2);
    // Offsets 0..9 cover an eight-pixel spread plus one propagation step.
    private static final int TABLE_SIDE = 10;
    private static final float[] DISTANCES = buildDistanceTable();
    private static final ThreadLocal<Transform> WORKSPACE = new ThreadLocal<>();

    /**
     * 返回填充字形单元坐标下的覆盖度位图；不支持该码点时返回 {@code null}。
     * 旧版子类仅实现三参 {@link AbstractEdtaa3GlyphSource#rasterize(int, GlyphCell, byte[])} 时，默认桥接会自动分配缓冲并裁剪结果。
     */
    protected @Nullable SdfGlyphRasterizeResult rasterize(int codepoint, GlyphCell cell) {
        int size = cell.paddedSize();
        byte[] coverage = new byte[size * size];
        if (!this.rasterize(codepoint, cell, coverage)) {
            return null;
        }
        return new SdfGlyphRasterizeResult(0, 0, size, size, coverage).crop();
    }

    /**
     * 兼容旧版子类的覆盖度光栅化方法。
     *
     * @deprecated 请改用 {@link AbstractEdtaa3GlyphSource#rasterize(int, GlyphCell)}。
     */
    @Deprecated(forRemoval = true)
    protected boolean rasterize(int codepoint, GlyphCell cell, byte[] coverage) {
        return false;
    }

    @Override
    public final @Nullable SdfGlyphRasterizeResult renderGlyph(int codepoint, GlyphCell cell) {
        SdfGlyphRasterizeResult coverage = this.rasterize(codepoint, cell);
        return coverage == null ? null : toSdf(cell, coverage);
    }

    @Override
    @Deprecated(forRemoval = true)
    public final byte @Nullable [] render(int codepoint, GlyphCell cell) {
        SdfGlyphRasterizeResult result = this.renderGlyph(codepoint, cell);
        return result == null ? null : result.toPaddedBytes(cell);
    }

    /**
     * 将覆盖度位图转换为裁剪后的 SDF 位图。
     */
    protected static SdfGlyphRasterizeResult toSdf(GlyphCell cell, SdfGlyphRasterizeResult coverage) {
        var bounds = coverage.bounds((int) Math.ceil(cell.radius()), cell.paddedSize());
        if (bounds == null) {
            return SdfGlyphRasterizeResult.blank();
        }

        int area = bounds.width() * bounds.height();
        Transform transform = WORKSPACE.get();
        if (transform == null || transform.outside.length < area) {
            transform = new Transform(area);
            WORKSPACE.set(transform);
        }
        return transform.apply(coverage, bounds, cell).crop();
    }

    /**
     * 兼容旧版原地转换方形覆盖度数组的工具方法。
     *
     * @deprecated 请改用 {@link AbstractEdtaa3GlyphSource#toSdf(GlyphCell, SdfGlyphRasterizeResult)}。
     */
    @Deprecated(forRemoval = true)
    protected static byte[] toSdf(GlyphCell cell, byte[] coverage) {
        int size = cell.paddedSize();
        SdfGlyphRasterizeResult sdf = toSdf(cell, new SdfGlyphRasterizeResult(0, 0, size, size, coverage).crop());
        byte[] result = sdf.toPaddedBytes(cell);
        System.arraycopy(result, 0, coverage, 0, Math.min(result.length, coverage.length));
        return coverage;
    }

    // Coverage is zero outside the bitmap. Only the actual cell boundary clamps the gradient.
    private static int sample(SdfGlyphRasterizeResult mask, int x, int y) {
        x -= mask.left();
        y -= mask.top();
        if (x < 0 || y < 0 || x >= mask.width() || y >= mask.height()) return 0;
        return mask.pixels()[y * mask.width() + x] & 255;
    }

    private static float localDistance(SdfGlyphRasterizeResult mask, int size, int x, int y, int alpha) {
        int left = Math.max(0, x - 1);
        int right = Math.min(size - 1, x + 1);
        int up = Math.max(0, y - 1);
        int down = Math.min(size - 1, y + 1);
        int diagonal = sample(mask, right, down) - sample(mask, left, up);
        int cross = sample(mask, right, up) - sample(mask, left, down);
        float gx = diagonal + cross + SQRT_TWO * (sample(mask, right, y) - sample(mask, left, y));
        float gy = diagonal - cross + SQRT_TWO * (sample(mask, x, down) - sample(mask, x, up));
        if (gx == 0 || gy == 0) return 0.5f - alpha / 255f;
        float length = (float) Math.sqrt(gx * gx + gy * gy);
        return edgeDistance(Math.abs(gx) / length, Math.abs(gy) / length, alpha);
    }

    // Invert the area cut from a unit pixel by a line with unsigned unit normal (nx, ny).
    private static float edgeDistance(float nx, float ny, int alpha) {
        float major = Math.max(nx, ny);
        float minor = Math.min(nx, ny);
        float offset = 0.5f - alpha / 255f;
        float area = Math.min(alpha, 255 - alpha) / 255f;
        if (2 * major * area >= minor) return major * offset;
        float corner = (major + minor) * 0.5f - (float) Math.sqrt(2 * major * minor * area);
        return Math.copySign(corner, offset);
    }

    // Cache the common integer displacement/coverage combinations, not the local gradient estimates.
    private static float[] buildDistanceTable() {
        float[] table = new float[TABLE_SIDE * TABLE_SIDE * 256];
        for (int x = 0; x < TABLE_SIDE; x++) {
            for (int y = 0; y < TABLE_SIDE; y++) {
                if (x == 0 && y == 0) continue;
                float length = (float) Math.sqrt(x * x + y * y);
                int start = (x * TABLE_SIDE + y) * 256;
                for (int alpha = 1; alpha <= 255; alpha++) {
                    table[start + alpha] = length + edgeDistance(x / length, y / length, alpha);
                }
            }
        }
        return table;
    }

    private static float vectorDistance(int x, int y, int alpha) {
        if (x < TABLE_SIDE && y < TABLE_SIDE) return DISTANCES[(x * TABLE_SIDE + y) * 256 + alpha];
        float length = (float) Math.sqrt(x * x + y * y);
        return length + edgeDistance(x / length, y / length, alpha);
    }

    private static final class Transform {
        private final float[] outside;
        private final float[] inside;
        private final int[] dx;
        private final int[] dy;
        private int width;
        private int height;
        private float radius;

        private Transform(int area) {
            this.outside = new float[area];
            this.inside = new float[area];
            this.dx = new int[area];
            this.dy = new int[area];
        }

        private SdfGlyphRasterizeResult apply(SdfGlyphRasterizeResult mask, SdfGlyphRasterizeResult.Bounds bounds, GlyphCell cell) {
            this.width = bounds.width();
            this.height = bounds.height();
            this.radius = cell.radius();
            // Use the output itself for the seed values needed by both sweeps.
            byte[] pixels = new byte[this.width * this.height];
            for (int y = 0; y < this.height; y++) {
                int cy = bounds.top() + y;
                for (int x = 0; x < this.width; x++) {
                    int cx = bounds.left() + x;
                    int i = y * this.width + x;
                    int alpha = sample(mask, cx, cy);
                    pixels[i] = (byte) alpha;
                    // Complementing coverage reverses the gradient and negates its edge distance.
                    float d = switch (alpha) {
                        case 0 -> this.radius;
                        case 255 -> -this.radius;
                        default -> localDistance(mask, cell.paddedSize(), cx, cy, alpha);
                    };
                    this.outside[i] = Math.max(0, d);
                    this.inside[i] = Math.max(0, -d);
                }
            }
            this.propagate(pixels, this.outside, 0);
            this.propagate(pixels, this.inside, 255);
            float scale = 128f / this.radius;
            for (int i = 0; i < pixels.length; i++) {
                float signed = this.inside[i] - this.outside[i];
                pixels[i] = (byte) Math.clamp(Math.round(128f + signed * scale), 0, 255);
            }
            return new SdfGlyphRasterizeResult(bounds.left(), bounds.top(), this.width, this.height, pixels);
        }

        private void propagate(byte[] coverage, float[] distance, int invert) {
            Arrays.fill(this.dx, 0, coverage.length, 0);
            Arrays.fill(this.dy, 0, coverage.length, 0);
            // Try both directions. Each sweep reads only already-visited neighbors, so an
            // unchanged pass leaves no new input for the preceding direction to propagate.
            this.sweep(coverage, distance, invert, 1);
            int step = -1;
            while (this.sweep(coverage, distance, invert, step)) {
                step = -step;
            }
        }

        private boolean sweep(byte[] coverage, float[] distance, int invert, int step) {
            boolean changed = false;
            int i = step > 0 ? 0 : coverage.length - 1;
            int stride = step * this.width;
            for (int y = 0; y < this.height; y++) {
                for (int x = 0; x < this.width; x++, i += step) {
                    if (distance[i] <= 0) continue;
                    if (x > 0) changed |= this.relax(coverage, distance, invert, i, i - step, step, 0);
                    if (y == 0) continue;
                    int previous = i - stride;
                    changed |= this.relax(coverage, distance, invert, i, previous, 0, step);
                    if (x > 0) changed |= this.relax(coverage, distance, invert, i, previous - step, step, step);
                    if (x + 1 < this.width) changed |= this.relax(coverage, distance, invert, i, previous + step, -step, step);
                }
            }
            return changed;
        }

        private boolean relax(byte[] coverage, float[] distance, int invert, int i, int neighbor, int sx, int sy) {
            if (distance[neighbor] >= this.radius) return false;
            int x = this.dx[neighbor] + sx;
            int y = this.dy[neighbor] + sy;
            if ((x == 0 && y == 0) || (x == this.dx[i] && y == this.dy[i])) return false;
            // The vector points from the original edge pixel to i, not just from the neighbor.
            int seed = i - x - y * this.width;
            int alpha = (coverage[seed] & 255) ^ invert;
            float candidate = vectorDistance(Math.abs(x), Math.abs(y), alpha);
            if (candidate >= distance[i]) return false;
            distance[i] = candidate;
            this.dx[i] = x;
            this.dy[i] = y;
            return true;
        }
    }
}
