package dev.anvilcraft.lib.v2.recipe.data.gen.provider;

import dev.anvilcraft.lib.v2.config.ConfigData;
import dev.anvilcraft.lib.v2.config.util.FormattingUtil;
import dev.anvilcraft.lib.v2.recipe.AnvilLibRecipe;
import dev.anvilcraft.lib.v2.recipe.AnvilLibRecipeConfig;
import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.common.data.LanguageProvider;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public class ModLanguageProvider extends LanguageProvider {
    private static final String SECTION = AnvilLibRecipe.MOD_ID + ".configuration.section.";
    private static final String FILE_PREFIX = SECTION + FormattingUtil.toPointSplitName(AnvilLibRecipe.MOD_ID) + ".";

    public ModLanguageProvider(PackOutput output) {
        super(output.withModId(AnvilLibRecipe.MOD_ID), "en_us");
    }

    @Override
    protected void addTranslations() {
        ConfigData.readConfigClass(this, AnvilLibRecipeConfig.class);
    }

    @Override
    public void add(String key, String value) {
        super.add(key, value);
        // ConfigData 按文件名生成分区键，NeoForge 配置页按包含组目录的相对路径查找。
        if (key.startsWith(FILE_PREFIX)) {
            super.add(SECTION + AnvilLibRecipe.MAIN_ID + "." + key.substring(SECTION.length()), value);
        }
    }
}
