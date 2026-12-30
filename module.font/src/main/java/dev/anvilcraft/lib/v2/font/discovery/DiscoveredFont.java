package dev.anvilcraft.lib.v2.font.discovery;

import dev.anvilcraft.lib.v2.font.FontSpec;
import org.jetbrains.annotations.ApiStatus;

import java.util.Objects;

/**
 * 可选字体面条目，包含稳定配置键、实际字体族以及用于配置界面分类的可选分组名。
 */
@ApiStatus.Internal
public record DiscoveredFont(String name, String family, String group, FontSpec font) {
    /**
     * 创建分组名与字体族名一致的条目。
     */
    public DiscoveredFont(String name, String family, FontSpec font) {
        this(name, family, family, font);
    }

    /**
     * 校验字段非空。
     */
    public DiscoveredFont {
        Objects.requireNonNull(name);
        Objects.requireNonNull(family);
        Objects.requireNonNull(group);
        Objects.requireNonNull(font);
    }
}
