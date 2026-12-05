package com.jiudu.spacetime.record;

import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;

/**
 * 一次方块变化记录。
 *
 * @param pos            方块坐标（不可变副本）
 * @param oldState       变化前的方块状态，回退时用它还原
 * @param newState       变化后的方块状态
 * @param time           记录时间（毫秒时间戳）
 * @param creatureCaused 是否判定为生物造成的破坏
 * @param inventory      变化前容器（箱子/熔炉等）里的物品 NBT；不是容器时为 null
 */
public record BlockChange(
        BlockPos pos,
        BlockState oldState,
        BlockState newState,
        long time,
        boolean creatureCaused,
        NbtList inventory
) {
}
