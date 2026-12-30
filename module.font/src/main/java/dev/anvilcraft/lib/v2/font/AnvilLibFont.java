package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.screen.FontConfigScreen;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.jetbrains.annotations.ApiStatus;

import java.awt.Font;

@Mod(value = AnvilLibFont.MOD_ID, dist = Dist.CLIENT)
@Slf4j
public class AnvilLibFont {
    public static final String MAIN_ID = "anvillib";
    public static final String MOD_ID = "anvillib_font";
    public static final AnvilLibFontConfig CONFIG = new AnvilLibFontConfig();

    @ApiStatus.Internal
    public AnvilLibFont(IEventBus modEventBus, ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, FontConfigScreen::new);
        modEventBus.addListener(this::onClientSetup);
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            AnvilLibFontConfig.AnvilLibFontConfigManager.readConfig(AnvilLibFont.CONFIG);
            // All styles rasterize on the CPU. Only the base ASCII set is uploaded eagerly.
            FontSpec base = getSelectedFontSpec();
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
        });
    }

    /**
     * 返回当前配置选中的 AWT 字体。
     *
     * @deprecated 请改用 {@link AnvilLibFont#getSelectedFontSpec()}。
     */
    @Deprecated(forRemoval = true)
    public static Font getSelectFont() {
        return FontSpec.toAwt(getSelectedFontSpec());
    }

    /**
     * 返回当前配置选中的字体规格，并在客户端触发对应 SDF 图集的后台预建。
     */
    public static FontSpec getSelectedFontSpec() {
        FontSpec font = FontManager.INSTANCE.getFontSpec(AnvilLibFont.CONFIG.getFont());
        if (!FontManager.isDedicatedServer()) {
            // Eagerly start building the SDF atlas on a background thread so it is
            // ready (or nearly ready) by the time the first text is rendered.
            SdfGlyphAtlas.forFont(font);
        }
        return font;
    }

    public static ResourceLocation of(String path) {
        return ResourceLocation.fromNamespaceAndPath(AnvilLibFont.MOD_ID, path);
    }
}
