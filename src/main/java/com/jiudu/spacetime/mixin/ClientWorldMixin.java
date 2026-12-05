package com.jiudu.spacetime.mixin;

import com.jiudu.spacetime.record.RewindManager;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 拦截客户端世界的方块更新。
 *
 * <p>所有方块变化（爆炸、生物破坏、服务器同步、玩家放置）最终都会走
 * World#setBlockState，这里在写入前拿到旧状态，交给 RewindManager 判断是否需要记录。</p>
 *
 * <p>只注入客户端：通过 instanceof ClientWorld 过滤，避免影响专用服务端。</p>
 */
@Mixin(World.class)
public class ClientWorldMixin {

    @Inject(
            method = "setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;II)Z",
            at = @At("HEAD")
    )
    private void spacetime$captureBlockChange(BlockPos pos, BlockState state, int flags, int maxUpdateDepth,
                                              CallbackInfoReturnable<Boolean> cir) {
        World world = (World) (Object) this;
        if (!(world instanceof ClientWorld clientWorld)) {
            return;
        }

        BlockState oldState = clientWorld.getBlockState(pos);
        if (oldState != state) {
            RewindManager.onBlockChanged(clientWorld, pos, oldState, state);
        }
    }
}
