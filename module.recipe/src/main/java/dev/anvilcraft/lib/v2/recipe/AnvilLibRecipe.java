package dev.anvilcraft.lib.v2.recipe;

import dev.anvilcraft.lib.v2.config.ConfigManager;
import dev.anvilcraft.lib.v2.recipe.init.LibItemSubPredicates;
import dev.anvilcraft.lib.v2.recipe.init.recipe.LibRecipeInits;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod(AnvilLibRecipe.MOD_ID)
public class AnvilLibRecipe {
    public static final String MAIN_ID = "anvillib";
    public static final String MOD_ID = "anvillib_recipe";
    public static final AnvilLibRecipeConfig CONFIG = ConfigManager.register(AnvilLibRecipe.MOD_ID, AnvilLibRecipeConfig::new);

    static {
        // 热路径上的类经 RecipeValidation 读取调试开关，未进入本类的普通 JVM 使用方不会触发这里的初始化
        RecipeValidation.install(CONFIG);
    }

    public AnvilLibRecipe(IEventBus modEventBus, ModContainer modContainer) {
        LibItemSubPredicates.initialize(modEventBus);
        LibRecipeInits.init(modEventBus);
    }

    public static ResourceLocation of(String path) {
        return ResourceLocation.fromNamespaceAndPath(MAIN_ID, path);
    }
}
