package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/** Converts antialiased glyph coverage to a signed distance field with EDTAA3. */
@Beta
public abstract class AbstractEdtaa3GlyphSource implements IGlyphSource {
    private static final float SQRT_TWO = (float) Math.sqrt(2);
    // Offsets 0..9 cover an eight-pixel spread plus one propagation step.
    private static final int TABLE_SIDE = 10;
    private static final float[] DISTANCES = buildDistanceTable();
    private static final ThreadLocal<Transform> WORKSPACE = new ThreadLocal<>();

    /**
     * Paint unsigned coverage (0..255) into a fresh, zeroed, row-major padded square.
     * The pen starts at (padding + originX, padding + baseline). Return false only for unsupported glyphs.
     */
    protected abstract boolean rasterize(int codepoint, GlyphCell cell, byte[] coverage);

    @Override
    public final byte @Nullable [] render(int codepoint, GlyphCell cell) {
        int size = cell.paddedSize();
        byte[] coverage = new byte[size * size];
        if (!this.rasterize(codepoint, cell, coverage)) return null;
        return toSdf(cell, coverage);
    }

    protected static byte[] toSdf(GlyphCell cell, byte[] coverage) {
        int size = cell.paddedSize();
        int first = 0;
        while (first < coverage.length && coverage[first] == 0) first++;
        if (first == coverage.length) return coverage;

        Transform transform = WORKSPACE.get();
        if (transform == null || transform.size != size) {
            transform = new Transform(size);
            WORKSPACE.set(transform);
        }
        transform.apply(coverage, cell.radius());
        return coverage;
    }

    private static float localDistance(byte[] coverage, int size, int i, int alpha) {
        int x = i % size;
        int left = x == 0 ? i : i - 1;
        int right = x == size - 1 ? i : i + 1;
        int up = i < size ? 0 : -size;
        int down = i >= coverage.length - size ? 0 : size;
        int diagonal = (coverage[right + down] & 255) - (coverage[left + up] & 255);
        int cross = (coverage[right + up] & 255) - (coverage[left + down] & 255);
        float gx = diagonal + cross + SQRT_TWO * ((coverage[right] & 255) - (coverage[left] & 255));
        float gy = diagonal - cross + SQRT_TWO * ((coverage[i + down] & 255) - (coverage[i + up] & 255));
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
        private final int size;
        private final float[] outside;
        private final float[] inside;
        private final int[] dx;
        private final int[] dy;
        private float radius;

        private Transform(int size) {
            this.size = size;
            this.outside = new float[size * size];
            this.inside = new float[size * size];
            this.dx = new int[size * size];
            this.dy = new int[size * size];
        }

        private void apply(byte[] coverage, float radius) {
            this.radius = radius;
            for (int i = 0; i < coverage.length; i++) {
                int alpha = coverage[i] & 255;
                // Complementing coverage reverses the gradient and negates its edge distance.
                float d = switch (alpha) {
                    case 0 -> radius;
                    case 255 -> -radius;
                    default -> localDistance(coverage, this.size, i, alpha);
                };
                this.outside[i] = Math.max(0, d);
                this.inside[i] = Math.max(0, -d);
            }
            this.propagate(coverage, this.outside, 0);
            this.propagate(coverage, this.inside, 255);
            float scale = 128f / radius;
            for (int i = 0; i < coverage.length; i++) {
                float signed = this.inside[i] - this.outside[i];
                coverage[i] = (byte) Math.clamp(Math.round(128f + signed * scale), 0, 255);
            }
        }

        private void propagate(byte[] coverage, float[] distance, int invert) {
            Arrays.fill(this.dx, 0);
            Arrays.fill(this.dy, 0);
            boolean changed;
            do {
                changed = this.sweep(coverage, distance, invert, 1);
                changed |= this.sweep(coverage, distance, invert, -1);
            } while (changed);
        }

        private boolean sweep(byte[] coverage, float[] distance, int invert, int step) {
            boolean changed = false;
            int i = step > 0 ? 0 : coverage.length - 1;
            int stride = step * this.size;
            for (int y = 0; y < this.size; y++) {
                for (int x = 0; x < this.size; x++, i += step) {
                    if (distance[i] <= 0) continue;
                    if (x > 0) changed |= this.relax(coverage, distance, invert, i, i - step, step, 0);
                    if (y == 0) continue;
                    int previous = i - stride;
                    changed |= this.relax(coverage, distance, invert, i, previous, 0, step);
                    if (x > 0) changed |= this.relax(coverage, distance, invert, i, previous - step, step, step);
                    if (x + 1 < this.size) changed |= this.relax(coverage, distance, invert, i, previous + step, -step, step);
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
            int seed = i - x - y * this.size;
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