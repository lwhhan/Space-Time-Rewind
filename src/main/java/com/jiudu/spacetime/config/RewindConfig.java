package com.jiudu.spacetime.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 模组配置。
 *
 * <p>配置文件位置：config/spacetime_rewind.json（客户端和服务端各读自己实例目录下的这份）。
 * 首次启动自动生成，改完可用 /strewind reload 热重载，不需要重启游戏。</p>
 */
public class RewindConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static RewindConfig instance;

    /** 方块变化记录保留多少秒，超过这个时间的记录会被自动丢弃。默认 60 秒。 */
    public int retentionSeconds = 60;

    /** 每隔多少 tick 处理一次检测队列（20 tick = 1 秒）。默认 10 tick = 0.5 秒。 */
    public int checkIntervalTicks = 10;

    /** 以玩家所在区块为中心的检测半径。1 表示 3x3 = 9 个区块。 */
    public int chunkRadius = 1;

    /** 方块变化点周围多少格内存在生物，才判定为“生物破坏”。默认 24 格。 */
    public double creatureRadius = 24.0D;

    /** 生物位置缓存的刷新间隔（tick）。越大越省性能，越小越灵敏。默认 10 tick = 0.5 秒。 */
    public int creatureScanIntervalTicks = 10;

    /** 是否在聊天框弹出“方块被破坏”的提示。 */
    public boolean chatNotify = true;

    /** 加入世界时是否提示当前服务端能否真正回退。 */
    public boolean joinNotify = true;

    /** 同一个区块两次聊天提示之间的最短间隔（秒），避免刷屏。 */
    public int notifyCooldownSeconds = 3;

    /** 单个区块最多保留多少条变化记录，防止爆炸过多导致内存膨胀。 */
    public int maxRecordsPerChunk = 4000;

    /** 回退时是否恢复箱子、熔炉、漏斗等容器的内容。 */
    public boolean restoreBlockEntity = true;

    /** 回退时是否清理破坏后产生的掉落物，避免和恢复的方块重复。 */
    public boolean removeDroppedItemsOnUndo = true;

    /** 是否扫描玩家周围的掉落物，用于回退时清理。 */
    public boolean scanDroppedItems = true;

    /** 是否在日志里输出调试信息。 */
    public boolean debugLog = false;

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("spacetime_rewind.json");
    }

    public static RewindConfig get() {
        if (instance == null) {
            load();
        }
        return instance;
    }

    /** 从磁盘读取配置；文件不存在时生成默认配置。 */
    public static void load() {
        Path path = configPath();
        RewindConfig config = new RewindConfig();

        try {
            if (Files.exists(path)) {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                RewindConfig parsed = GSON.fromJson(json, RewindConfig.class);
                if (parsed != null) {
                    config = parsed;
                }
            }
        } catch (Exception e) {
            System.err.println("[时空回溯] 读取配置失败，改用默认配置: " + e.getMessage());
        }

        config.clamp();
        instance = config;
        save();
    }

    /** 把当前配置写回磁盘。 */
    public static void save() {
        if (instance == null) {
            return;
        }
        Path path = configPath();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(instance), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[时空回溯] 保存配置失败: " + e.getMessage());
        }
    }

    /** 限制配置取值范围，防止手改配置写出离谱数值。 */
    private void clamp() {
        retentionSeconds = Math.max(5, Math.min(600, retentionSeconds));
        checkIntervalTicks = Math.max(1, Math.min(200, checkIntervalTicks));
        chunkRadius = Math.max(0, Math.min(4, chunkRadius));
        creatureRadius = Math.max(4.0D, Math.min(64.0D, creatureRadius));
        creatureScanIntervalTicks = Math.max(1, Math.min(100, creatureScanIntervalTicks));
        notifyCooldownSeconds = Math.max(0, Math.min(60, notifyCooldownSeconds));
        maxRecordsPerChunk = Math.max(100, Math.min(20000, maxRecordsPerChunk));
    }

    /** 当前检测范围一共覆盖多少个区块。 */
    public int coveredChunkCount() {
        int side = chunkRadius * 2 + 1;
        return side * side;
    }
}
