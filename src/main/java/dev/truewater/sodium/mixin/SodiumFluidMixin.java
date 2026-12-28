package dev.truewater.sodium.mixin;

import dev.truewater.client.ClientWater;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The same as FluidRendererMixin, for Sodium's own water. */
@Mixin(value = DefaultFluidRenderer.class, remap = false)
public abstract class SodiumFluidMixin {
    @Inject(method = "isSideExposed", at = @At("HEAD"), cancellable = true, remap = false)
    private void truewater$noFlatTop(BlockRenderView world, int x, int y, int z, Direction side, float height, CallbackInfoReturnable<Boolean> cir) {
        if (side == Direction.UP && ClientWater.hides(x, y, z)) cir.setReturnValue(false);
    }
}
