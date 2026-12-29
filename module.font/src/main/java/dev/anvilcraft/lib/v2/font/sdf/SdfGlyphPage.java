package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.ALFont;
import lombok.AccessLevel;
import lombok.Getter;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.IndexColorModel;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** A page of immutable glyph cells, with short synchronized publication/snapshot operations. */
@ApiStatus.Internal
public final class SdfGlyphPage {
    private static final AtomicLong NEXT_ID = new AtomicLong();
    private static final int SIZE = SdfGlyphAtlas.PAGE_SIZE;
    private static final IndexColorModel DISTANCE_COLORS = distanceColors();

    @Getter(AccessLevel.PACKAGE)
    private final Identifier pageId = ALFont.of("dynamic/sdf_atlas/" + NEXT_ID.getAndIncrement());
    private final SkylinePacker packer = new SkylinePacker(SIZE, SIZE);

    @Getter(AccessLevel.PACKAGE)
    private final BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_BYTE_INDEXED, DISTANCE_COLORS);
    private final byte[] pixels = ((DataBufferByte) this.image.getRaster().getDataBuffer()).getData();

    private final AtomicInteger version = new AtomicInteger();

    @Getter(AccessLevel.PACKAGE)
    private volatile @Nullable Identifier textureId;

    @Getter(AccessLevel.PACKAGE)
    private volatile boolean dirty = true;

    private int minX = SIZE;
    private int minY = SIZE;
    private int maxX;
    private int maxY;

    // SharedGlyphStorage serializes all reservation calls.
    SkylinePacker.@Nullable Position tryPlace(int width, int height) {
        return this.packer.tryPlace(width, height);
    }

    // RED8 stores distances, not luminance. Keep getRGB() and upload bytes identical.
    private static IndexColorModel distanceColors() {
        byte[] values = new byte[256];
        for (int i = 0; i < values.length; i++) values[i] = (byte) i;
        return new IndexColorModel(8, values.length, values, values, values);
    }

    int getVersion() {
        return this.version.get();
    }

    synchronized void writeGlyph(int x, int y, SdfGlyphRaster glyph) {
        for (int row = 0; row < glyph.height(); row++) {
            System.arraycopy(glyph.pixels(), row * glyph.width(), this.pixels, (y + row) * SIZE + x, glyph.width());
        }
        // Newly reserved guard pixels remain zero for the lifetime of the page.
        this.markDirty(x, y, glyph.width(), glyph.height());
    }

    private void markDirty(int x, int y, int width, int height) {
        this.minX = Math.min(this.minX, x);
        this.minY = Math.min(this.minY, y);
        this.maxX = Math.max(this.maxX, x + width);
        this.maxY = Math.max(this.maxY, y + height);
        this.version.incrementAndGet();
        this.dirty = true;
    }

    /** Compatibility hook for callers that explicitly invalidate a page. */
    public synchronized void updateHash() {
        this.markDirty(0, 0, SIZE, SIZE);
    }

    /** Copy only changed pixels; neither SDF computation nor native allocation holds this lock. */
    synchronized @Nullable Upload snapshot(boolean full) {
        if (!full && (!this.dirty || this.maxX <= this.minX || this.maxY <= this.minY)) return null;
        int x = full ? 0 : this.minX;
        int y = full ? 0 : this.minY;
        int width = full ? SIZE : this.maxX - x;
        int height = full ? SIZE : this.maxY - y;
        byte[] copy = new byte[width * height];
        for (int row = 0; row < height; row++) {
            System.arraycopy(this.pixels, (y + row) * SIZE + x, copy, row * width, width);
        }
        return new Upload(this.getVersion(), x, y, width, height, copy);
    }

    synchronized void uploaded(Upload upload) {
        this.textureId = this.pageId;
        // A worker may have published another cell during the GPU upload. Keep it dirty.
        if (this.getVersion() != upload.version()) return;
        this.minX = SIZE;
        this.minY = SIZE;
        this.maxX = 0;
        this.maxY = 0;
        this.dirty = false;
    }

    record Upload(int version, int x, int y, int width, int height, byte[] pixels) {}
}
