package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * 字形源工厂接口，用于按字体请求创建对应的 {@link IGlyphSource}。
 */
@ApiStatus.Internal
@FunctionalInterface
public interface IGlyphSourceFactory {
    /**
     * 在度量线程上调用；返回 {@code null} 表示拒绝处理该字体。
     */
    @Nullable IGlyphSource create(FontSpec font);

    /**
     * 兼容旧版接收 AWT {@code Font} 的工厂入口。
     *
     * @deprecated 请改用 {@link IGlyphSourceFactory#create(FontSpec)}。
     */
    @Deprecated(forRemoval = true)
    default @Nullable IGlyphSource create(Font font) {
        return this.create(FontSpec.fromAwt(font));
    }

    /**
     * 依赖文件的工厂按图集请求时捕获的字体发现顺序查找字体文件。
     */
    default @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries) {
        return invoke(this, font);
    }

    /**
     * 在图集构造期间于多个工厂之间共享已映射的原生字体文件数据。
     */
    @ApiStatus.Internal
    default @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries, FontFileCache files) {
        return this.create(font, discoveries);
    }

    /**
     * 调用工厂创建字形源，并对仅实现旧版 {@code create(Font)} 的已编译实现执行回退。
     */
    static @Nullable IGlyphSource invoke(IGlyphSourceFactory factory, FontSpec font) {
        try {
            return factory.create(font);
        } catch (AbstractMethodError error) {
            // 仅对未实现 create(FontSpec) 的旧版二进制类回退，避免掩盖新实现内部的错误。
            try {
                if (!Modifier.isAbstract(factory.getClass().getMethod("create", FontSpec.class).getModifiers())) {
                    throw error;
                }
            } catch (NoSuchMethodException ignored) {
                throw error;
            }
            return factory.create(FontSpec.toAwt(font));
        }
    }
}
