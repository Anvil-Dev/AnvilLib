package dev.anvilcraft.lib.v2.font.shaping.stb;

import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.stb.STBTruetype;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;

/**
 * 基于 {@code stb_truetype}（含 GPOS）的文本字偶间距计算实现。
 */
@ApiStatus.Internal
public final class StbTextShaper implements ITextShaper {
    private final ByteBuffer data;
    private final STBTTFontinfo info;
    private final float scale;

    /**
     * 使用只读字体字节缓冲区、初始化后的字体信息与缩放比例创建塑形器。
     */
    public StbTextShaper(ByteBuffer data, STBTTFontinfo info, float scale) {
        this.data = data;
        this.info = info;
        this.scale = scale;
    }

    @Override
    public float pairAdjustment(int left, int right) {
        try {
            return STBTruetype.stbtt_GetCodepointKernAdvance(this.info, left, right) * this.scale;
        } finally {
            // The native fontinfo only borrows pointers into the file mapping.
            Reference.reachabilityFence(this.data);
        }
    }
}
