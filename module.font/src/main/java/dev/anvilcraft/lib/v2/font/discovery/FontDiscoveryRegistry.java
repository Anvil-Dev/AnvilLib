package dev.anvilcraft.lib.v2.font.discovery;

import dev.anvilcraft.lib.v2.font.discovery.awt.AwtFontDiscovery;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * 按优先级排列的字体发现器注册表；修改会影响后续目录查询与图集创建请求。
 */
@ApiStatus.Internal
public final class FontDiscoveryRegistry {
    private static final List<IFontDiscovery> DEFAULTS = List.of(AwtFontDiscovery.INSTANCE);
    private static volatile List<IFontDiscovery> discoveries = DEFAULTS;

    private FontDiscoveryRegistry() {
    }

    /**
     * 在指定位置插入字体发现器。
     */
    public static synchronized void register(IFontDiscovery discovery, int position) {
        List<IFontDiscovery> updated = new ArrayList<>(discoveries);
        updated.add(position, discovery);
        setDiscoveries(updated);
    }

    /**
     * 移除指定字体发现器，若原本不存在则返回 {@code false}。
     */
    public static synchronized boolean unregister(IFontDiscovery discovery) {
        List<IFontDiscovery> updated = new ArrayList<>(discoveries);
        if (!updated.remove(discovery)) {
            return false;
        }
        setDiscoveries(updated);
        return true;
    }

    /**
     * 整体替换字体发现器列表，要求至少保留一个后端。
     */
    public static synchronized void setDiscoveries(List<? extends IFontDiscovery> updated) {
        if (updated.isEmpty()) {
            throw new IllegalArgumentException("At least one font discovery backend is required");
        }
        discoveries = List.copyOf(updated);
    }

    /**
     * 恢复为默认的 AWT 字体发现器。
     */
    public static synchronized void reset() {
        discoveries = DEFAULTS;
    }

    /**
     * 返回按优先级排序的不可变快照。
     */
    public static List<IFontDiscovery> discoveries() {
        return discoveries;
    }
}
