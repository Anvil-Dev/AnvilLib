package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.screen.FontConfigScreen;
import dev.anvilcraft.lib.v2.font.sdf.SdfAtlasTexture;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.jetbrains.annotations.ApiStatus;

import java.awt.Font;
import java.util.List;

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
            Font base = getSelectFont();
            SdfGlyphAtlas.getOrCreate(base).thenCompose(SdfAtlasTexture::preWarmAscii)
                .exceptionally(error -> {
                    log.error("Failed to pre-upload ASCII for {}", base.getFontName(), error);
                    return null;
                });
            for (int style : List.of(Font.BOLD, Font.ITALIC, Font.BOLD | Font.ITALIC)) {
                SdfGlyphAtlas.getOrCreate(base.deriveFont(style)).thenAccept(SdfGlyphAtlas::preWarmAscii);
            }
        });
    }

    public static Font getSelectFont() {
        Font font = FontManager.INSTANCE.getFont(AnvilLibFont.CONFIG.getFont());
        if (!FontManager.isDedicatedServer()) {
            // Eagerly start building the SDF atlas on a background thread so it is
            // ready (or nearly ready) by the time the first text is rendered.
            SdfGlyphAtlas.getOrCreate(font);
        }
        return font;
    }

    public static Identifier of(String path) {
        return Identifier.fromNamespaceAndPath(AnvilLibFont.MOD_ID, path);
    }
}
