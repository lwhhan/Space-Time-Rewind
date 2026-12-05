package com.jiudu.spacetime.net;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

import java.util.List;

/**
 * 双端共用的网络通道定义与服务端发送工具。
 *
 * <p>1.20.1 使用 Identifier + PacketByteBuf 的经典网络 API。</p>
 *
 * <p>注意：这里只放服务端也能安全加载的代码，客户端专用的收发在
 * {@link ClientRewindNetworking} 里，避免专用服务端加载到客户端类。</p>
 */
public final class RewindNetworking {

    /** C2S：客户端请求回退某个区块。 */
    public static final Identifier REWIND_REQUEST = new Identifier("spacetime_rewind", "rewind_request");

    /** S2C：服务端通知客户端“检测到生物破坏”，一次可携带多个区块。 */
    public static final Identifier REWIND_NOTICE = new Identifier("spacetime_rewind", "rewind_notice");

    /** S2C：服务端回执回退结果。 */
    public static final Identifier REWIND_RESULT = new Identifier("spacetime_rewind", "rewind_result");

    private RewindNetworking() {
    }

    /**
     * 服务端发送破坏通知。
     *
     * <p>一次破坏可能同时波及多个区块，这里打包成一条消息发出，
     * 客户端只弹一次提示。客户端没装本模组时直接跳过，避免 send 抛异常。</p>
     */
    public static void sendNotice(ServerPlayerEntity player, List<ChunkNotice> notices) {
        if (notices == null || notices.isEmpty()) {
            return;
        }
        if (!ServerPlayNetworking.canSend(player, REWIND_NOTICE)) {
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(notices.size());
        for (ChunkNotice notice : notices) {
            buf.writeInt(notice.chunkX());
            buf.writeInt(notice.chunkZ());
            buf.writeInt(notice.count());
            buf.writeInt(notice.blockX());
            buf.writeInt(notice.blockY());
            buf.writeInt(notice.blockZ());
        }
        ServerPlayNetworking.send(player, REWIND_NOTICE, buf);
    }

    /** 服务端发送回退结果。客户端没装本模组时直接跳过。 */
    public static void sendResult(ServerPlayerEntity player, int chunkX, int chunkZ, int restored) {
        if (!ServerPlayNetworking.canSend(player, REWIND_RESULT)) {
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(chunkX);
        buf.writeInt(chunkZ);
        buf.writeInt(restored);
        ServerPlayNetworking.send(player, REWIND_RESULT, buf);
    }
}
