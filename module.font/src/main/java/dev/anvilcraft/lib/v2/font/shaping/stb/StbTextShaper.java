package dev.anvilcraft.lib.v2.font.shaping.stb;

import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.stb.STBTTFontinfo;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;

import static org.lwjgl.stb.STBTruetype.stbtt_GetCodepointKernAdvance;

@ApiStatus.Internal
public final class StbTextShaper implements ITextShaper {
    private final ByteBuffer data;
    private final STBTTFontinfo info;
    private final float scale;

    public StbTextShaper(ByteBuffer data, STBTTFontinfo info, float scale) {
        this.data = data;
        this.info = info;
        this.scale = scale;
    }

    @Override
    public float pairAdjustment(int left, int right) {
        try {
            return stbtt_GetCodepointKernAdvance(this.info, left, right) * this.scale;
        } finally {
            // The native fontinfo only borrows pointers into the file mapping.
            Reference.reachabilityFence(this.data);
        }
    }
}
