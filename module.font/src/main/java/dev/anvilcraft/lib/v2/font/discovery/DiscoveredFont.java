package dev.anvilcraft.lib.v2.font.discovery;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;

import java.util.Objects;

/**
 * A selectable face with a stable configuration key and its actual font family.
 * The optional separate group preserves existing configuration screen categories.
 */
@Beta
public record DiscoveredFont(String name, String family, String group, FontSpec font) {
    public DiscoveredFont(String name, String family, FontSpec font) {
        this(name, family, family, font);
    }

    public DiscoveredFont {
        Objects.requireNonNull(name);
        Objects.requireNonNull(family);
        Objects.requireNonNull(group);
        Objects.requireNonNull(font);
    }
}
