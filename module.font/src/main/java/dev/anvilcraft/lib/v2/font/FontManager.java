package dev.anvilcraft.lib.v2.font;

import com.google.common.annotations.Beta;
import com.google.common.collect.ImmutableSetMultimap;
import com.google.common.collect.Maps;
import com.google.common.collect.Multimap;
import com.google.common.collect.Multimaps;
import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import lombok.extern.slf4j.Slf4j;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

@Beta
@Slf4j
public class FontManager {
    private static final List<String> DEFAULT_FONTS = List.of(
        "HarmonyOS Sans SC",
        "Microsoft YaHei",
        "微软雅黑",
        "PingFang SC",
        "PingFang",
        "苹方-简",
        "苹方",
        "Cantarell",
        "Noto Sans"
    );
    private static final List<String> NON_REGULAR_STYLE_TOKENS = List.of(
        "bold",
        "italic",
        "oblique",
        "light",
        "thin",
        "medium",
        "heavy",
        "black",
        "narrow",
        "condensed",
        "粗",
        "细",
        "斜",
        "中"
    );
    public static final FontManager INSTANCE = new FontManager(FontManager::isDedicatedServer, FontDiscoveryRegistry::discoveries);

    private final BooleanSupplier dedicatedServerSupplier;
    private final Supplier<List<IFontDiscovery>> discoveries;
    private volatile @Nullable Catalog current;

    FontManager(BooleanSupplier dedicatedServerSupplier, IFontDiscovery discovery) {
        List<IFontDiscovery> snapshot = List.of(discovery);
        this.dedicatedServerSupplier = dedicatedServerSupplier;
        this.discoveries = () -> snapshot;
    }

    private FontManager(BooleanSupplier dedicatedServerSupplier, Supplier<List<IFontDiscovery>> discoveries) {
        this.dedicatedServerSupplier = dedicatedServerSupplier;
        this.discoveries = discoveries;
    }

    static boolean isDedicatedServer() {
        FMLLoader loader = FMLLoader.getCurrentOrNull();
        return loader != null && loader.getDist() == Dist.DEDICATED_SERVER;
    }

    private Catalog catalog() {
        Catalog cached = this.current;
        if (cached != null && cached.discoveries == this.discoveries.get()) return cached;
        synchronized (this) {
            List<IFontDiscovery> snapshot = this.discoveries.get();
            cached = this.current;
            if (cached == null || cached.discoveries != snapshot) {
                cached = new Catalog(snapshot, this.dedicatedServerSupplier.getAsBoolean());
                this.current = cached;
            }
            return cached;
        }
    }

    /** Publish a complete catalog at once so existing views survive backend changes. */
    private static final class Catalog {
        final List<IFontDiscovery> discoveries;
        final Map<String, FontSpec> fontByName;
        final Map<FontSpec, String> familyByFont;
        final ImmutableSetMultimap<String, FontSpec> fontMultimap;
        final ImmutableSetMultimap<String, String> namesByFamily;
        final FontSpec defaultFont;
        final String defaultFontName;
        private @Nullable Font defaultAwtFont;

        Catalog(List<IFontDiscovery> discoveries, boolean dedicatedServer) {
            this.discoveries = discoveries;
            Map<String, FontSpec> fonts = new HashMap<>();
            Map<FontSpec, String> families = new HashMap<>();
            Map<FontSpec, String> groupByFont = new HashMap<>();
            var groups = ImmutableSetMultimap.<String, FontSpec>builder();
            var names = ImmutableSetMultimap.<String, String>builder();
            if (!dedicatedServer) {
                for (IFontDiscovery discovery : discoveries) {
                    try {
                        for (DiscoveredFont entry : discovery.discover()) {
                            if (fonts.putIfAbsent(entry.name(), entry.font()) != null) continue;
                            families.putIfAbsent(entry.font(), entry.family());
                            groupByFont.putIfAbsent(entry.font(), entry.group());
                            groups.put(entry.group(), entry.font());
                            names.put(entry.group(), entry.name());
                        }
                    } catch (RuntimeException | LinkageError e) {
                        log.warn("Failed to discover fonts with {}", discovery, e);
                    }
                }
            }
            this.fontByName = Map.copyOf(fonts);
            this.familyByFont = Map.copyOf(groupByFont);
            this.fontMultimap = groups.build();
            this.namesByFamily = names.build();
            this.defaultFont = selectDefault(this.fontByName, this.fontMultimap, families);
            this.defaultFontName = fonts.entrySet().stream()
                .filter(entry -> entry.getValue() == this.defaultFont)
                .map(Map.Entry::getKey)
                .min(String::compareTo)
                .orElse(this.defaultFont.name());
        }

        synchronized Font defaultAwtFont() {
            if (this.defaultAwtFont == null) this.defaultAwtFont = FontSpec.toAwt(this.defaultFont);
            return this.defaultAwtFont;
        }

        FontSpec lookup(@Nullable String name) {
            if (name == null) return this.defaultFont;
            FontSpec exact = this.fontByName.get(name);
            if (exact != null) return exact;
            FontSpec logical = FontSpec.fromLogicalName(name, FontSpec.PLAIN, 1);
            return logical != null ? logical : this.defaultFont;
        }
    }

    private static FontSpec selectDefault(
        Map<String, FontSpec> fontByName, Multimap<String, FontSpec> fontMultimap, Map<FontSpec, String> families
    ) {
        for (String preferred : FontManager.DEFAULT_FONTS) {
            FontSpec exact = fontByName.get(preferred);
            if (exact != null) {
                return exact;
            }
            if (fontMultimap.containsKey(preferred)) {
                FontSpec familyMatch = FontManager.pickPreferredVariant(fontMultimap.get(preferred));
                if (familyMatch != null) {
                    return familyMatch;
                }
            }
            List<FontSpec> prefixMatches = new ArrayList<>();
            for (FontSpec font : fontByName.values()) {
                if (
                    FontManager.matchesPreferredFont(font.name(), preferred)
                        || FontManager.matchesPreferredFont(families.get(font), preferred)
                ) {
                    prefixMatches.add(font);
                }
            }
            FontSpec prefixMatch = FontManager.pickPreferredVariant(prefixMatches);
            if (prefixMatch != null) {
                return prefixMatch;
            }
        }
        FontSpec sansSerif = fontByName.get(LogicalFont.SANS_SERIF.family());
        if (sansSerif != null) {
            return sansSerif;
        }
        FontSpec dialog = fontByName.get(LogicalFont.DIALOG.family());
        if (dialog != null) {
            return dialog;
        }
        return fontByName.values()
            .stream()
            .min(Comparator.comparing(FontSpec::name))
            .orElseGet(() -> new FontSpec(LogicalFont.SANS_SERIF.family(), FontSpec.PLAIN, 1));
    }

    private static boolean matchesPreferredFont(@Nullable String candidate, String preferred) {
        if (candidate == null || candidate.length() < preferred.length()) {
            return false;
        }
        if (candidate.equalsIgnoreCase(preferred)) {
            return true;
        }
        if (!candidate.regionMatches(true, 0, preferred, 0, preferred.length())) {
            return false;
        }
        char next = candidate.charAt(preferred.length());
        return next == ' ' || next == '-' || next == '_';
    }

    private static @Nullable FontSpec pickPreferredVariant(Collection<FontSpec> candidates) {
        return candidates.stream()
            .min(
                Comparator.comparingInt(FontManager::variantRank)
                    .thenComparingInt(font -> font.name().length())
                    .thenComparing(FontSpec::name)
            )
            .orElse(null);
    }

    private static int variantRank(FontSpec font) {
        String lowerName = font.name().toLowerCase(Locale.ROOT);
        if (lowerName.endsWith(" regular") || lowerName.endsWith("-regular") || lowerName.contains("常规")) {
            return 0;
        }
        if (font.style() == FontSpec.PLAIN) {
            for (String token : FontManager.NON_REGULAR_STYLE_TOKENS) {
                if (lowerName.contains(token)) {
                    return 2;
                }
            }
            return 1;
        }
        return 2;
    }

    public Map<String, FontSpec> getFontSpecs() {
        return catalog().fontByName;
    }

    String getDefaultFontName() {
        return catalog().defaultFontName;
    }

    public FontSpec getDefaultFontSpec() {
        return catalog().defaultFont;
    }

    public FontSpec getFontSpec(@Nullable String name) {
        return catalog().lookup(name);
    }

    public Collection<String> getFamilyNames() {
        return catalog().fontMultimap.keySet();
    }

    public String getFamilyName(FontSpec font) {
        return catalog().familyByFont.getOrDefault(font, font.name());
    }

    public String getDefaultFontFamily() {
        Catalog catalog = catalog();
        return catalog.familyByFont.getOrDefault(catalog.defaultFont, catalog.defaultFont.name());
    }

    public Collection<String> getFamilyFontNames(String familyName) {
        return catalog().namesByFamily.get(familyName);
    }

    // Compatibility accessors for clients compiled against the AWT API.
    /** @deprecated Use {@link #getFontSpecs()}. */
    @Deprecated(forRemoval = true)
    public Map<String, Font> getFontByName() {
        return Maps.transformValues(this.getFontSpecs(), FontSpec::toAwt);
    }

    /** @deprecated Use {@link #getFamilyName(FontSpec)} for each spec in {@link #getFontSpecs()}. */
    @Deprecated(forRemoval = true)
    public Map<Font, String> getFamilyByFont() {
        Map<Font, String> result = new HashMap<>();
        catalog().familyByFont.forEach((font, family) -> result.put(FontSpec.toAwt(font), family));
        return result;
    }

    /** @deprecated Use {@link #getFamilyNames()} and {@link #getFamilyFontNames(String)}. */
    @Deprecated(forRemoval = true)
    public Multimap<String, Font> getFontMultimap() {
        return Multimaps.transformValues(catalog().fontMultimap, FontSpec::toAwt);
    }

    /** @deprecated Use {@link #getDefaultFontSpec()}. */
    @Deprecated(forRemoval = true)
    public Font getDefaultFont() {
        return catalog().defaultAwtFont();
    }

    /** @deprecated Use {@link #getFamilyName(FontSpec)}. */
    @Deprecated(forRemoval = true)
    public String getFamilyName(Font font) {
        return catalog().familyByFont.getOrDefault(FontSpec.fromAwt(font), font.getFontName());
    }

    /** @deprecated Use {@link #getFontSpec(String)}. */
    @Deprecated(forRemoval = true)
    public Font getFont(@Nullable String name) {
        Catalog catalog = catalog();
        FontSpec spec = catalog.lookup(name);
        return spec == catalog.defaultFont ? catalog.defaultAwtFont() : FontSpec.toAwt(spec);
    }
}
