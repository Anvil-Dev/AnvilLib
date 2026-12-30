package dev.anvilcraft.lib.v2.font;

import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 可移植的逻辑字体族别名；按顺序尝试已安装的物理字体，缺字时由备用字体或后续后端处理。
 */
public enum LogicalFont {
    SANS_SERIF("SansSerif", List.of("Noto Sans", "Arial", "Helvetica", "DejaVu Sans", "Liberation Sans")),
    SERIF("Serif", List.of("Noto Serif", "Times New Roman", "Times", "DejaVu Serif", "Liberation Serif")),
    MONOSPACED("Monospaced", List.of(
        "Noto Sans Mono", "Consolas", "Menlo", "DejaVu Sans Mono", "Liberation Mono", "Courier New"
    )),
    DIALOG("Dialog", SANS_SERIF.families),
    DIALOG_INPUT("DialogInput", MONOSPACED.families);

    private final String family;
    private final List<String> families;

    LogicalFont(String family, List<String> families) {
        this.family = family;
        this.families = families;
    }

    /**
     * 返回逻辑字体族名称。
     */
    public String family() {
        return this.family;
    }

    /**
     * 返回按优先级排列的候选物理字体族列表。
     */
    public List<String> families() {
        return this.families;
    }

    /**
     * 生成指定样式与字号的字体规格。
     */
    public FontSpec at(int style, float size) {
        return new FontSpec(this.family, style, size);
    }

    /**
     * 按当前系统区域返回优先尝试的 CJK 备用字体族列表。
     */
    @ApiStatus.Internal
    public List<String> fallbackFamilies() {
        String region = switch (Locale.getDefault().getLanguage()) {
            case "ja" -> "JP";
            case "ko" -> "KR";
            case "zh" -> switch (Locale.getDefault().getCountry()) {
                case "TW", "MO" -> "TC";
                case "HK" -> "HK";
                default -> "SC";
            };
            default -> "SC";
        };
        String noto = switch (this) {
            case SERIF -> "Noto Serif CJK ";
            case MONOSPACED, DIALOG_INPUT -> "Noto Sans Mono CJK ";
            default -> "Noto Sans CJK ";
        };
        return Stream.of(
            noto + region,
            "Noto Sans CJK " + region,
            "Noto Sans CJK SC",
            "Noto Sans CJK TC",
            "Noto Sans CJK HK",
            "Noto Sans CJK JP",
            "Noto Sans CJK KR",
            "HarmonyOS Sans SC",
            "Microsoft YaHei",
            "PingFang SC",
            "WenQuanYi Micro Hei"
        ).distinct().toList();
    }

    /**
     * 返回适合作为该字体规格缺字回退来源的逻辑字体族。
     */
    @ApiStatus.Internal
    public static LogicalFont fallbackFor(FontSpec font) {
        LogicalFont logical = font.logicalFamily();
        if (logical != null) {
            return logical;
        }
        String lowerName = font.name().toLowerCase(Locale.ROOT);
        if (
            lowerName.contains("mono")
                || lowerName.contains("consolas")
                || lowerName.contains("menlo")
                || lowerName.contains("courier")
                || lowerName.contains("等宽")
        ) {
            return MONOSPACED;
        }
        if (
            (lowerName.contains("serif") && !lowerName.contains("sans"))
                || lowerName.contains("times")
                || lowerName.contains("song")
                || lowerName.contains("ming")
                || lowerName.contains("宋体")
                || lowerName.contains("明体")
        ) {
            return SERIF;
        }
        return SANS_SERIF;
    }

    static @Nullable LogicalFont forName(String name) {
        for (LogicalFont logical : values()) {
            if (logical.family.equalsIgnoreCase(name)) {
                return logical;
            }
        }
        return null;
    }
}
