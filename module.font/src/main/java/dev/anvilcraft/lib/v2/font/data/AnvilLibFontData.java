package dev.anvilcraft.lib.v2.font.data;

import dev.anvilcraft.lib.v2.font.AnvilLibFont;
import net.minecraft.Util;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.PackOutput;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.data.LanguageProvider;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
@EventBusSubscriber(modid = AnvilLibFont.MOD_ID, value = Dist.CLIENT)
public class AnvilLibFontData {
    @SubscribeEvent
    public static void onData(GatherDataEvent event) {
        if (!event.includeClient()) {
            return;
        }
        DataGenerator generator = event.getGenerator();
        PackOutput packOutput = generator.getPackOutput();
        event.addProvider(new AnvilLibFontLanguageProvider(packOutput, AnvilLibFont.MOD_ID, "en_us"));
    }

    public static class AnvilLibFontLanguageProvider extends LanguageProvider {
        public AnvilLibFontLanguageProvider(PackOutput output, String modid, String locale) {
            super(output, modid, locale);
        }

        @Override
        protected void addTranslations() {
            this.addDesc("screen", "config", "Font Config Screen");
            this.addDesc("screen", "config.family", "Font Family");
            this.addDesc("screen", "config.font", "Font");
            this.addDesc("screen", "config.test", "Font Render Test");
            this.addDesc("screen", "config.active_default", "Active: Default (%s)");
            this.addDesc("screen", "config.active_chain", "Active: %s");
            this.addDesc("screen", "config.selected_header", "Font Priority List (%s)");
            this.addDesc("screen", "config.system_header", "Installed System Fonts (%s / %s)");
            this.addDesc("screen", "config.test_header", "Custom Text Preview");
            this.addDesc("screen", "config.search_placeholder", "Search system fonts...");
            this.addDesc("screen", "config.test_placeholder", "Type text to preview the active font...");
            this.addDesc(
                "screen",
                "config.preview_sample",
                "AaBbCc 0123456789\nAnvilLib SDF Font Preview · 12.5M / ∞\nThe quick brown fox jumps over the lazy dog."
            );
            this.addDesc("screen", "config.empty_hint", "Using system default font");
            this.addDesc("screen", "config.no_matches", "No matching fonts");
            this.addDesc("screen", "config.add_custom", "+ Add \"%s\"");
            this.addDesc("screen", "config.reset", "Reset");
            this.addDesc("narration", "dropdown.expanded", "Expanded");
            this.addDesc("narration", "dropdown.collapsed", "Collapsed");
        }

        protected void addDesc(String prefix, String key, String value) {
            this.add(Util.makeDescriptionId(prefix, AnvilLibFont.of(key)), value);
        }
    }
}
