package com.jiudu.spacetime.mixin;

import com.jiudu.spacetime.record.RewindManager;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 记录玩家自己正在挖的方块。
 *
 * <p>玩家破坏方块时附近也可能有生物，如果不排除，会把玩家自己挖的方块
 * 误判成“生物破坏”并记录，回退时连玩家正常挖的方块一起恢复。</p>
 */
@Mixin(ClientPlayerInteractionManager.class)
public class ClientPlayerInteractionManagerMixin {

    @Inject(method = "breakBlock", at = @At("HEAD"))
    private void spacetime$markPlayerBroken(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        RewindManager.markPlayerBroken(pos);
    }
}
