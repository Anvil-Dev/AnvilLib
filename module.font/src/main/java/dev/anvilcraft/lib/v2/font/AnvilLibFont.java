package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.screen.FontConfigScreen;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.util.List;

@Mod(value = AnvilLibFont.MOD_ID, dist = Dist.CLIENT)
@Slf4j
public class AnvilLibFont {
    public static final String MAIN_ID = "anvillib";
    public static final String MOD_ID = "anvillib_font";
    public static final AnvilLibFontConfig CONFIG = new AnvilLibFontConfig();
    private static volatile @Nullable CachedChain cachedChain;

    private record CachedChain(List<String> configured, List<FontSpec> resolved) {
    }

    @ApiStatus.Internal
    public AnvilLibFont(IEventBus modEventBus, ModContainer container) {
        container.registerConfig(
            ModConfig.Type.CLIENT,
            AnvilLibFontConfig.SPEC,
            AnvilLibFont.MAIN_ID + "/" + AnvilLibFont.MOD_ID + "-client.toml"
        );
        container.registerExtensionPoint(IConfigScreenFactory.class, FontConfigScreen::new);
        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::onConfigLoading);
        modEventBus.addListener(this::onConfigReloading);
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            CONFIG.syncFromSpec();
            preWarmSelectedFonts();
        });
    }

    private void onConfigLoading(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == AnvilLibFontConfig.SPEC) {
            CONFIG.syncFromSpec();
            cachedChain = null;
        }
    }

    private void onConfigReloading(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == AnvilLibFontConfig.SPEC) {
            CONFIG.syncFromSpec();
            cachedChain = null;
            preWarmSelectedFonts();
        }
    }

    private static void preWarmSelectedFonts() {
        if (FontManager.isDedicatedServer()) {
            return;
        }
        // All styles rasterize on the CPU. Only the base ASCII set is uploaded eagerly.
        List<FontSpec> chain = getSelectedFontSpecs();
        FontSpec base = chain.getFirst();
        SdfGlyphAtlas.forFont(base).thenCompose(SdfGlyphAtlas::preWarmAsciiForAtlas)
            .exceptionally(error -> {
                log.error("Failed to pre-upload ASCII for {}", base.name(), error);
                return null;
            });
        for (int style = FontSpec.PLAIN; style <= (FontSpec.BOLD | FontSpec.ITALIC); style++) {
            if (style == base.style()) {
                continue;
            }
            SdfGlyphAtlas.forFont(base.withStyle(style)).thenAccept(SdfGlyphAtlas::preWarmAscii);
        }
        for (int i = 1; i < chain.size(); i++) {
            SdfGlyphAtlas.forFont(chain.get(i));
        }
    }

    /**
     * 返回当前配置选中的 AWT 字体。
     *
     * @return 当前主字体的 AWT 实例
     * @deprecated 请改用 {@link AnvilLibFont#getSelectedFontSpec()}。
     */
    @Deprecated(forRemoval = true)
    public static Font getSelectFont() {
        return FontSpec.toAwt(getSelectedFontSpec());
    }

    /**
     * 返回当前配置选中的主字体规格，并在客户端触发对应 SDF 图集的后台预建。
     *
     * @return 当前主字体规格
     */
    public static FontSpec getSelectedFontSpec() {
        return getSelectedFontSpecs().getFirst();
    }

    /**
     * 返回当前配置选中的有序字体回退链（末尾始终包含系统默认字体），并在客户端触发对应 SDF 图集的后台预建。
     *
     * @return 去重后的有序字体回退链
     */
    public static List<FontSpec> getSelectedFontSpecs() {
        List<String> configured = CONFIG.getFonts();
        CachedChain cached = cachedChain;
        if (cached != null && cached.configured().equals(configured)) {
            return cached.resolved();
        }
        List<FontSpec> chain = FontManager.INSTANCE.resolveFontChain(configured);
        if (!FontManager.isDedicatedServer()) {
            for (FontSpec font : chain) {
                SdfGlyphAtlas.forFont(font);
            }
        }
        cachedChain = new CachedChain(List.copyOf(configured), chain);
        return chain;
    }

    public static ResourceLocation of(String path) {
        return ResourceLocation.fromNamespaceAndPath(AnvilLibFont.MOD_ID, path);
    }
}
