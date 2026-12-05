package com.jiudu.spacetime;

import com.jiudu.spacetime.config.RewindConfig;
import com.jiudu.spacetime.net.ChunkNotice;
import com.jiudu.spacetime.net.ClientRewindNetworking;
import com.jiudu.spacetime.net.RewindNetworking;
import com.jiudu.spacetime.record.RewindManager;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * 模组客户端入口：注册服务端通知接收、tick 检测、聊天点击回退命令。
 */
public class SpaceTimeRewindClient implements ClientModInitializer {

    public static final String MOD_ID = "spacetime_rewind";

    @Override
    public void onInitializeClient() {
        RewindConfig.load();

        ClientTickEvents.END_CLIENT_TICK.register(RewindManager::tick);

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> RewindManager.clearAll());

        // 加入世界后自检：服务端有没有装本模组，能不能真的回退
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> RewindManager.scheduleJoinCheck());

        // 服务端通知：一次破坏可能涉及多个区块，打包成一条消息发过来
        ClientPlayNetworking.registerGlobalReceiver(RewindNetworking.REWIND_NOTICE,
                (client, handler, buf, responseSender) -> {
                    int size = buf.readInt();
                    List<ChunkNotice> notices = new ArrayList<>(size);
                    for (int i = 0; i < size; i++) {
                        int chunkX = buf.readInt();
                        int chunkZ = buf.readInt();
                        int count = buf.readInt();
                        int blockX = buf.readInt();
                        int blockY = buf.readInt();
                        int blockZ = buf.readInt();
                        notices.add(new ChunkNotice(chunkX, chunkZ, count, blockX, blockY, blockZ));
                    }
                    client.execute(() -> RewindManager.onServerNotice(notices));
                });

        // 服务端回执：回退结果
        ClientPlayNetworking.registerGlobalReceiver(RewindNetworking.REWIND_RESULT,
                (client, handler, buf, responseSender) -> {
                    int chunkX = buf.readInt();
                    int chunkZ = buf.readInt();
                    int restored = buf.readInt();
                    client.execute(() -> RewindManager.onServerResult(chunkX, chunkZ, restored));
                });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                literal("strewind")
                        .then(literal("undo")
                                .then(argument("x", IntegerArgumentType.integer())
                                        .then(argument("z", IntegerArgumentType.integer())
                                                .executes(context -> undo(
                                                        context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "x"),
                                                        IntegerArgumentType.getInteger(context, "z"))))))
                        // 聊天提示里的“点击回退”走这里，一次可回退多个区块
                        .then(literal("undo-multi")
                                .then(argument("chunks", StringArgumentType.greedyString())
                                        .executes(context -> undoMulti(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "chunks")))))
                        .then(literal("list")
                                .executes(context -> list(context.getSource())))
                        .then(literal("status")
                                .executes(context -> status(context.getSource())))
                        .then(literal("reload")
                                .executes(context -> reload(context.getSource())))
                        .then(literal("clear")
                                .executes(context -> clear(context.getSource())))
        ));
    }

    private static int undo(FabricClientCommandSource source, int chunkX, int chunkZ) {
        if (source.getClient().world == null) {
            source.sendError(Text.literal("[时空回溯] 当前不在世界中"));
            return 0;
        }

        if (!RewindManager.requestUndo(chunkX, chunkZ)) {
            source.sendError(Text.literal("[时空回溯] 当前服务端未安装本模组，无法回退方块"));
            return 0;
        }

        if (ClientRewindNetworking.hasServerSupport()) {
            source.sendFeedback(Text.literal("[时空回溯] 已向服务端发送区块(" + chunkX + ", " + chunkZ + ") 的回退请求")
                    .formatted(Formatting.GRAY));
        }
        return 1;
    }

    private static int undoMulti(FabricClientCommandSource source, String chunks) {
        if (source.getClient().world == null) {
            source.sendError(Text.literal("[时空回溯] 当前不在世界中"));
            return 0;
        }

        if (!RewindManager.requestUndoMulti(chunks)) {
            source.sendError(Text.literal("[时空回溯] 当前服务端未安装本模组，无法回退方块"));
            return 0;
        }
        return 1;
    }

    private static int list(FabricClientCommandSource source) {
        if (!ClientRewindNetworking.hasServerSupport()) {
            source.sendError(Text.literal("[时空回溯] 当前服务端未安装本模组，没有可回退的记录"));
            return 0;
        }

        source.sendFeedback(Text.literal("[时空回溯] 记录由服务端维护，检测到生物破坏时会自动在聊天框提示")
                .formatted(Formatting.GRAY));
        return 1;
    }

    private static int status(FabricClientCommandSource source) {
        RewindConfig config = RewindConfig.get();
        boolean serverMode = ClientRewindNetworking.hasServerSupport();

        source.sendFeedback(Text.literal("[时空回溯] 保留 " + config.retentionSeconds + " 秒"
                + " | 检测间隔 " + config.checkIntervalTicks + " tick"
                + " | 半径 " + config.chunkRadius + " 区块（共 " + config.coveredChunkCount() + " 个）"));
        if (serverMode) {
            source.sendFeedback(Text.literal("[时空回溯] 模式：服务端权威模式（记录与回退由服务端执行，容器内容可恢复）")
                    .formatted(Formatting.GREEN));
        } else {
            source.sendFeedback(Text.literal("[时空回溯] 模式：服务端未安装本模组，回退不可用（不记录、不弹提示）")
                    .formatted(Formatting.RED));
        }
        return 1;
    }

    private static int reload(FabricClientCommandSource source) {
        RewindConfig.load();
        RewindConfig config = RewindConfig.get();
        source.sendFeedback(Text.literal("[时空回溯] 配置已重载：保留 " + config.retentionSeconds + " 秒，检测间隔 "
                + config.checkIntervalTicks + " tick").formatted(Formatting.GREEN));
        return 1;
    }

    private static int clear(FabricClientCommandSource source) {
        RewindManager.clearAll();
        source.sendFeedback(Text.literal("[时空回溯] 已清空客户端本地缓存").formatted(Formatting.GREEN));
        return 1;
    }
}
