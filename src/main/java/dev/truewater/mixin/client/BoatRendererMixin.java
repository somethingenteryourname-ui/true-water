package dev.truewater.mixin.client;

import dev.truewater.client.ClientWater;
import dev.truewater.client.TrueWaterClient;
import dev.truewater.client.WaterRenderer;
import dev.truewater.water.WaterField;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.AbstractBoatEntityRenderer;
import net.minecraft.client.render.entity.state.BoatEntityRenderState;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boats lean with the wave they are on. */
@Mixin(AbstractBoatEntityRenderer.class)
public abstract class BoatRendererMixin {
    @Unique
    private static final WaterField.Surface truewater$surface = new WaterField.Surface();

    @Inject(method = "render(Lnet/minecraft/client/render/entity/state/BoatEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/util/math/MatrixStack;push()V", ordinal = 0, shift = At.Shift.AFTER))
    private void truewater$lean(BoatEntityRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue, CameraRenderState camera, CallbackInfo ci) {
        ClientWater water = TrueWaterClient.water();
        WaterField.Surface s = truewater$surface;
        if (water == null || !water.surface(state.x, state.y, state.z, water.moment(WaterRenderer.tick), s)) return;
        if (state.y > s.y + 0.4 || state.y < s.y - 1.2) return;
        double r = 0.9;
        float ripplesX = water.ripples.heightAt(state.x + r, state.z) - water.ripples.heightAt(state.x - r, state.z);
        float ripplesZ = water.ripples.heightAt(state.x, state.z + r) - water.ripples.heightAt(state.x, state.z - r);
        float sx = Math.max(-0.45f, Math.min(0.45f, s.wave.slopeX + ripplesX * 0.4f)), sz = Math.max(-0.45f, Math.min(0.45f, s.wave.slopeZ + ripplesZ * 0.4f));
        matrices.multiply(new Quaternionf().rotationTo(0, 1, 0, -sx, 1, -sz));
    }
}
