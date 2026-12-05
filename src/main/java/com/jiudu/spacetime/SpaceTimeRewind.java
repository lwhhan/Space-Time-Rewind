package com.jiudu.spacetime;

import com.jiudu.spacetime.config.RewindConfig;
import com.jiudu.spacetime.net.RewindNetworking;
import com.jiudu.spacetime.server.ServerRewindManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.world.ServerWorld;

/**
 * 模组主入口：服务端权威记录与回退执行。
 *
 * <p>客户端和服务端都要安装本模组。服务端负责记录和真正修改方块，
 * 客户端负责提示和发起请求。</p>
 */
public class SpaceTimeRewind implements ModInitializer {

    @Override
    public void onInitialize() {
        RewindConfig.load();

        ServerPlayNetworking.registerGlobalReceiver(RewindNetworking.REWIND_REQUEST,
                (server, player, handler, buf, responseSender) -> {
                    int chunkX = buf.readInt();
                    int chunkZ = buf.readInt();
                    server.execute(() -> ServerRewindManager.handleUndoRequest(player, chunkX, chunkZ));
                });

        // 玩家自己挖的方块先登记，避免旁边有苦力怕时被误判成生物破坏
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (world instanceof ServerWorld serverWorld) {
                ServerRewindManager.markPlayerBroken(serverWorld, pos);
            }
            return true;
        });

        ServerTickEvents.END_SERVER_TICK.register(ServerRewindManager::tick);

        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> ServerRewindManager.onPlayerDisconnect(handler.player));
    }
}
