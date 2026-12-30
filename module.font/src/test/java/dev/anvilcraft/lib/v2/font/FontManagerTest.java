package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Font;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class FontManagerTest {
    private static DiscoveredFont face(String name, String family, int style) {
        return new DiscoveredFont(name, family, new FontSpec(name, style, 1));
    }

    @Test
    void lazyInitializationDefersFontQueryUntilFirstAccess() {
        AtomicInteger calls = new AtomicInteger();
        DiscoveredFont custom = face("Custom Sans Regular", "Custom Sans", FontSpec.PLAIN);
        FontManager manager = new FontManager(
            () -> false,
            () -> {
                calls.incrementAndGet();
                return List.of(custom);
            }
        );

        assertEquals(0, calls.get());
        assertSame(custom.font(), manager.getFontSpec("Custom Sans Regular"));
        assertEquals(1, calls.get());
        assertSame(custom.font(), manager.getDefaultFontSpec());
        assertEquals("Custom Sans", manager.getDefaultFontFamily());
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
        var regular = face("PingFang SC Regular", "PingFang SC", FontSpec.PLAIN);
        var english = new FontManager(() -> false, () -> List.of(
            face("PingFang HK Ultralight", "PingFang HK", FontSpec.PLAIN),
            face("PingFang SC Light", "PingFang SC", FontSpec.PLAIN),
            regular,
            face("PingFang SC Semibold", "PingFang SC", FontSpec.BOLD)
        ));
        assertSame(regular.font(), english.getDefaultFontSpec());

        var cnRegular = face("苹方-简 常规体", "苹方-简", FontSpec.PLAIN);
        var chinese = new FontManager(() -> false, () -> List.of(
            face("苹方-简 细体", "苹方-简", FontSpec.PLAIN),
            cnRegular,
            face("苹方-简 中黑体", "苹方-简", FontSpec.PLAIN)
        ));
        assertSame(cnRegular.font(), chinese.getDefaultFontSpec());

        FontSpec emptyFallback = new FontManager(() -> false, List::of).getDefaultFontSpec();
        assertNotNull(emptyFallback);
        assertSame(LogicalFont.SANS_SERIF, emptyFallback.logicalFamily());
    }

    @Test
    void headlessInstanceInitializesWithoutSwingDeadlock() {
        assertNotNull(FontManager.INSTANCE.getDefaultFontSpec());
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
        DiscoveredFont legacy = face("Noto Sans", "Noto Sans", Font.PLAIN);
        DiscoveredFont cjk = face("Noto Sans CJK SC", "Noto Sans CJK SC", Font.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> List.of(legacy, cjk));

        assertSame(cjk.font(), manager.getDefaultFontSpec());
        assertSame(legacy.font(), manager.getFontSpec("Noto Sans"));
    }

    @Test
    void usesAvailableFallbacksWithoutNotoFonts() {
        DiscoveredFont yahei = face("Microsoft YaHei", "Microsoft YaHei", Font.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> List.of(yahei));
        Font primary = new Font("Custom Latin", Font.BOLD, 48);

        assertSame(yahei.font(), manager.getFontSpec("Noto Sans"));
        var fallbacks = manager.getFallbackFonts(primary);
        assertEquals("Microsoft YaHei", fallbacks.getFirst().getName());
        assertEquals(Font.BOLD, fallbacks.getFirst().getStyle());
        assertEquals(48, fallbacks.getFirst().getSize());

        FontManager empty = new FontManager(() -> false, () -> List.of());
        assertEquals(Font.SANS_SERIF, empty.getFallbackFonts(primary).getFirst().getName());
    }
}
