package com.jiudu.spacetime.server;

import com.jiudu.spacetime.config.RewindConfig;
import com.jiudu.spacetime.net.ChunkNotice;
import com.jiudu.spacetime.net.RewindNetworking;
import com.jiudu.spacetime.record.BlockChange;
import com.jiudu.spacetime.record.ChunkRewindData;
import com.jiudu.spacetime.record.InventorySnapshot;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 单个玩家的区块记录。
 *
 * <p>每个玩家只记录自己 9 个区块内的破坏，回退时也只回退自己的记录，
 * 互不干扰。</p>
 *
 * <p>提示合并：一次爆炸常常同时波及 2~4 个区块。如果按区块各发一条，
 * 聊天框会被瞬间刷屏。这里在发送时把同一批待通知的区块合并成一条消息，
 * 客户端只弹一次提示，点击后一并回退这些区块。</p>
 */
public class PlayerRewindTracker {

    private final UUID playerId;

    /** 每个区块的方块变化记录。 */
    private final Map<Long, ChunkRewindData> data = new HashMap<>();

    /** 等待发送给客户端的提示计数。 */
    private final Map<Long, Integer> pendingNotices = new HashMap<>();

    /** 每个待通知区块里挑一个代表坐标，方便玩家在提示里定位。 */
    private final Map<Long, BlockPos> pendingSample = new HashMap<>();

    /** 上次发送提示的时间，用于冷却。 */
    private final Map<Long, Long> lastNotice = new HashMap<>();

    /** 玩家周围出现过的掉落物：UUID -> 首次发现时间。 */
    private final Map<UUID, Long> droppedItems = new HashMap<>();

    public PlayerRewindTracker(UUID playerId) {
        this.playerId = playerId;
    }

    public UUID playerId() {
        return playerId;
    }

    /** 记录一次破坏。 */
    public void record(BlockPos pos, BlockState oldState, BlockState newState, NbtList inventory) {
        long key = new ChunkPos(pos).toLong();

        data.computeIfAbsent(key, k -> new ChunkRewindData(new ChunkPos(k)))
                .add(new BlockChange(pos.toImmutable(), oldState, newState, System.currentTimeMillis(), true, inventory));

        pendingNotices.merge(key, 1, Integer::sum);
        pendingSample.putIfAbsent(key, pos.toImmutable());
    }

    /** 清理过期记录和过期掉落物标记。 */
    public void prune(long now, RewindConfig config) {
        long cutoff = now - Math.max(1, config.retentionSeconds) * 1000L;

        for (ChunkRewindData chunkData : data.values()) {
            chunkData.prune(cutoff);
        }
        data.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        droppedItems.entrySet().removeIf(entry -> entry.getValue() < cutoff);
    }

    /**
     * 扫描玩家 9 个区块内新出现的掉落物。
     *
     * <p>用一个大 Box 一次性查完整个 3x3 区域，而不是逐个区块查 9 次。</p>
     */
    public void scanDroppedItems(ServerPlayerEntity player, RewindConfig config, long now) {
        ServerWorld world = player.getServerWorld();
        if (world == null) {
            return;
        }

        ChunkPos center = player.getChunkPos();
        int radius = Math.max(0, config.chunkRadius);

        double minX = (center.x - radius) * 16.0D;
        double minZ = (center.z - radius) * 16.0D;
        double maxX = (center.x + radius + 1) * 16.0D;
        double maxZ = (center.z + radius + 1) * 16.0D;

        Box box = new Box(minX, world.getBottomY(), minZ, maxX, world.getTopY(), maxZ);
        for (ItemEntity item : world.getEntitiesByClass(ItemEntity.class, box, entity -> true)) {
            droppedItems.putIfAbsent(item.getUuid(), now);
        }
    }

    /** 把某个区块恢复到记录中最早的状态，并恢复容器内容、清理掉落物。 */
    public int undo(ServerWorld world, ChunkPos chunkPos, RewindConfig config) {
        ChunkRewindData chunkData = data.get(chunkPos.toLong());
        if (chunkData == null || chunkData.isEmpty()) {
            return -1;
        }

        // 同一坐标可能变化多次，取最早那次的旧状态才是“破坏前”的样子
        Map<BlockPos, BlockChange> restore = new LinkedHashMap<>();
        long earliest = Long.MAX_VALUE;
        for (BlockChange change : chunkData.snapshot()) {
            restore.putIfAbsent(change.pos(), change);
            earliest = Math.min(earliest, change.time());
        }

        // 先清掉破坏后产生的掉落物，避免方块恢复后地上还多出一份物品
        if (config.removeDroppedItemsOnUndo) {
            for (Map.Entry<UUID, Long> entry : droppedItems.entrySet()) {
                if (entry.getValue() < earliest) {
                    continue;
                }
                Entity entity = world.getEntity(entry.getKey());
                if (entity instanceof ItemEntity) {
                    entity.discard();
                }
            }
            droppedItems.clear();
        }

        int count = 0;
        ServerRewindManager.setRestoring(true);
        try {
            for (Map.Entry<BlockPos, BlockChange> entry : restore.entrySet()) {
                BlockChange change = entry.getValue();
                world.setBlockState(entry.getKey(), change.oldState(), Block.NOTIFY_ALL);

                if (change.inventory() != null) {
                    BlockEntity blockEntity = world.getBlockEntity(entry.getKey());
                    if (blockEntity != null) {
                        InventorySnapshot.restore(blockEntity, change.inventory());
                        blockEntity.markDirty();
                    }
                }
                count++;
            }
        } finally {
            ServerRewindManager.setRestoring(false);
        }

        chunkData.clear();
        pendingNotices.remove(chunkPos.toLong());
        pendingSample.remove(chunkPos.toLong());
        lastNotice.remove(chunkPos.toLong());
        return count;
    }

    /**
     * 把累计的破坏计数发给客户端（带冷却）。
     *
     * <p>同一批满足冷却的区块会合并成一条消息发出，一次爆炸只提示一次。</p>
     */
    public void flushNotices(ServerPlayerEntity player, long now, RewindConfig config) {
        if (pendingNotices.isEmpty()) {
            return;
        }

        long cooldown = Math.max(0, config.notifyCooldownSeconds) * 1000L;
        List<ChunkNotice> batch = new ArrayList<>();

        for (Map.Entry<Long, Integer> entry : pendingNotices.entrySet()) {
            long key = entry.getKey();
            int count = entry.getValue();

            if (count <= 0) {
                continue;
            }

            Long last = lastNotice.get(key);
            if (last != null && now - last < cooldown) {
                // 冷却中先保留计数，下一次再发
                continue;
            }

            int chunkX = ChunkPos.getPackedX(key);
            int chunkZ = ChunkPos.getPackedZ(key);
            BlockPos sample = pendingSample.get(key);
            int blockX = sample != null ? sample.getX() : chunkX * 16;
            int blockY = sample != null ? sample.getY() : 64;
            int blockZ = sample != null ? sample.getZ() : chunkZ * 16;

            batch.add(new ChunkNotice(chunkX, chunkZ, count, blockX, blockY, blockZ));
        }

        if (batch.isEmpty()) {
            return;
        }

        for (ChunkNotice notice : batch) {
            long key = new ChunkPos(notice.chunkX(), notice.chunkZ()).toLong();
            lastNotice.put(key, now);
            pendingNotices.remove(key);
            pendingSample.remove(key);
        }

        RewindNetworking.sendNotice(player, batch);
    }
}
