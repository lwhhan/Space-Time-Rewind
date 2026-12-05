package com.jiudu.spacetime.server;

import com.jiudu.spacetime.config.RewindConfig;
import com.jiudu.spacetime.net.RewindNetworking;
import com.jiudu.spacetime.record.InventorySnapshot;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 服务端权威记录管理器。
 *
 * <p>服务端在每个方块变化时判断：</p>
 * <ol>
 *   <li>是否是破坏类变化（原方块 → 空气或被替换）；</li>
 *   <li>变化点附近是否有生物；</li>
 *   <li>该坐标是否落在某个在线玩家的 9 区块范围内；</li>
 * </ol>
 * <p>满足条件就记录到该玩家自己的追踪器里，并把容器内容一并快照。</p>
 *
 * <p>性能：生物位置按 {@code creatureScanIntervalTicks} 缓存，避免一次爆炸里
 * 上百个方块变化各自遍历一遍实体列表。</p>
 */
public final class ServerRewindManager {

    private static final Map<UUID, PlayerRewindTracker> TRACKERS = new ConcurrentHashMap<>();

    /** 每个维度的生物坐标快照，定期刷新。 */
    private static final Map<RegistryKey<World>, List<Vec3d>> MOB_POSITIONS = new HashMap<>();

    /**
     * 玩家自己刚挖掉的方块（按维度分组）。
     *
     * <p>没有这份标记时，玩家在苦力怕旁边挖方块也会被当成“苦力怕破坏”记录，
     * 回退时把玩家自己挖的方块也一并还原。登记后在这里排除。</p>
     */
    private static final Map<RegistryKey<World>, Map<BlockPos, Long>> PLAYER_BROKEN = new HashMap<>();

    private static int tickCounter = 0;

    /** 回退过程中置 true，避免回退产生的方块更新又被记录。 */
    private static boolean restoring = false;

    private ServerRewindManager() {
    }

    /** 服务端方块变化入口（由 ServerWorldMixin 调用）。 */
    public static void onBlockChanged(ServerWorld world, BlockPos pos, BlockState oldState, BlockState newState) {
        if (restoring) {
            return;
        }
        if (oldState.isAir()) {
            return;
        }
        // 只关心“原方块被移除或被替换”，忽略只改属性的更新
        if (!newState.isAir() && newState.getBlock() == oldState.getBlock()) {
            return;
        }
        // 玩家自己挖的方块不算生物破坏（否则在苦力怕旁边挖方块也会被记录）
        if (consumePlayerBroken(world, pos)) {
            return;
        }

        RewindConfig config = RewindConfig.get();
        if (!isCreatureNearby(world, pos, config.creatureRadius)) {
            return;
        }

        // 破坏前抓取容器内容（箱子、熔炉、漏斗等）
        NbtList inventory = null;
        if (config.restoreBlockEntity) {
            BlockEntity blockEntity = world.getBlockEntity(pos);
            inventory = InventorySnapshot.capture(blockEntity);
        }

        for (ServerPlayerEntity player : world.getPlayers()) {
            if (!isInRange(player, pos, config.chunkRadius)) {
                continue;
            }
            tracker(player).record(pos, oldState, newState, inventory);
        }
    }

    /** 每服务端 tick 调用。 */
    public static void tick(MinecraftServer server) {
        RewindConfig config = RewindConfig.get();
        tickCounter++;
        long now = System.currentTimeMillis();

        // 定期刷新生物位置快照
        if (tickCounter % Math.max(1, config.creatureScanIntervalTicks) == 0) {
            refreshMobPositions(server);
        }

        // 定期清理玩家破坏标记，避免长期占内存
        if (tickCounter % 100 == 0) {
            long cutoff = now - 5000L;
            for (Map<BlockPos, Long> marked : PLAYER_BROKEN.values()) {
                marked.entrySet().removeIf(entry -> entry.getValue() < cutoff);
            }
            PLAYER_BROKEN.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        }

        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();

        // 定期扫描玩家周围的掉落物，记录它们出现的时机
        if (config.scanDroppedItems && tickCounter % 20 == 0) {
            for (ServerPlayerEntity player : players) {
                PlayerRewindTracker tracker = TRACKERS.get(player.getUuid());
                if (tracker != null) {
                    tracker.scanDroppedItems(player, config, now);
                }
            }
        }

        if (tickCounter % Math.max(1, config.checkIntervalTicks) != 0) {
            return;
        }

        for (ServerPlayerEntity player : players) {
            PlayerRewindTracker tracker = TRACKERS.get(player.getUuid());
            if (tracker == null) {
                continue;
            }
            tracker.prune(now, config);
            tracker.flushNotices(player, now, config);
        }
    }

    /** 处理客户端发来的回退请求。 */
    public static void handleUndoRequest(ServerPlayerEntity player, int chunkX, int chunkZ) {
        RewindConfig config = RewindConfig.get();
        ChunkPos playerChunk = player.getChunkPos();

        // 防止客户端请求回退远处区块
        int maxDistance = Math.max(0, config.chunkRadius) + 2;
        if (Math.abs(chunkX - playerChunk.x) > maxDistance || Math.abs(chunkZ - playerChunk.z) > maxDistance) {
            return;
        }

        PlayerRewindTracker tracker = TRACKERS.get(player.getUuid());
        ServerWorld world = player.getServerWorld();
        if (tracker == null || world == null) {
            RewindNetworking.sendResult(player, chunkX, chunkZ, -1);
            return;
        }

        int restored = tracker.undo(world, new ChunkPos(chunkX, chunkZ), config);
        RewindNetworking.sendResult(player, chunkX, chunkZ, restored);
    }

    /** 玩家断线时清理其记录。 */
    public static void onPlayerDisconnect(ServerPlayerEntity player) {
        TRACKERS.remove(player.getUuid());
    }

    public static void setRestoring(boolean value) {
        restoring = value;
    }

    /**
     * 玩家开始破坏某个方块时登记，用于把它排除在“生物破坏”之外。
     *
     * <p>由 {@code PlayerBlockBreakEvents.BEFORE} 在 {@code setBlockState} 之前调用，
     * 时序上早于 Mixin 的记录。</p>
     */
    public static void markPlayerBroken(ServerWorld world, BlockPos pos) {
        PLAYER_BROKEN
                .computeIfAbsent(world.getRegistryKey(), key -> new HashMap<>())
                .put(pos.toImmutable(), System.currentTimeMillis());
    }

    /** 该坐标是否刚被玩家挖掉（消费式，只排除一次）。 */
    private static boolean consumePlayerBroken(ServerWorld world, BlockPos pos) {
        Map<BlockPos, Long> marked = PLAYER_BROKEN.get(world.getRegistryKey());
        if (marked == null) {
            return false;
        }
        Long time = marked.remove(pos);
        return time != null && System.currentTimeMillis() - time < 2000L;
    }

    private static PlayerRewindTracker tracker(ServerPlayerEntity player) {
        return TRACKERS.computeIfAbsent(player.getUuid(), PlayerRewindTracker::new);
    }

    /** 刷新每个维度的生物坐标快照，一次遍历代替每方块一次实体查询。 */
    private static void refreshMobPositions(MinecraftServer server) {
        MOB_POSITIONS.clear();
        for (ServerWorld world : server.getWorlds()) {
            List<Vec3d> list = new ArrayList<>();
            for (Entity entity : world.iterateEntities()) {
                if (entity instanceof MobEntity) {
                    list.add(entity.getPos());
                }
            }
            MOB_POSITIONS.put(world.getRegistryKey(), list);
        }
    }

    private static boolean isInRange(ServerPlayerEntity player, BlockPos pos, int radius) {
        int r = Math.max(0, radius);
        ChunkPos chunkPos = new ChunkPos(pos);
        ChunkPos playerChunk = player.getChunkPos();
        return Math.abs(chunkPos.x - playerChunk.x) <= r
                && Math.abs(chunkPos.z - playerChunk.z) <= r;
    }

    private static boolean isCreatureNearby(ServerWorld world, BlockPos pos, double radius) {
        List<Vec3d> mobs = MOB_POSITIONS.get(world.getRegistryKey());

        // 缓存还没建立（刚启动或刚切维度）时退回实时查询
        if (mobs == null) {
            Box box = new Box(pos).expand(radius);
            for (Entity entity : world.getOtherEntities(null, box)) {
                if (entity instanceof MobEntity) {
                    return true;
                }
            }
            return false;
        }

        double centerX = pos.getX() + 0.5D;
        double centerY = pos.getY() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        double radiusSq = radius * radius;

        for (Vec3d mob : mobs) {
            double dx = mob.x - centerX;
            double dy = mob.y - centerY;
            double dz = mob.z - centerZ;
            if (dx * dx + dy * dy + dz * dz <= radiusSq) {
                return true;
            }
        }
        return false;
    }
}
