package dev.anvilcraft.lib.v2.rendering.extension.blaze3d;

import com.mojang.blaze3d.systems.RenderSystem;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;

import java.util.Arrays;

/// 当前渲染后端支持的能力信息。
///
/// @param compute                是否支持计算着色器
/// @param bindlessTexturing      是否支持无绑定纹理
/// @param persistentMappedBuffer 是否支持持久映射缓冲
/// @param shaderSubgroup         是否支持着色器子组
/// @param maxImageUnit           最大图像单元数量
/// @param maxComputeWorkgroup    计算着色器各维度最大工作组数量
/// @param maxLabelLength         调试标签的字符上限，0 表示不支持标签，[Integer#MAX_VALUE] 表示不截断
@ApiStatus.Internal
public record ALRHICapabilities(
    boolean compute,
    boolean bindlessTexturing,
    boolean persistentMappedBuffer,
    boolean shaderSubgroup,
    int maxImageUnit,
    int[] maxComputeWorkgroup,
    int maxLabelLength
) {

    public static ALRHICapabilities getInstance() {
        return ((ALRGpuDeviceExtension) RenderSystem.getDevice()).alrhiCreateCapabilities();
    }

    @Override
    @NonNull
    public String toString() {
        return "ALRHICapabilities{" +
            "compute=" + compute +
            ", bindlessTexturing=" + bindlessTexturing +
            ", persistentMappedBuffer=" + persistentMappedBuffer +
            ", shaderSubgroup=" + shaderSubgroup +
            ", maxImageUnit=" + maxImageUnit +
            ", maxComputeWorkgroup=" + Arrays.toString(maxComputeWorkgroup)
            + ", maxLabelLength=" + this.maxLabelLength
            + '}';
    }
}
