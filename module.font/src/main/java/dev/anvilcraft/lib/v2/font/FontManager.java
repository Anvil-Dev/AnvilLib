package dev.anvilcraft.lib.v2.font;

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

import java.awt.AWTError;
import java.awt.Font;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * 管理可用字体目录、字体族分组与默认字体选择。
 */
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
        "Noto Sans CJK SC",
        "WenQuanYi Micro Hei",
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

    /**
     * 一次性发布完整字体目录，保证已有视图在后端变更后仍保持一致。
     */
    private static final class Catalog {
        final List<IFontDiscovery> discoveries;
        final Map<String, FontSpec> fontByName;
        final Map<FontSpec, String> familyByFont;
        final ImmutableSetMultimap<String, FontSpec> fontMultimap;
        final ImmutableSetMultimap<String, String> namesByFamily;
        final FontSpec defaultFont;
        final String defaultFontName;
        private final Map<String, Optional<FontSpec>> findCache = new ConcurrentHashMap<>();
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
                            if (fonts.putIfAbsent(entry.name(), entry.font()) != null) {
                                continue;
                            }
                            families.putIfAbsent(entry.font(), entry.family());
                            groupByFont.putIfAbsent(entry.font(), entry.group());
                            groups.put(entry.group(), entry.font());
                            names.put(entry.group(), entry.name());
                        }
                    } catch (RuntimeException | LinkageError | AWTError e) {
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
            FontSpec matched = this.find(name);
            return matched != null ? matched : this.defaultFont;
        }

        @Nullable
        FontSpec find(@Nullable String name) {
            if (name == null) {
                return null;
            }
            String query = name.trim();
            if (query.isEmpty()) {
                return null;
            }
            return this.findCache.computeIfAbsent(query, this::computeFind).orElse(null);
        }

        private Optional<FontSpec> computeFind(String query) {
            FontSpec exact = this.fontByName.get(query);
            if (exact != null) {
                return Optional.of(exact);
            }
            if (this.fontMultimap.containsKey(query)) {
                FontSpec familyMatch = FontManager.pickPreferredVariant(this.fontMultimap.get(query));
                if (familyMatch != null) {
                    return Optional.of(familyMatch);
                }
            }
            for (String family : this.fontMultimap.keySet()) {
                if (family.equalsIgnoreCase(query)) {
                    FontSpec familyMatch = FontManager.pickPreferredVariant(this.fontMultimap.get(family));
                    if (familyMatch != null) {
                        return Optional.of(familyMatch);
                    }
                }
            }
            List<FontSpec> ciMatches = new ArrayList<>();
            for (Map.Entry<String, FontSpec> entry : this.fontByName.entrySet()) {
                FontSpec spec = entry.getValue();
                if (query.equalsIgnoreCase(entry.getKey()) || query.equalsIgnoreCase(spec.name())) {
                    ciMatches.add(spec);
                }
            }
            if (!ciMatches.isEmpty()) {
                return Optional.ofNullable(FontManager.pickPreferredVariant(ciMatches));
            }
            List<FontSpec> prefixMatches = new ArrayList<>();
            for (Map.Entry<String, FontSpec> entry : this.fontByName.entrySet()) {
                FontSpec spec = entry.getValue();
                if (FontManager.matchesPreferredFont(entry.getKey(), query)
                    || FontManager.matchesPreferredFont(spec.name(), query)
                    || FontManager.matchesPreferredFont(this.familyByFont.get(spec), query)) {
                    prefixMatches.add(spec);
                }
            }
            if (!prefixMatches.isEmpty()) {
                return Optional.ofNullable(FontManager.pickPreferredVariant(prefixMatches));
            }
            FontSpec logical = FontSpec.fromLogicalName(query, FontSpec.PLAIN, 1);
            if (logical != null) {
                return Optional.of(logical);
            }
            List<FontSpec> englishMatches = new ArrayList<>();
            for (FontSpec spec : this.fontByName.values()) {
                try {
                    Font awt = FontSpec.toAwt(spec);
                    if (query.equalsIgnoreCase(awt.getFamily(Locale.ENGLISH))
                        || query.equalsIgnoreCase(awt.getFontName(Locale.ENGLISH))
                        || FontManager.matchesPreferredFont(awt.getFamily(Locale.ENGLISH), query)
                        || FontManager.matchesPreferredFont(awt.getFontName(Locale.ENGLISH), query)) {
                        englishMatches.add(spec);
                    }
                } catch (RuntimeException | LinkageError | AWTError ignored) {
                    // Ignore headless/AWT errors during fallback lookup.
                }
            }
            return englishMatches.isEmpty() ? Optional.empty() : Optional.ofNullable(FontManager.pickPreferredVariant(englishMatches));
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

    /**
     * 返回配置键到字体规格的不可变映射。
     */
    public Map<String, FontSpec> getFontSpecs() {
        return this.catalog().fontByName;
    }

    String getDefaultFontName() {
        return this.catalog().defaultFontName;
    }

    /**
     * 返回默认选中的字体规格。
     */
    public FontSpec getDefaultFontSpec() {
        return this.catalog().defaultFont;
    }

    /**
     * 按配置键或名称查找字体规格；未找到时回退为默认字体规格。
     */
    public FontSpec getFontSpec(@Nullable String name) {
        return this.catalog().lookup(name);
    }

    /**
     * 按字体面名称、字体族名称或前缀匹配查找字体规格；未找到时返回 {@code null}。
     *
     * @param query 待查找的字体面或字体族名称
     * @return 匹配的字体规格；未找到时返回 {@code null}
     */
    public @Nullable FontSpec findFontSpec(@Nullable String query) {
        return this.catalog().find(query);
    }

    /**
     * 检查给定字体族或字体面名称在当前系统中是否可解析。
     *
     * @param query 待检查的字体面或字体族名称
     * @return 可解析时返回 {@code true}
     */
    public boolean isFontInstalled(@Nullable String query) {
        return this.findFontSpec(query) != null;
    }

    /**
     * 将配置的字体名称列表解析为去重后的有序 {@link FontSpec} 回退链，末尾始终附加系统默认字体。
     *
     * @param requestedNames 按优先级从高到低排列的字体名称列表
     * @return 去重后的有序字体回退链
     */
    public List<FontSpec> resolveFontChain(List<String> requestedNames) {
        Catalog catalog = this.catalog();
        List<FontSpec> chain = new ArrayList<>(requestedNames.size() + 1);
        Set<String> seenNames = new LinkedHashSet<>();
        for (String name : requestedNames) {
            FontSpec resolved = catalog.find(name);
            if (resolved != null && seenNames.add(resolved.name())) {
                chain.add(resolved);
            }
        }
        if (seenNames.add(catalog.defaultFont.name())) {
            chain.add(catalog.defaultFont);
        }
        return List.copyOf(chain);
    }

    /**
     * 按大小写不敏感子串过滤字体族列表，并将前缀匹配排在普通包含匹配之前。
     *
     * @param allFamilies 全部候选字体族名称
     * @param query       搜索关键字
     * @return 过滤并按前缀优先排序后的字体族列表
     */
    public static List<String> filterFontFamilies(List<String> allFamilies, String query) {
        String trimmed = query.trim();
        if (trimmed.isEmpty()) {
            return allFamilies;
        }
        String needle = trimmed.toLowerCase(Locale.ROOT);
        List<String> prefixMatches = new ArrayList<>();
        List<String> containsMatches = new ArrayList<>();
        for (String family : allFamilies) {
            String lower = family.toLowerCase(Locale.ROOT);
            if (lower.startsWith(needle)) {
                prefixMatches.add(family);
            } else if (lower.contains(needle)) {
                containsMatches.add(family);
            }
        }
        if (containsMatches.isEmpty()) {
            return prefixMatches;
        }
        prefixMatches.addAll(containsMatches);
        return prefixMatches;
    }

    public Collection<String> getFamilyNames() {
        return this.catalog().fontMultimap.keySet();
    }

    /**
     * 返回指定字体规格所属的分组名称。
     */
    public String getFamilyName(FontSpec font) {
        return this.catalog().familyByFont.getOrDefault(font, font.name());
    }

    /**
     * 返回 AWT 字体所属的分组名称。
     *
     * @deprecated 请改用 {@link FontManager#getFamilyName(FontSpec)}。
     */
    @Deprecated(forRemoval = true)
    public String getFamilyName(Font font) {
        return this.catalog().familyByFont.getOrDefault(FontSpec.fromAwt(font), font.getFontName());
    }

    public String getDefaultFontFamily() {
        Catalog catalog = this.catalog();
        return catalog.familyByFont.getOrDefault(catalog.defaultFont, catalog.defaultFont.name());
    }

    public Collection<String> getFamilyFontNames(String familyName) {
        return this.catalog().namesByFamily.get(familyName);
    }

    // 兼容旧版基于 AWT Font 的调用入口。

    /**
     * 返回名称到 AWT 字体的映射。
     *
     * @deprecated 请改用 {@link FontManager#getFontSpecs()}。
     */
    @Deprecated(forRemoval = true)
    public Map<String, Font> getFontByName() {
        return Maps.transformValues(this.getFontSpecs(), FontSpec::toAwt);
    }

    /**
     * 返回 AWT 字体到分组名称的映射。
     *
     * @deprecated 请对 {@link FontManager#getFontSpecs()} 中的条目改用 {@link FontManager#getFamilyName(FontSpec)}。
     */
    @Deprecated(forRemoval = true)
    public Map<Font, String> getFamilyByFont() {
        Map<Font, String> result = new HashMap<>();
        this.catalog().familyByFont.forEach((font, family) -> result.put(FontSpec.toAwt(font), family));
        return result;
    }

    /**
     * 返回分组名称到 AWT 字体集合的映射。
     *
     * @deprecated 请改用 {@link FontManager#getFamilyNames()} 与 {@link FontManager#getFamilyFontNames(String)}。
     */
    @Deprecated(forRemoval = true)
    public Multimap<String, Font> getFontMultimap() {
        return Multimaps.transformValues(this.catalog().fontMultimap, FontSpec::toAwt);
    }

    /**
     * 返回默认 AWT 字体。
     *
     * @deprecated 请改用 {@link FontManager#getDefaultFontSpec()}。
     */
    @Deprecated(forRemoval = true)
    public Font getDefaultFont() {
        return this.catalog().defaultAwtFont();
    }

    /**
     * 按名称查找 AWT 字体。
     *
     * @deprecated 请改用 {@link FontManager#getFontSpec(String)}。
     */
    @Deprecated(forRemoval = true)
    public Font getFont(@Nullable String name) {
        Catalog catalog = this.catalog();
        FontSpec spec = catalog.lookup(name);
        return spec == catalog.defaultFont ? catalog.defaultAwtFont() : FontSpec.toAwt(spec);
    }
}
