package dev.anvilcraft.lib.v2.font.discovery;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Collection;

/**
 * 字体发现后端接口；度量线程可能针对不同样式并发调用同一实现。
 */
@ApiStatus.Internal
@FunctionalInterface
public interface IFontDiscovery {
    /**
     * 枚举可选字体面；同一配置键由最先发布的后端胜出。
     */
    Collection<DiscoveredFont> discover();

    /**
     * 独立于枚举过程查找物理字体文件；返回 {@code null} 表示继续尝试下一后端。
     */
    default @Nullable FontFile find(FontSpec font) {
        return null;
    }
}
