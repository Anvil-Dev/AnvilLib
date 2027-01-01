package dev.anvilcraft.lib.v2.font;

import lombok.Getter;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/// AnvilLib 字体模块客户端配置（基于 NeoForge [ModConfigSpec]）。
public class AnvilLibFontConfig {
    public enum PixelFontRenderMode {
        SDF,
        SDF_BOX;

        public static final PixelFontRenderMode DEFAULT = SDF_BOX;
        static final List<PixelFontRenderMode> ENABLED = List.of(SDF, SDF_BOX);

        PixelFontRenderMode effective() {
            return ENABLED.contains(this) ? this : DEFAULT;
        }

        public PixelFontRenderMode next() {
            return ENABLED.get((ENABLED.indexOf(this) + 1) % ENABLED.size());
        }
    }

    /// NeoForge 客户端配置规范，由 [AnvilLibFont] 注册至 `config/anvillib/anvillib_font-client.toml`。
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.ConfigValue<List<? extends String>> FONTS_VALUE;
    private static final ModConfigSpec.EnumValue<PixelFontRenderMode> PIXEL_FONT_RENDER_MODE;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        FONTS_VALUE = builder
            .comment(
                "Ordered priority list of font families or font faces for AnvilLib SDF rendering.",
                "Earlier entries take precedence; missing glyphs fall back to later entries and finally the system default font.",
                "Leave empty to automatically use the system default font."
            )
            .defineListAllowEmpty("fonts", List.of(), () -> "", entry -> entry instanceof String);
        PIXEL_FONT_RENDER_MODE = builder
            .comment("Rendering mode for pixel fonts.")
            .defineEnum("pixelFontRenderMode", PixelFontRenderMode.DEFAULT, PixelFontRenderMode.ENABLED);
        SPEC = builder.build();
    }

    private volatile List<String> fonts = List.of();
    @Getter
    private volatile PixelFontRenderMode pixelFontRenderMode = PixelFontRenderMode.DEFAULT;

    public void setPixelFontRenderMode(PixelFontRenderMode mode) {
        this.apply(this.getFonts(), mode);
    }

    /// 返回当前配置的字体优先级列表（按优先级从高到低）；为空时表示自动使用系统默认字体。
    ///
    /// @return 规范化后的字体优先级列表
    public List<String> getFonts() {
        if (SPEC.isLoaded()) {
            return sanitizeFontList(FONTS_VALUE.get());
        }
        return this.fonts;
    }

    /// 设置并保存字体优先级列表。
    ///
    /// 会自动去除空白项并按大小写不敏感去重；当 NeoForge 配置已加载时同步写入配置文件。
    ///
    /// @param fonts 按优先级从高到低排列的字体名称列表
    public void setFonts(List<String> fonts) {
        this.apply(fonts, this.pixelFontRenderMode);
    }

    /// 一次性保存配置界面中的字体优先级和像素字体渲染方式。
    public void apply(List<String> fonts, PixelFontRenderMode mode) {
        List<String> sanitized = sanitizeFontList(fonts);
        PixelFontRenderMode effectiveMode = Objects.requireNonNull(mode).effective();
        this.pixelFontRenderMode = effectiveMode;
        this.fonts = sanitized;
        if (SPEC.isLoaded()) {
            FONTS_VALUE.set(new ArrayList<>(sanitized));
            PIXEL_FONT_RENDER_MODE.set(effectiveMode);
            SPEC.save();
        }
    }

    /// 规范化字体列表：裁剪首尾空白、过滤空字符串并按大小写不敏感去重。
    ///
    /// @param raw 原始字体集合
    /// @return 去重且保留原顺序的不可变字体名称列表
    public static List<String> sanitizeFontList(@Nullable Collection<?> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(raw.size());
        Set<String> seen = new LinkedHashSet<>();
        for (Object item : raw) {
            if (!(item instanceof String str)) {
                continue;
            }
            String trimmed = str.trim();
            if (!trimmed.isEmpty() && seen.add(trimmed.toLowerCase(Locale.ROOT))) {
                result.add(trimmed);
            }
        }
        return List.copyOf(result);
    }

    void syncFromSpec() {
        if (SPEC.isLoaded()) {
            this.fonts = sanitizeFontList(FONTS_VALUE.get());
            this.pixelFontRenderMode = PIXEL_FONT_RENDER_MODE.get().effective();
        }
    }

    /// 返回当前主字体的分组/族名称；未配置时返回系统默认字体族。
    ///
    /// @return 当前主字体族名称
    public String getFontFamily() {
        if (FontManager.isDedicatedServer()) {
            return LogicalFont.SANS_SERIF.family();
        }
        List<String> configured = this.getFonts();
        for (String entry : configured) {
            FontSpec spec = FontManager.INSTANCE.findFontSpec(entry);
            if (spec != null) {
                return FontManager.INSTANCE.getFamilyName(spec);
            }
        }
        return FontManager.INSTANCE.getDefaultFontFamily();
    }

    /// 返回当前主字体名称；未配置时返回系统默认字体名称。
    ///
    /// @return 当前主字体名称
    public String getFont() {
        if (FontManager.isDedicatedServer()) {
            return LogicalFont.SANS_SERIF.family();
        }
        List<String> configured = this.getFonts();
        for (String entry : configured) {
            FontSpec spec = FontManager.INSTANCE.findFontSpec(entry);
            if (spec != null) {
                return spec.name();
            }
        }
        return FontManager.INSTANCE.getDefaultFontName();
    }

    /// 设置主字体族（更新优先级列表首位并保存）。
    ///
    /// @param fontFamily 目标主字体族名称
    public void setFontFamily(String fontFamily) {
        this.replacePrimary(fontFamily);
    }

    /// 设置主字体名称（更新优先级列表首位并保存）。
    ///
    /// @param font 目标主字体名称
    public void setFont(String font) {
        this.replacePrimary(font);
    }

    private void replacePrimary(@Nullable String primary) {
        String trimmed = primary == null ? "" : primary.trim();
        if (trimmed.isEmpty()) {
            this.setFonts(List.of());
            return;
        }
        List<String> updated = new ArrayList<>();
        updated.add(trimmed);
        List<String> existing = this.getFonts();
        if (existing.size() > 1) {
            updated.addAll(existing.subList(1, existing.size()));
        }
        this.setFonts(updated);
    }
}
