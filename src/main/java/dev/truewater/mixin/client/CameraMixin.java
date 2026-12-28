package dev.truewater.mixin.client;

import dev.truewater.client.ClientWater;
import dev.truewater.client.TrueWaterClient;
import dev.truewater.client.WaterRenderer;
import dev.truewater.water.WaterField;
import net.minecraft.block.enums.CameraSubmersionType;
import net.minecraft.client.render.Camera;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** You are under water when the wave is above your eyes, not when a block is. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private Vec3d pos;
    @Unique
    private final WaterField.Surface truewater$surface = new WaterField.Surface();

    @Inject(method = "getSubmersionType", at = @At("RETURN"), cancellable = true)
    private void truewater$wave(CallbackInfoReturnable<CameraSubmersionType> cir) {
        CameraSubmersionType type = cir.getReturnValue();
        if (type != CameraSubmersionType.WATER && type != CameraSubmersionType.NONE) return;
        ClientWater water = TrueWaterClient.water();
        if (water == null || !water.surface(pos.x, pos.y, pos.z, water.moment(WaterRenderer.tick), truewater$surface)) return;
        double y = truewater$surface.y;
        int block = truewater$surface.block;
        if (type == CameraSubmersionType.WATER && pos.y > y && pos.y > block - 2) cir.setReturnValue(CameraSubmersionType.NONE);
        else if (type == CameraSubmersionType.NONE && pos.y < y && pos.y > block) cir.setReturnValue(CameraSubmersionType.WATER);
    }
}
