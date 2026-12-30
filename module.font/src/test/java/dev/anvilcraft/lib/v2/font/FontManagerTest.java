package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void configSpecSanitizesPriorityListAndUpdatesPrimaryFont() {
        assertNotNull(AnvilLibFontConfig.SPEC);
        assertEquals(
            List.of("JetBrains Mono Bold", "Microsoft YaHei"),
            AnvilLibFontConfig.sanitizeFontList(List.of("  JetBrains Mono Bold ", "", "   ", "Microsoft YaHei", "jetbrains mono bold"))
        );
        assertEquals(List.of(), AnvilLibFontConfig.sanitizeFontList(List.of(" ", "")));

        AnvilLibFontConfig config = new AnvilLibFontConfig();
        assertEquals(List.of(), config.getFonts());
        assertNotNull(config.getFontFamily());
        assertNotNull(config.getFont());

        config.setFonts(List.of("  Custom Mono ", "Custom Sans", "custom mono"));
        assertEquals(List.of("Custom Mono", "Custom Sans"), config.getFonts());

        config.setFont("Primary Face");
        assertEquals(List.of("Primary Face", "Custom Sans"), config.getFonts());

        config.setFont("");
        assertEquals(List.of(), config.getFonts());
    }

    @Test
    void findFontSpecAndResolveFontChainPreferRegularAndAppendSystemDefault() {
        DiscoveredFont bold = face("TestMono Bold", "TestMono", FontSpec.BOLD);
        DiscoveredFont regular = face("TestMono Regular", "TestMono", FontSpec.PLAIN);
        DiscoveredFont cjk = face("HarmonyOS Sans SC", "HarmonyOS Sans SC", FontSpec.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> List.of(bold, regular, cjk));

        assertSame(regular.font(), manager.findFontSpec("TestMono"));
        assertSame(regular.font(), manager.findFontSpec("testmono"));
        assertSame(bold.font(), manager.findFontSpec("TestMono Bold"));
        assertTrue(manager.isFontInstalled("TestMono"));
        assertFalse(manager.isFontInstalled("NonExistentFontFamily"));
        assertNull(manager.findFontSpec("NonExistentFontFamily"));

        assertEquals(
            List.of(bold.font(), cjk.font()),
            manager.resolveFontChain(List.of("TestMono Bold", "NonExistentFontFamily", "TestMono Bold"))
        );
        assertEquals(
            List.of(cjk.font()),
            manager.resolveFontChain(List.of())
        );
    }

    @Test
    void filterFontFamiliesRanksPrefixMatchesBeforeContainsMatches() {
        List<String> all = List.of(
            "Arial",
            "Cascadia Mono",
            "HarmonyOS Sans SC",
            "JetBrains Mono",
            "Microsoft YaHei",
            "MonoLisa"
        );

        assertEquals(all, FontManager.filterFontFamilies(all, "   "));
        assertEquals(
            List.of("MonoLisa", "Cascadia Mono", "JetBrains Mono"),
            FontManager.filterFontFamilies(all, "mono")
        );
        assertEquals(
            List.of("HarmonyOS Sans SC"),
            FontManager.filterFontFamilies(all, "HARMONY")
        );
    }

    @Test
    void prefersNotoSansCjkScWithoutOverridingConfiguredNotoSans() {
        DiscoveredFont legacy = face("Noto Sans", "Noto Sans", FontSpec.PLAIN);
        DiscoveredFont cjk = face("Noto Sans CJK SC", "Noto Sans CJK SC", FontSpec.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> List.of(legacy, cjk));

        assertSame(cjk.font(), manager.getDefaultFontSpec());
        assertSame(legacy.font(), manager.getFontSpec("Noto Sans"));
    }
}
