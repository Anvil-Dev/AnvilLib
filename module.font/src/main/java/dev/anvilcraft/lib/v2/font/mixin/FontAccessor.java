package dev.anvilcraft.lib.v2.font.mixin;

import net.minecraft.client.gui.Font;
import org.jetbrains.annotations.ApiStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@ApiStatus.Internal
@Mixin(Font.class)
public interface FontAccessor {
    @Accessor("provider")
    Font.Provider anvillib$provider();
}
