package dev.anvilcraft.lib.v2.font;

import com.google.common.annotations.Beta;
import com.google.common.collect.Multimap;
import com.google.common.collect.MultimapBuilder;
import lombok.extern.slf4j.Slf4j;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
        "Noto Sans CJK SC",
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
    public static final FontManager INSTANCE = new FontManager();
    private final BooleanSupplier dedicatedServerSupplier;
    private final Supplier<Font[]> fontSupplier;
    private final Map<String, Font> fontByName = new HashMap<>();
    private final Map<Font, String> familyByFont = new HashMap<>();
    private final Multimap<String, Font> fontMultimap = MultimapBuilder.hashKeys().hashSetValues().build();
    private List<Font> fallbackFonts = List.of();
    private volatile @Nullable Font defaultFont;
    private volatile boolean initialized;

    private FontManager() {
        this(
            FontManager::isDedicatedServer,
            () -> GraphicsEnvironment.getLocalGraphicsEnvironment().getAllFonts()
        );
    }

    FontManager(BooleanSupplier dedicatedServerSupplier, Supplier<Font[]> fontSupplier) {
        this.dedicatedServerSupplier = dedicatedServerSupplier;
        this.fontSupplier = fontSupplier;
    }

    static boolean isDedicatedServer() {
        FMLLoader loader = FMLLoader.getCurrentOrNull();
        return loader != null && loader.getDist() == Dist.DEDICATED_SERVER;
    }

    private void ensureInitialized() {
        if (this.initialized) {
            return;
        }
        synchronized (this) {
            if (this.initialized) {
                return;
            }
            if (this.dedicatedServerSupplier.getAsBoolean()) {
                this.initialized = true;
                return;
            }
            Font[] allFonts = this.fontSupplier.get();
            for (Font font : allFonts) {
                this.fontByName.put(font.getFontName(), font);
            }
            Multimap<String, Font> processed = FontTrieNode.process(this.fontByName.values());
            this.fontMultimap.putAll(processed);
            log.info("fontMultimap: {}", this.fontMultimap);
            this.fontMultimap.forEach((k, v) -> this.familyByFont.put(v, k));
            this.fallbackFonts = selectFonts(this.fontByName, this.fontMultimap);
            this.defaultFont = this.fallbackFonts.getFirst();
            this.initialized = true;
        }
    }

    static Font selectDefaultFont(Map<String, Font> fontByName, Multimap<String, Font> fontMultimap) {
        return selectFonts(fontByName, fontMultimap).getFirst();
    }

    private static List<Font> selectFonts(Map<String, Font> fontByName, Multimap<String, Font> fontMultimap) {
        Set<Font> candidates = new LinkedHashSet<>();
        for (String preferred : FontManager.DEFAULT_FONTS) {
            Font exact = fontByName.get(preferred);
            if (exact != null) {
                candidates.add(exact);
                continue;
            }
            if (fontMultimap.containsKey(preferred)) {
                Font familyMatch = FontManager.pickPreferredVariant(fontMultimap.get(preferred));
                if (familyMatch != null) {
                    candidates.add(familyMatch);
                    continue;
                }
            }
            List<Font> prefixMatches = new ArrayList<>();
            for (Font font : fontByName.values()) {
                if (
                    FontManager.matchesPreferredFont(font.getFontName(), preferred)
                        || FontManager.matchesPreferredFont(font.getFamily(), preferred)
                ) {
                    prefixMatches.add(font);
                }
            }
            Font prefixMatch = FontManager.pickPreferredVariant(prefixMatches);
            if (prefixMatch != null) {
                candidates.add(prefixMatch);
            }
        }
        if (candidates.isEmpty()) {
            candidates.add(selectSystemDefault(fontByName));
        }

        candidates.add(new Font(Font.SANS_SERIF, Font.PLAIN, 1));
        candidates.add(new Font(Font.DIALOG, Font.PLAIN, 1));
        return List.copyOf(candidates);
    }

    private static Font selectSystemDefault(Map<String, Font> fontByName) {
        Font sansSerif = fontByName.get(Font.SANS_SERIF);
        if (sansSerif != null) {
            return sansSerif;
        }
        Font dialog = fontByName.get(Font.DIALOG);
        if (dialog != null) {
            return dialog;
        }
        return fontByName.values()
            .stream()
            .min(Comparator.comparing(Font::getFontName))
            .orElseGet(() -> new Font(Font.SANS_SERIF, Font.PLAIN, 1));
    }

    public List<Font> getFallbackFonts(Font primary) {
        this.ensureInitialized();
        return this.fallbackFonts.stream()
            .map(font -> font.deriveFont(primary.getStyle(), primary.getSize2D()))
            .filter(font -> !font.equals(primary))
            .distinct()
            .toList();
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

    private static @Nullable Font pickPreferredVariant(Collection<Font> candidates) {
        return candidates.stream()
            .min(
                Comparator.comparingInt(FontManager::variantRank)
                    .thenComparingInt(font -> font.getFontName().length())
                    .thenComparing(font -> font.getFontName())
            )
            .orElse(null);
    }

    private static int variantRank(Font font) {
        String lowerName = font.getFontName().toLowerCase(Locale.ROOT);
        if (lowerName.endsWith(" regular") || lowerName.endsWith("-regular") || lowerName.contains("常规")) {
            return 0;
        }
        if (font.getStyle() == Font.PLAIN) {
            for (String token : FontManager.NON_REGULAR_STYLE_TOKENS) {
                if (lowerName.contains(token)) {
                    return 2;
                }
            }
            return 1;
        }
        return 2;
    }

    public Map<String, Font> getFontByName() {
        this.ensureInitialized();
        return this.fontByName;
    }

    public Map<Font, String> getFamilyByFont() {
        this.ensureInitialized();
        return this.familyByFont;
    }

    public Multimap<String, Font> getFontMultimap() {
        this.ensureInitialized();
        return this.fontMultimap;
    }

    public Font getDefaultFont() {
        this.ensureInitialized();
        Font font = this.defaultFont;
        if (font != null) {
            return font;
        }
        synchronized (this) {
            if (this.defaultFont == null) {
                this.defaultFont = new Font(Font.SANS_SERIF, Font.PLAIN, 1);
            }
            return this.defaultFont;
        }
    }

    public Collection<String> getFamilyNames() {
        this.ensureInitialized();
        return this.fontMultimap.keySet();
    }

    public String getFamilyName(Font font) {
        this.ensureInitialized();
        return this.familyByFont.getOrDefault(font, font.getFontName());
    }

    public String getDefaultFontFamily() {
        this.ensureInitialized();
        Font font = this.defaultFont;
        if (font == null) {
            return Font.SANS_SERIF;
        }
        return this.getFamilyName(font);
    }

    public Collection<String> getFamilyFontNames(String familyName) {
        this.ensureInitialized();
        if (!this.fontMultimap.containsKey(familyName)) {
            return Set.of();
        }
        return this.fontMultimap.get(familyName).stream().map(Font::getFontName).toList();
    }

    public Font getFont(@Nullable String name) {
        this.ensureInitialized();
        if (name == null || !this.fontByName.containsKey(name)) {
            return this.getDefaultFont();
        }
        return this.fontByName.get(name);
    }

    static class FontTrieNode {
        final Map<Character, FontTrieNode> children = new TreeMap<>();
        @Nullable Font value;

        void append(String key, Font font) {
            if (key.isEmpty()) {
                return;
            }
            if (key.length() == 1) {
                this.value = font;
                return;
            }
            char prefix = key.charAt(0);
            String suffix = key.substring(1);
            this.children.computeIfAbsent(prefix, _ -> new FontTrieNode()).append(suffix, font);
        }

        void subFont(Set<Font> set) {
            if (this.value != null) {
                set.add(this.value);
            }
            this.children.forEach((prefixChar, child) -> child.subFont(set));
        }

        void result(String prefix, Multimap<String, Font> result) {
            if (this.value != null) {
                Set<Font> set = new TreeSet<>(Comparator.comparing(Font::getFontName));
                this.subFont(set);
                result.putAll(this.value.getFontName(), set);
                return;
            }
            // Only group at word boundaries: prefix ending with space & multiple descendants
            if (prefix.endsWith(" ")) {
                Set<Font> set = new TreeSet<>(Comparator.comparing(Font::getFontName));
                this.subFont(set);
                if (set.size() > 1) {
                    result.putAll(prefix.stripTrailing(), set);
                    return;
                }
            }
            this.children.forEach((prefixChar, child) -> child.result(prefix + prefixChar, result));
        }

        static Multimap<String, Font> process(Collection<Font> fonts) {
            FontTrieNode root = new FontTrieNode();
            fonts.forEach(font -> root.append(font.getFontName(), font));
            Multimap<String, Font> result = MultimapBuilder.hashKeys().hashSetValues().build();
            root.result("", result);
            return result;
        }
    }
}
