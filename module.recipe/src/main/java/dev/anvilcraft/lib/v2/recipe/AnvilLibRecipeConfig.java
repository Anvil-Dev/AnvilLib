package dev.anvilcraft.lib.v2.recipe;

import dev.anvilcraft.lib.v2.config.BoundedDiscrete;
import dev.anvilcraft.lib.v2.config.Comment;
import dev.anvilcraft.lib.v2.config.Config;

@Config(name = AnvilLibRecipe.MOD_ID)
public class AnvilLibRecipeConfig {
    @Comment("Maximum efficiency of in world recipes")
    @BoundedDiscrete(min = 1, max = 128)
    public int inWorldRecipeMaxEfficiency = 64;

    @Comment("Debug: ItemCache#getInput and #getOutput run both the range index and the original scan, and fail when they disagree")
    public boolean validateItemCacheLookup = false;

    @Comment("Debug: each trigger compares the cached recipe snapshot and the identity slot lookup with the original lookups, and fails when they disagree")
    public boolean validateRecipeLookup = false;

    @Comment("Debug: ItemBatchPlan keeps defensive copies of the lists it retains, and fails when one of them is modified")
    public boolean validateItemBatchPlan = false;
}
