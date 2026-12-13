package dev.anvilcraft.lib.v2.recipe;

import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

/**
 * 世界内配方模块调试开关的读取入口
 * <p>
 * 配方系统可以在没有启动 FML 的普通 JVM 里单独使用（例如单元测试）。直接读取 {@link AnvilLibRecipe#CONFIG}
 * 会触发模组入口类的初始化并因此失败，所以热路径上的类通过这里读取开关：
 * 模组初始化时安装配置，未安装配置时所有开关都视为关闭
 * </p>
 */
@ApiStatus.Internal
public final class RecipeValidation {
    private static volatile @Nullable AnvilLibRecipeConfig config;

    private RecipeValidation() {
    }

    /**
     * 安装提供调试开关的配置，由模组入口类初始化时调用
     *
     * @param config 世界内配方配置
     */
    static void install(AnvilLibRecipeConfig config) {
        RecipeValidation.config = config;
    }

    /**
     * {@code ItemBatchPlan} 是否保留防御性副本，并校验持有的列表没有被修改
     *
     * @return 开关打开时为 true
     */
    public static boolean itemBatchPlan() {
        AnvilLibRecipeConfig config = RecipeValidation.config;
        return config != null && config.validateItemBatchPlan;
    }
}
