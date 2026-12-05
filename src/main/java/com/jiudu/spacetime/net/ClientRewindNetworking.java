package com.jiudu.spacetime.net;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.PacketByteBuf;

/**
 * 客户端专用的网络收发。
 */
public final class ClientRewindNetworking {

    private ClientRewindNetworking() {
    }

    /** 当前连接的服务端是否装了本模组。 */
    public static boolean hasServerSupport() {
        return ClientPlayNetworking.canSend(RewindNetworking.REWIND_REQUEST);
    }

    /** 客户端发送回退请求。 */
    public static void sendUndoRequest(int chunkX, int chunkZ) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(chunkX);
        buf.writeInt(chunkZ);
        ClientPlayNetworking.send(RewindNetworking.REWIND_REQUEST, buf);
    }
}
