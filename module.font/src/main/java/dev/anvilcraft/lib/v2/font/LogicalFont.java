package dev.anvilcraft.lib.v2.font;

import com.google.common.annotations.Beta;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Portable family aliases. Try installed physical faces in order, then let the next backend decide. */
@Beta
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

    public String family() { return this.family; }

    public List<String> families() { return this.families; }

    public FontSpec at(int style, float size) {
        return new FontSpec(this.family, style, size);
    }

    /** Prefer a matching regional CJK face when one is installed. */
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
            noto + region, "Noto Sans CJK " + region, "Microsoft YaHei", "PingFang SC", "WenQuanYi Micro Hei"
        ).distinct().toList();
    }

    static @Nullable LogicalFont forName(String name) {
        for (LogicalFont logical : values()) {
            if (logical.family.equalsIgnoreCase(name)) return logical;
        }
        return null;
    }
}
