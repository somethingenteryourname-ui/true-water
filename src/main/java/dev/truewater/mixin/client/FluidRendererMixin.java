package dev.truewater.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.truewater.client.ClientWater;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.block.FluidRenderer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Leaves out the flat top of water that moves. Sides and bottoms stay the game's own. */
@Mixin(FluidRenderer.class)
public abstract class FluidRendererMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/block/FluidRenderer;shouldSkipRendering(Lnet/minecraft/util/math/Direction;FLnet/minecraft/block/BlockState;)Z"))
    private boolean truewater$noFlatTop(Direction side, float height, BlockState neighbour, Operation<Boolean> original, @Local(argsOnly = true) BlockPos pos) {
        if (side == Direction.UP && ClientWater.hides(pos.getX(), pos.getY(), pos.getZ())) return true;
        return original.call(side, height, neighbour);
    }
}
