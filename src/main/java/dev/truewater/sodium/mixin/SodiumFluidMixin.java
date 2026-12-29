package dev.truewater.sodium.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.truewater.client.ClientWater;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The same as FluidRendererMixin, for Sodium's own water. Sodium decides which faces to draw differently in almost
 * every version, but it always prepares a face with updateQuad and then writes it with writeQuad.
 */
@Mixin(value = DefaultFluidRenderer.class, remap = false)
public abstract class SodiumFluidMixin {
    @Unique
    private boolean truewater$skip;

    @Inject(method = "updateQuad", at = @At("HEAD"), remap = false)
    private void truewater$whichFace(CallbackInfo ci, @Local(argsOnly = true) BlockPos pos, @Local(argsOnly = true) Direction side) {
        truewater$skip = side == Direction.UP && ClientWater.hides(pos.getX(), pos.getY(), pos.getZ());
    }

    @Inject(method = "writeQuad", at = @At("HEAD"), cancellable = true, remap = false)
    private void truewater$noFlatTop(CallbackInfo ci) {
        if (truewater$skip) ci.cancel();
    }
}
