package com.jiudu.spacetime.mixin;

import com.jiudu.spacetime.server.ServerRewindManager;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 服务端方块变化捕获。
 *
 * <p>放在通用 mixins 列表里，专用服务端和单人游戏的内置服务端都会加载。
 * 通过 instanceof ServerWorld 过滤，负责把权威的方块变化连同容器内容记录下来。</p>
 */
@Mixin(World.class)
public class ServerWorldMixin {

    @Inject(
            method = "setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;II)Z",
            at = @At("HEAD")
    )
    private void spacetime$captureServerChange(BlockPos pos, BlockState state, int flags, int maxUpdateDepth,
                                               CallbackInfoReturnable<Boolean> cir) {
        World world = (World) (Object) this;
        if (!(world instanceof ServerWorld serverWorld)) {
            return;
        }

        BlockState oldState = serverWorld.getBlockState(pos);
        if (oldState != state) {
            ServerRewindManager.onBlockChanged(serverWorld, pos, oldState, state);
        }
    }
}
