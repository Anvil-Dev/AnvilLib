package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.AnvilLibFontConfig.PixelFontRenderMode;
import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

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

        Assertions.assertEquals(0, calls.get());
        Assertions.assertSame(custom.font(), manager.getFontSpec("Custom Sans Regular"));
        Assertions.assertEquals(1, calls.get());
        Assertions.assertSame(custom.font(), manager.getDefaultFontSpec());
        Assertions.assertEquals("Custom Sans", manager.getDefaultFontFamily());
        Assertions.assertEquals(1, calls.get());
    }

    @Test
    void dedicatedServerSkipsFontScanningAndReturnsFallback() {
        FontManager manager = new FontManager(
            () -> true,
            () -> Assertions.fail("dedicated server must not scan system fonts")
        );

        Assertions.assertTrue(manager.getFamilyNames().isEmpty());
        Assertions.assertTrue(manager.getFamilyFontNames("PingFang SC").isEmpty());
        Assertions.assertTrue(manager.getFontByName().isEmpty());
        Assertions.assertTrue(manager.getFamilyByFont().isEmpty());
        Assertions.assertTrue(manager.getFontMultimap().isEmpty());
        Assertions.assertEquals(Font.SANS_SERIF, manager.getDefaultFontFamily());
        Font defaultFont = manager.getDefaultFont();
        Assertions.assertNotNull(defaultFont);
        Assertions.assertEquals(Font.SANS_SERIF, defaultFont.getFamily(Locale.ROOT));
        Assertions.assertSame(defaultFont, manager.getFont("any"));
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
        Assertions.assertSame(regular.font(), english.getDefaultFontSpec());

        var cnRegular = face("苹方-简 常规体", "苹方-简", FontSpec.PLAIN);
        var chinese = new FontManager(() -> false, () -> List.of(
            face("苹方-简 细体", "苹方-简", FontSpec.PLAIN),
            cnRegular,
            face("苹方-简 中黑体", "苹方-简", FontSpec.PLAIN)
        ));
        Assertions.assertSame(cnRegular.font(), chinese.getDefaultFontSpec());

        FontSpec emptyFallback = new FontManager(() -> false, List::of).getDefaultFontSpec();
        Assertions.assertNotNull(emptyFallback);
        Assertions.assertSame(LogicalFont.SANS_SERIF, emptyFallback.logicalFamily());
    }

    @Test
    void headlessInstanceInitializesWithoutSwingDeadlock() {
        Assertions.assertNotNull(FontManager.INSTANCE.getDefaultFontSpec());
        Assertions.assertNotNull(FontManager.INSTANCE.getDefaultFontFamily());
    }

    @Test
    void pixelFontRenderingDefaultsToSdfBoxAndCanBeSwitchedIndependently() {
        var config = new AnvilLibFontConfig();
        Assertions.assertEquals(PixelFontRenderMode.SDF_BOX, config.getPixelFontRenderMode());
        config.setPixelFontRenderMode(PixelFontRenderMode.SDF);
        config.setFonts(List.of("Fusion Pixel"));
        Assertions.assertEquals(PixelFontRenderMode.SDF, config.getPixelFontRenderMode());
        config.setPixelFontRenderMode(PixelFontRenderMode.DEFAULT);
        Assertions.assertEquals(PixelFontRenderMode.SDF_BOX, config.getPixelFontRenderMode());
        Assertions.assertEquals(List.of("Fusion Pixel"), config.getFonts());
    }

    @Test
    void pixelFontModeCyclesOnlyThroughEnabledModes() {
        Assertions.assertEquals(PixelFontRenderMode.SDF_BOX, PixelFontRenderMode.SDF.next());
        Assertions.assertEquals(PixelFontRenderMode.SDF, PixelFontRenderMode.SDF_BOX.next());
    }

    @Test
    void configSpecSanitizesPriorityListAndUpdatesPrimaryFont() {
        Assertions.assertNotNull(AnvilLibFontConfig.SPEC);
        Assertions.assertEquals(
            List.of("JetBrains Mono Bold", "Microsoft YaHei"),
            AnvilLibFontConfig.sanitizeFontList(List.of("  JetBrains Mono Bold ", "", "   ", "Microsoft YaHei", "jetbrains mono bold"))
        );
        Assertions.assertEquals(List.of(), AnvilLibFontConfig.sanitizeFontList(List.of(" ", "")));

        AnvilLibFontConfig config = new AnvilLibFontConfig();
        Assertions.assertEquals(List.of(), config.getFonts());
        Assertions.assertNotNull(config.getFontFamily());
        Assertions.assertNotNull(config.getFont());

        config.setFonts(List.of("  Custom Mono ", "Custom Sans", "custom mono"));
        Assertions.assertEquals(List.of("Custom Mono", "Custom Sans"), config.getFonts());

        config.setFont("Primary Face");
        Assertions.assertEquals(List.of("Primary Face", "Custom Sans"), config.getFonts());

        config.setFont("");
        Assertions.assertEquals(List.of(), config.getFonts());
    }

    @Test
    void findFontSpecAndResolveFontChainPreferRegularAndAppendSystemDefault() {
        DiscoveredFont bold = face("TestMono Bold", "TestMono", FontSpec.BOLD);
        DiscoveredFont regular = face("TestMono Regular", "TestMono", FontSpec.PLAIN);
        DiscoveredFont cjk = face("HarmonyOS Sans SC", "HarmonyOS Sans SC", FontSpec.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> List.of(bold, regular, cjk));

        Assertions.assertSame(regular.font(), manager.findFontSpec("TestMono"));
        Assertions.assertSame(regular.font(), manager.findFontSpec("testmono"));
        Assertions.assertSame(bold.font(), manager.findFontSpec("TestMono Bold"));
        Assertions.assertTrue(manager.isFontInstalled("TestMono"));
        Assertions.assertFalse(manager.isFontInstalled("NonExistentFontFamily"));
        Assertions.assertNull(manager.findFontSpec("NonExistentFontFamily"));

        Assertions.assertEquals(
            List.of(bold.font(), cjk.font()),
            manager.resolveFontChain(List.of("TestMono Bold", "NonExistentFontFamily", "TestMono Bold"))
        );
        Assertions.assertEquals(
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

        Assertions.assertEquals(all, FontManager.filterFontFamilies(all, "   "));
        Assertions.assertEquals(
            List.of("MonoLisa", "Cascadia Mono", "JetBrains Mono"),
            FontManager.filterFontFamilies(all, "mono")
        );
        Assertions.assertEquals(
            List.of("HarmonyOS Sans SC"),
            FontManager.filterFontFamilies(all, "HARMONY")
        );
    }

    @Test
    void prefersNotoSansCjkScWithoutOverridingConfiguredNotoSans() {
        DiscoveredFont legacy = face("Noto Sans", "Noto Sans", FontSpec.PLAIN);
        DiscoveredFont cjk = face("Noto Sans CJK SC", "Noto Sans CJK SC", FontSpec.PLAIN);
        FontManager manager = new FontManager(() -> false, () -> List.of(legacy, cjk));

        Assertions.assertSame(cjk.font(), manager.getDefaultFontSpec());
        Assertions.assertSame(legacy.font(), manager.getFontSpec("Noto Sans"));
    }
}
