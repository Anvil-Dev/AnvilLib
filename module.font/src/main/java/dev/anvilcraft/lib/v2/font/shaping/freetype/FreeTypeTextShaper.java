package dev.anvilcraft.lib.v2.font.shaping.freetype;

import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_Vector;
import org.lwjgl.util.freetype.FreeType;

import java.lang.ref.Reference;

/**
 * 基于 FreeType {@code kern} 表的文本字偶间距计算实现。
 */
@ApiStatus.Internal
public final class FreeTypeTextShaper implements ITextShaper {
    private final FT_Face face;

    /**
     * 使用已打开的 FreeType 字体面创建塑形器。
     */
    public FreeTypeTextShaper(FT_Face face) {
        this.face = face;
    }

    @Override
    public float pairAdjustment(int left, int right) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            synchronized (this.face) {
                int first = FreeType.FT_Get_Char_Index(this.face, left);
                int second = FreeType.FT_Get_Char_Index(this.face, right);
                if (first == 0 || second == 0) {
                    return 0f;
                }
                FT_Vector delta = FT_Vector.malloc(stack);
                if (FreeType.FT_Get_Kerning(this.face, first, second, FreeType.FT_KERNING_UNFITTED, delta) != 0) {
                    return 0f;
                }
                return delta.x() / 64f;
            }
        } finally {
            Reference.reachabilityFence(this.face);
        }
    }
}
