package com.jiudu.spacetime.net;

/**
 * 一条待通知的区块破坏摘要。
 *
 * @param chunkX 区块 X
 * @param chunkZ 区块 Z
 * @param count  该区块被破坏的方块数
 * @param blockX 其中一个被破坏方块的 X 坐标，用于在提示里定位
 * @param blockY 其中一个被破坏方块的 Y 坐标
 * @param blockZ 其中一个被破坏方块的 Z 坐标
 */
public record ChunkNotice(int chunkX, int chunkZ, int count, int blockX, int blockY, int blockZ) {

    /** 打包成 {@link net.minecraft.util.math.ChunkPos#toLong()} 形式的 key。 */
    public long chunkKey() {
        return net.minecraft.util.math.ChunkPos.toLong(chunkX, chunkZ);
    }
}
