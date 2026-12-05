package com.jiudu.spacetime.record;

import com.jiudu.spacetime.config.RewindConfig;
import com.jiudu.spacetime.net.ChunkNotice;
import com.jiudu.spacetime.net.ClientRewindNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 客户端记录与提示管理器。
 *
 * <p>两种工作模式：</p>
 * <ul>
 *   <li><b>服务端装了模组</b>：记录和回退都由服务端负责，客户端只接收通知、弹提示、发请求；</li>
 *   <li><b>服务端没装模组</b>：无法真正回退，客户端不记录、不弹回退提示，只在进世界时提示一次。</li>
 * </ul>
 *
 * <p>一次爆炸可能同时波及多个区块，服务端会把它们合并成一条通知发过来，
 * 客户端也只弹一条提示，点击后一并回退涉及的区块。</p>
 */
public final class RewindManager {

    /** 每个区块的变化记录（仅本地模式使用）。key 为 ChunkPos.toLong()。 */
    private static final Map<Long, ChunkRewindData> DATA = new ConcurrentHashMap<>();

    /** 玩家自己正在挖的方块，key 为坐标，value 为标记时间。用于排除玩家破坏。 */
    private static final Map<BlockPos, Long> PLAYER_BROKEN = new ConcurrentHashMap<>();

    /** 待处理的方块变化队列。 */
    private static final Queue<PendingChange> PENDING = new ConcurrentLinkedQueue<>();

    /** 每个区块上次发送聊天提示的时间，用于冷却。 */
    private static final Map<Long, Long> LAST_NOTIFY = new ConcurrentHashMap<>();

    private static int tickCounter = 0;

    /** 加入世界后延迟多少 tick 检查服务端支持（避免刚进世界聊天框还没准备好）。 */
    private static int joinCheckCountdown = -1;

    /** 回退过程中置为 true，避免回退产生的方块更新又被记录成新的破坏。 */
    private static boolean restoring = false;

    /** 批量回退时还在等待的回执数量。大于 0 表示正在等批量结果。 */
    private static int batchPending = 0;

    /** 批量回退累计恢复的方块数。 */
    private static int batchRestored = 0;

    /** 批量回退里没有记录的区块数。 */
    private static int batchEmpty = 0;

    /** 批量回退的发起时间，用于超时兜底（服务端可能因距离校验静默丢弃请求）。 */
    private static long batchStartTime = 0L;

    /**
     * 服务端未安装本模组时，是否仍做客户端本地记录并允许“假回退”。
     *
     * <p>默认关闭。客户端改方块只会改本机画面，服务器下一次同步立刻覆盖，
     * 弹“点击回退”只会误导玩家，所以这种情况下一律不记录、不提示回退。
     * 真要恢复旧版降级行为，把它改成 true 即可。</p>
     */
    private static final boolean LOCAL_FALLBACK_ENABLED = false;

    private RewindManager() {
    }

    /**
     * 方块状态发生变化时调用（由客户端 Mixin 注入）。
     */
    public static void onBlockChanged(ClientWorld world, BlockPos pos, BlockState oldState, BlockState newState) {
        // 服务端装了模组时，记录和回退都交给服务端，客户端不再本地记录
        if (ClientRewindNetworking.hasServerSupport()) {
            return;
        }
        // 服务端没装模组：回退不成立，不记录也不提示
        if (!LOCAL_FALLBACK_ENABLED) {
            return;
        }
        if (restoring || oldState == newState) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            return;
        }

        RewindConfig config = RewindConfig.get();
        ChunkPos chunkPos = new ChunkPos(pos);
        if (!isInRange(client, chunkPos, config.chunkRadius)) {
            return;
        }

        // 排除玩家自己挖掉的方块
        Long brokenAt = PLAYER_BROKEN.get(pos);
        if (brokenAt != null && System.currentTimeMillis() - brokenAt < 1000L) {
            return;
        }

        // 只记录“破坏类”变化：原来有方块，现在变成空气或被换成别的方块。
        // 这样玩家放置方块、区块加载、只改属性的更新都不会进记录。
        boolean destruction = !oldState.isAir()
                && (newState.isAir() || newState.getBlock() != oldState.getBlock());
        if (!destruction) {
            return;
        }

        // 只记录附近有生物的变化，过滤服务器同步、其他玩家破坏等噪声
        if (!isCreatureNearby(world, pos, config.creatureRadius)) {
            return;
        }

        PENDING.add(new PendingChange(
                chunkPos.toLong(),
                pos.toImmutable(),
                oldState,
                newState,
                System.currentTimeMillis()
        ));
    }

    /** 玩家开始挖某个方块时调用，用于把这次变化排除在“生物破坏”之外。 */
    public static void markPlayerBroken(BlockPos pos) {
        PLAYER_BROKEN.put(pos.toImmutable(), System.currentTimeMillis());
    }

    /** 每 tick 调用一次。 */
    public static void tick(MinecraftClient client) {
        if (client.world == null || client.player == null) {
            return;
        }

        RewindConfig config = RewindConfig.get();
        tickCounter++;

        // 加入世界后延迟检查服务端是否装了模组
        if (joinCheckCountdown > 0) {
            joinCheckCountdown--;
            if (joinCheckCountdown == 0) {
                notifyJoinStatus(client);
            }
        }

        // 定期清理玩家破坏标记
        if (tickCounter % 200 == 0) {
            long cutoff = System.currentTimeMillis() - 5000L;
            PLAYER_BROKEN.entrySet().removeIf(entry -> entry.getValue() < cutoff);
        }

        // 批量回退超时兜底：服务端可能因距离校验静默丢弃请求，不能让提示永远等下去
        if (batchPending > 0 && System.currentTimeMillis() - batchStartTime > 5000L) {
            batchPending = 0;
            finishBatch(client);
        }

        // 服务端模式下本地不记录，只保留清理逻辑
        if (ClientRewindNetworking.hasServerSupport()) {
            return;
        }

        // 服务端没装模组：无法真正回退，不做本地记录，也不弹“点击回退”
        if (!LOCAL_FALLBACK_ENABLED) {
            return;
        }

        int interval = Math.max(1, config.checkIntervalTicks);
        if (tickCounter % interval != 0) {
            return;
        }

        long now = System.currentTimeMillis();
        Map<Long, Integer> brokenCount = new HashMap<>();

        PendingChange change;
        while ((change = PENDING.poll()) != null) {
            ChunkRewindData data = DATA.computeIfAbsent(
                    change.chunkKey(),
                    key -> new ChunkRewindData(new ChunkPos(key))
            );
            data.add(new BlockChange(change.pos(), change.oldState(), change.newState(), change.time(), true, null));
            brokenCount.merge(change.chunkKey(), 1, Integer::sum);
        }

        // 清理过期记录
        long cutoff = now - Math.max(1, config.retentionSeconds) * 1000L;
        for (ChunkRewindData data : DATA.values()) {
            data.prune(cutoff);
        }
        DATA.entrySet().removeIf(entry -> entry.getValue().isEmpty());

        // 聊天提示
        if (config.chatNotify && !brokenCount.isEmpty()) {
            brokenCount.forEach((key, count) -> notifyChunk(client, key, count, config, now));
        }
    }

    /**
     * 收到服务端的破坏通知。
     *
     * <p>服务端会把一次破坏涉及的多个区块打包发过来，这里只弹一条合并提示。</p>
     */
    public static void onServerNotice(List<ChunkNotice> notices) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.inGameHud == null || notices == null || notices.isEmpty()) {
            return;
        }

        RewindConfig config = RewindConfig.get();
        if (!config.chatNotify) {
            return;
        }

        long now = System.currentTimeMillis();
        long cooldown = Math.max(0, config.notifyCooldownSeconds) * 1000L;

        List<ChunkNotice> toShow = new ArrayList<>();
        int total = 0;
        for (ChunkNotice notice : notices) {
            long key = notice.chunkKey();
            Long last = LAST_NOTIFY.get(key);
            if (last != null && now - last < cooldown) {
                continue;
            }
            LAST_NOTIFY.put(key, now);
            toShow.add(notice);
            total += notice.count();
        }
        if (toShow.isEmpty()) {
            return;
        }

        StringBuilder keys = new StringBuilder();
        for (ChunkNotice notice : toShow) {
            if (keys.length() > 0) {
                keys.append(',');
            }
            keys.append(notice.chunkKey());
        }

        ChunkNotice first = toShow.get(0);
        String firstBlock = "方块(" + first.blockX() + ", " + first.blockY() + ", " + first.blockZ() + ")";
        String area = toShow.size() == 1
                ? "区块(" + first.chunkX() + ", " + first.chunkZ() + ") " + firstBlock
                : toShow.size() + " 个区块，首个" + firstBlock;
        String hover = toShow.size() == 1
                ? "把区块(" + first.chunkX() + ", " + first.chunkZ() + ") 恢复到破坏前"
                : "把涉及的 " + toShow.size() + " 个区块一起恢复到破坏前";

        MutableText message = Text.literal("[时空回溯] ").formatted(Formatting.GOLD)
                .append(Text.literal("检测到方块被破坏 " + total + " 块（" + area + "）  ")
                        .formatted(Formatting.YELLOW))
                .append(Text.literal("[点击回退]").setStyle(Style.EMPTY
                        .withColor(Formatting.GREEN)
                        .withBold(true)
                        .withClickEvent(new ClickEvent(
                                ClickEvent.Action.RUN_COMMAND,
                                "/strewind undo-multi " + keys))
                        .withHoverEvent(new HoverEvent(
                                HoverEvent.Action.SHOW_TEXT,
                                Text.literal(hover)))));

        client.inGameHud.getChatHud().addMessage(message);
    }

    /** 收到服务端的回退结果。批量回退时合并成一条汇总。 */
    public static void onServerResult(int chunkX, int chunkZ, int restored) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.inGameHud == null) {
            return;
        }

        ChunkRewindData data = DATA.get(new ChunkPos(chunkX, chunkZ).toLong());
        if (data != null) {
            data.clear();
        }

        // 批量回退：等所有回执到齐再汇总一条
        if (batchPending > 0) {
            batchPending--;
            if (restored < 0) {
                batchEmpty++;
            } else {
                batchRestored += restored;
            }
            if (batchPending == 0) {
                finishBatch(client);
            }
            return;
        }

        Text message;
        if (restored < 0) {
            message = Text.literal("[时空回溯] 区块(" + chunkX + ", " + chunkZ + ") 没有可回退的记录")
                    .formatted(Formatting.RED);
        } else {
            message = Text.literal("[时空回溯] 服务端已恢复区块(" + chunkX + ", " + chunkZ + ") 的 " + restored + " 个方块")
                    .formatted(Formatting.GREEN);
        }
        client.inGameHud.getChatHud().addMessage(message);
    }

    /** 批量回退收尾，弹一条汇总。 */
    private static void finishBatch(MinecraftClient client) {
        int restored = batchRestored;
        int empty = batchEmpty;
        batchRestored = 0;
        batchEmpty = 0;

        if (client.inGameHud == null) {
            return;
        }

        Text message;
        if (restored <= 0) {
            message = Text.literal("[时空回溯] 没有可回退的记录（可能已超过保留时间）")
                    .formatted(Formatting.RED);
        } else if (empty > 0) {
            message = Text.literal("[时空回溯] 已恢复 " + restored + " 个方块，" + empty + " 个区块没有记录")
                    .formatted(Formatting.GREEN);
        } else {
            message = Text.literal("[时空回溯] 已恢复 " + restored + " 个方块")
                    .formatted(Formatting.GREEN);
        }
        client.inGameHud.getChatHud().addMessage(message);
    }

    /** 发起单区块回退：服务端装了模组就发请求，否则本地回退。 */
    public static boolean requestUndo(int chunkX, int chunkZ) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return false;
        }

        if (ClientRewindNetworking.hasServerSupport()) {
            ClientRewindNetworking.sendUndoRequest(chunkX, chunkZ);
            return true;
        }

        // 服务端没装模组，回退不成立
        if (!LOCAL_FALLBACK_ENABLED) {
            return false;
        }

        int restored = undoChunk(client.world, new ChunkPos(chunkX, chunkZ));
        if (client.inGameHud == null) {
            return true;
        }

        if (restored < 0) {
            client.inGameHud.getChatHud().addMessage(
                    Text.literal("[时空回溯] 区块(" + chunkX + ", " + chunkZ + ") 没有可回退的记录")
                            .formatted(Formatting.RED));
        } else {
            client.inGameHud.getChatHud().addMessage(
                    Text.literal("[时空回溯] 已恢复区块(" + chunkX + ", " + chunkZ + ") 的 " + restored + " 个方块（仅本机画面）")
                            .formatted(Formatting.YELLOW));
        }
        return true;
    }

    /**
     * 批量回退多个区块（一次破坏跨区块时使用）。
     *
     * @param raw 逗号分隔的 ChunkPos.toLong() 列表
     * @return 是否成功发出请求
     */
    public static boolean requestUndoMulti(String raw) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || raw == null || raw.isBlank()) {
            return false;
        }
        if (!ClientRewindNetworking.hasServerSupport()) {
            return false;
        }

        List<Long> keys = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                keys.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ignored) {
                // 忽略非法参数
            }
        }
        if (keys.isEmpty()) {
            return false;
        }

        batchPending = keys.size();
        batchRestored = 0;
        batchEmpty = 0;
        batchStartTime = System.currentTimeMillis();

        for (long key : keys) {
            ClientRewindNetworking.sendUndoRequest(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key));
        }
        return true;
    }

    /**
     * 把某个区块恢复到记录中最早的方块状态（本地降级模式）。
     *
     * @return 恢复的方块数量；没有记录时返回 -1
     */
    public static int undoChunk(ClientWorld world, ChunkPos chunkPos) {
        ChunkRewindData data = DATA.get(chunkPos.toLong());
        if (data == null || data.isEmpty()) {
            return -1;
        }

        // 同一坐标可能变化多次，取最早那次的旧状态才是“破坏前”的样子
        Map<BlockPos, BlockState> restore = new LinkedHashMap<>();
        for (BlockChange change : data.snapshot()) {
            restore.putIfAbsent(change.pos(), change.oldState());
        }

        int count = 0;
        restoring = true;
        try {
            for (Map.Entry<BlockPos, BlockState> entry : restore.entrySet()) {
                world.setBlockState(entry.getKey(), entry.getValue(), Block.NOTIFY_ALL);
                count++;
            }
        } finally {
            restoring = false;
        }

        data.clear();
        LAST_NOTIFY.remove(chunkPos.toLong());
        return count;
    }

    /** 断开连接或切换世界时清空所有记录。 */
    public static void clearAll() {
        DATA.clear();
        PENDING.clear();
        PLAYER_BROKEN.clear();
        LAST_NOTIFY.clear();
        tickCounter = 0;
        joinCheckCountdown = -1;
        restoring = false;
        batchPending = 0;
        batchRestored = 0;
        batchEmpty = 0;
        batchStartTime = 0L;
    }

    /** 加入世界时安排一次服务端能力检查。 */
    public static void scheduleJoinCheck() {
        joinCheckCountdown = 40;
    }

    /**
     * 进世界后提示当前是否真的能回退。
     * 服务端没装模组时，客户端只能改自己的画面，服务器会立刻把方块同步回来，所以必须明确告知。
     */
    private static void notifyJoinStatus(MinecraftClient client) {
        RewindConfig config = RewindConfig.get();
        if (!config.joinNotify || client.inGameHud == null) {
            return;
        }

        if (ClientRewindNetworking.hasServerSupport()) {
            client.inGameHud.getChatHud().addMessage(Text.literal(
                            "[时空回溯] 服务端已启用，可回退最近 " + config.retentionSeconds + " 秒内的生物破坏")
                    .formatted(Formatting.GREEN));
        } else {
            client.inGameHud.getChatHud().addMessage(Text.literal(
                            "[时空回溯] 当前服务端未安装本模组，无法回退方块。之后检测到生物破坏也不会提示回退。")
                    .formatted(Formatting.RED));
        }
    }

    private static boolean isInRange(MinecraftClient client, ChunkPos chunkPos, int radius) {
        if (client.player == null) {
            return false;
        }
        int r = Math.max(0, radius);
        ChunkPos playerChunk = client.player.getChunkPos();
        return Math.abs(chunkPos.x - playerChunk.x) <= r
                && Math.abs(chunkPos.z - playerChunk.z) <= r;
    }

    private static boolean isCreatureNearby(ClientWorld world, BlockPos pos, double radius) {
        Box box = new Box(pos).expand(radius);
        List<Entity> entities = world.getOtherEntities(null, box);
        for (Entity entity : entities) {
            if (entity instanceof MobEntity) {
                return true;
            }
        }
        return false;
    }

    /** 本地降级模式的单区块提示（默认模式关闭，这里保留给需要时启用）。 */
    private static void notifyChunk(MinecraftClient client, long chunkKey, int count, RewindConfig config, long now) {
        if (!config.chatNotify) {
            return;
        }

        long last = LAST_NOTIFY.getOrDefault(chunkKey, 0L);
        if (now - last < Math.max(0, config.notifyCooldownSeconds) * 1000L) {
            return;
        }
        LAST_NOTIFY.put(chunkKey, now);

        int chunkX = ChunkPos.getPackedX(chunkKey);
        int chunkZ = ChunkPos.getPackedZ(chunkKey);

        MutableText message = Text.literal("[时空回溯] ").formatted(Formatting.GOLD)
                .append(Text.literal("区块(" + chunkX + ", " + chunkZ + ") 检测到方块被破坏 " + count + " 块  ")
                        .formatted(Formatting.YELLOW))
                .append(Text.literal("[点击回退]").setStyle(Style.EMPTY
                        .withColor(Formatting.GREEN)
                        .withBold(true)
                        .withClickEvent(new ClickEvent(
                                ClickEvent.Action.RUN_COMMAND,
                                "/strewind undo " + chunkX + " " + chunkZ))
                        .withHoverEvent(new HoverEvent(
                                HoverEvent.Action.SHOW_TEXT,
                                Text.literal("把区块(" + chunkX + ", " + chunkZ + ") 恢复到破坏前的方块状态")))));

        if (client.inGameHud != null) {
            client.inGameHud.getChatHud().addMessage(message);
        }
    }

    /** 待处理的变化。 */
    private record PendingChange(
            long chunkKey,
            BlockPos pos,
            BlockState oldState,
            BlockState newState,
            long time
    ) {
    }
}
