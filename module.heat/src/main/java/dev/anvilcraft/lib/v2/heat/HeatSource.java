package dev.anvilcraft.lib.v2.heat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * 定义一类热源的定位、作用位置、贡献数量与分级衰减规则。
 * 同类热源落在同一方块且衰减级数相同时，先合计数量再求热量。
 *
 * @param <T> 世界中实际参与计算的热源
 * @param <H> 调用方定义的热量，可包含温度等级、持续时间等信息
 */
public interface HeatSource<T, H> {
    /** 查找已加载的热源，返回空值时从本次网络中移除。 */
    BiFunction<Level, BlockPos, Optional<T>> getter();

    /** 该热源在当前周期可以加热的位置。 */
    Function<T, Set<BlockPos>> posesGetter();

    /** 指向每个受热方块时降低的温度级数。 */
    BiFunction<T, BlockPos, Integer> tierOffsetGetter();

    /** 单个热源贡献的数量。 */
    ToIntFunction<T> countGetter();

    /** 根据同级热源总量求值，衰减后没有有效热量时返回空值。 */
    Optional<H> heat(int count, int tierOffset);
}
