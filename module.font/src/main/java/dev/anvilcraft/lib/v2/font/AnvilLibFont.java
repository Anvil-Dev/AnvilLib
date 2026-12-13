package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.screen.FontConfigScreen;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import net.minecraft.resources.ResourceLocation;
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
            // Start building the SDF atlas for the base font and all common style
            // variants on background threads during client setup. This avoids render-
            // thread blocking (visible lag) when bold/italic text is first drawn.
            Font base = getSelectFont();
            SdfGlyphAtlas.getOrCreate(base).thenAccept(SdfGlyphAtlas::preWarmAscii);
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

    public static ResourceLocation of(String path) {
        return ResourceLocation.fromNamespaceAndPath(AnvilLibFont.MOD_ID, path);
    }
}
