package dev.anvilcraft.lib.v2.font;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Font;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class FontManagerTest {
    private static final class NamedFont extends Font {
        private final String fontName;
        private final String family;

        private NamedFont(String fontName, String family, int style) {
            super(fontName, style, 1);
            this.fontName = fontName;
            this.family = family;
        }

        @Override
        public String getFontName() {
            return this.fontName;
        }

        @Override
        public String getFontName(Locale locale) {
            return this.fontName;
        }

        @Override
        public String getFamily() {
            return this.family;
        }

        @Override
        public String getFamily(Locale locale) {
            return this.family;
        }
    }

    @Test
    void lazyInitializationDefersFontQueryUntilFirstAccess() {
        AtomicInteger calls = new AtomicInteger();
        Font custom = new NamedFont("Custom Sans Regular", "Custom Sans", Font.PLAIN);
        FontManager manager = new FontManager(
            () -> false,
            () -> {
                calls.incrementAndGet();
                return new Font[] {custom};
            }
        );

        assertEquals(0, calls.get());
        assertSame(custom, manager.getFont("Custom Sans Regular"));
        assertEquals(1, calls.get());
        assertSame(custom, manager.getDefaultFont());
        assertEquals("Custom Sans Regular", manager.getDefaultFontFamily());
        assertEquals(1, calls.get());
    }

    @Test
    void dedicatedServerSkipsFontScanningAndReturnsFallback() {
        FontManager manager = new FontManager(
            () -> true,
            () -> fail("dedicated server must not scan system fonts")
        );

        assertTrue(manager.getFamilyNames().isEmpty());
        assertTrue(manager.getFamilyFontNames("PingFang SC").isEmpty());
        assertTrue(manager.getFontByName().isEmpty());
        assertTrue(manager.getFamilyByFont().isEmpty());
        assertTrue(manager.getFontMultimap().isEmpty());
        assertEquals(Font.SANS_SERIF, manager.getDefaultFontFamily());
        Font defaultFont = manager.getDefaultFont();
        assertNotNull(defaultFont);
        assertEquals(Font.SANS_SERIF, defaultFont.getFamily(Locale.ROOT));
        assertSame(defaultFont, manager.getFont("any"));
    }

    @Test
    void selectDefaultFontPrefersRegularMacOsPingFangVariantAndFallsBackWhenEmpty() {
        Font ultralight = new NamedFont("PingFang HK Ultralight", "PingFang HK", Font.PLAIN);
        Font light = new NamedFont("PingFang SC Light", "PingFang SC", Font.PLAIN);
        Font regular = new NamedFont("PingFang SC Regular", "PingFang SC", Font.PLAIN);
        Font semibold = new NamedFont("PingFang SC Semibold", "PingFang SC", Font.BOLD);
        Map<String, Font> englishMap = new LinkedHashMap<>();
        englishMap.put(ultralight.getFontName(), ultralight);
        englishMap.put(light.getFontName(), light);
        englishMap.put(regular.getFontName(), regular);
        englishMap.put(semibold.getFontName(), semibold);
        assertSame(
            regular,
            FontManager.selectDefaultFont(englishMap, FontManager.FontTrieNode.process(englishMap.values()))
        );

        Font cnLight = new NamedFont("苹方-简 细体", "苹方-简", Font.PLAIN);
        Font cnRegular = new NamedFont("苹方-简 常规体", "苹方-简", Font.PLAIN);
        Font cnMedium = new NamedFont("苹方-简 中黑体", "苹方-简", Font.PLAIN);
        Map<String, Font> chineseMap = new LinkedHashMap<>();
        chineseMap.put(cnLight.getFontName(), cnLight);
        chineseMap.put(cnRegular.getFontName(), cnRegular);
        chineseMap.put(cnMedium.getFontName(), cnMedium);
        assertSame(
            cnRegular,
            FontManager.selectDefaultFont(chineseMap, FontManager.FontTrieNode.process(chineseMap.values()))
        );

        Font emptyFallback = FontManager.selectDefaultFont(
            Map.of(),
            FontManager.FontTrieNode.process(java.util.List.of())
        );
        assertNotNull(emptyFallback);
        assertEquals(Font.SANS_SERIF, emptyFallback.getFamily(Locale.ROOT));
    }

    @Test
    void headlessInstanceInitializesWithoutSwingDeadlock() {
        assertNotNull(FontManager.INSTANCE.getDefaultFont());
        assertNotNull(FontManager.INSTANCE.getDefaultFontFamily());
    }

    @Test
    void configSkipsFileIoOnDedicatedServerAndPersistsDefaultsOnClient(@TempDir Path tempDir) {
        Path previousPath = AnvilLibFontConfig.AnvilLibFontConfigManager.configPath;
        Path configFile = tempDir.resolve("anvillib_font-client.json");
        AnvilLibFontConfig.AnvilLibFontConfigManager.configPath = configFile;
        try {
            AnvilLibFontConfig serverConfig = new AnvilLibFontConfig();
            AnvilLibFontConfig.AnvilLibFontConfigManager.readConfig(serverConfig, () -> true);
            AnvilLibFontConfig.AnvilLibFontConfigManager.saveConfig(serverConfig, () -> true);
            assertFalse(Files.exists(configFile));

            AnvilLibFontConfig clientConfig = new AnvilLibFontConfig();
            AnvilLibFontConfig.AnvilLibFontConfigManager.readConfig(clientConfig, () -> false);
            assertTrue(Files.exists(configFile));
            assertNotNull(clientConfig.getFontFamily());
            assertNotNull(clientConfig.getFont());

            AnvilLibFontConfig reloaded = new AnvilLibFontConfig();
            AnvilLibFontConfig.AnvilLibFontConfigManager.readConfig(reloaded, () -> false);
            assertEquals(clientConfig.getFontFamily(), reloaded.getFontFamily());
            assertEquals(clientConfig.getFont(), reloaded.getFont());
        } finally {
            AnvilLibFontConfig.AnvilLibFontConfigManager.configPath = previousPath;
        }
    }

    @Test
    void prefersNotoSansCjkScWithoutOverridingConfiguredNotoSans() {
        Font legacy = new NamedFont("Noto Sans", "Noto Sans", Font.PLAIN);
        Font cjk = new NamedFont("Noto Sans CJK SC", "Noto Sans CJK SC", Font.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> new Font[] {legacy, cjk});

        assertSame(cjk, manager.getDefaultFont());
        assertSame(legacy, manager.getFont("Noto Sans"));
    }

    @Test
    void usesAvailableFallbacksWithoutNotoFonts() {
        Font yahei = new NamedFont("Microsoft YaHei", "Microsoft YaHei", Font.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> new Font[] {yahei});
        Font primary = new Font("Custom Latin", Font.BOLD, 48);

        assertSame(yahei, manager.getFont("Noto Sans"));
        var fallbacks = manager.getFallbackFonts(primary);
        assertEquals("Microsoft YaHei", fallbacks.getFirst().getName());
        assertEquals(Font.BOLD, fallbacks.getFirst().getStyle());
        assertEquals(48, fallbacks.getFirst().getSize());

        FontManager empty = new FontManager(() -> false, () -> new Font[0]);
        assertEquals(Font.SANS_SERIF, empty.getFallbackFonts(primary).getFirst().getName());
    }
}
