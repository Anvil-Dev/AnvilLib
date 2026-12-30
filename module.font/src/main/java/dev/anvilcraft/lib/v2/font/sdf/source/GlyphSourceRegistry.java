package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * 按优先级排列的 {@link IGlyphSourceFactory} 后端注册表。
 *
 * 默认顺序为 FreeType、AWT、STB。由于 AWT 会无条件接受大多数字体，STB 在 AWT 不可用或返回空时充当回退，
 * 也可通过 {@link GlyphSourceRegistry#setFactories(List)} 或 {@link GlyphSourceRegistry#unregister(IGlyphSourceFactory)} 显式选用。
 */
@ApiStatus.Internal
public final class GlyphSourceRegistry {
    private static final List<IGlyphSourceFactory> DEFAULT_FACTORIES = List.of(
        FreeTypeGlyphSourceFactory.INSTANCE,
        AwtGlyphSourceFactory.INSTANCE,
        StbGlyphSourceFactory.INSTANCE
    );
    private static volatile List<IGlyphSourceFactory> factories = DEFAULT_FACTORIES;

    private GlyphSourceRegistry() {
    }

    /**
     * 在指定从零开始的位置插入工厂（传入列表长度则追加至末尾）；已创建的图集保留原有顺序。
     */
    public static synchronized void register(IGlyphSourceFactory factory, int position) {
        List<IGlyphSourceFactory> updated = new ArrayList<>(factories);
        updated.add(position, factory);
        factories = List.copyOf(updated);
    }

    /**
     * 从默认链中移除指定工厂；禁止移除最后一个剩余工厂。
     */
    public static synchronized boolean unregister(IGlyphSourceFactory factory) {
        List<IGlyphSourceFactory> updated = new ArrayList<>(factories);
        boolean removed = updated.remove(factory);
        if (!removed) {
            return false;
        }
        if (updated.isEmpty()) {
            throw new IllegalArgumentException("At least one glyph source factory is required");
        }
        factories = List.copyOf(updated);
        return true;
    }

    /**
     * 替换默认工厂顺序；已创建的图集保留原有顺序。
     */
    public static synchronized void setFactories(List<? extends IGlyphSourceFactory> updated) {
        if (updated.isEmpty()) {
            throw new IllegalArgumentException("At least one glyph source factory is required");
        }
        factories = List.copyOf(updated);
    }

    /**
     * 恢复默认的 FreeType、AWT、STB 工厂顺序。
     */
    public static synchronized void reset() {
        factories = DEFAULT_FACTORIES;
    }

    /**
     * 返回按优先级排序的不可变快照。
     */
    public static List<IGlyphSourceFactory> factories() {
        return factories;
    }
}