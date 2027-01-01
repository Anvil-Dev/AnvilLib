package dev.anvilcraft.lib.v2.font.sdf.source;

import org.jetbrains.annotations.ApiStatus;

import java.util.function.IntPredicate;

/// 用通常含曲线或斜线的代表字检测点阵轮廓，跳过当前字体面不含的码点。
@ApiStatus.Internal
public final class PixelFontDetector {
    private static final int[] PROBES = {'S', 'A', '0', '永', '人'};

    private PixelFontDetector() {
    }

    public static boolean detect(IntPredicate supports, IntPredicate rectilinear) {
        int matched = 0;
        for (int cp : PROBES) {
            if (!supports.test(cp)) continue;
            if (!rectilinear.test(cp)) return false;
            matched++;
        }
        return matched >= 2;
    }
}