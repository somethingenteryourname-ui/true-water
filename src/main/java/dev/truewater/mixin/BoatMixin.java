package dev.truewater.mixin;

import dev.truewater.water.WaterField;
import dev.truewater.water.WaterFields;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Boats float on the wave instead of on the block. */
@Mixin(AbstractBoatEntity.class)
public abstract class BoatMixin extends Entity {
    @Shadow
    private double waterLevel;
    @Unique
    private WaterField.Surface truewater$surface;

    private BoatMixin(EntityType<?> type, World world) {
        super(type, world);
    }

    @Unique
    private boolean truewater$find() {
        WaterField field = WaterFields.forPhysics(getEntityWorld());
        if (field == null) return false;
        if (truewater$surface == null) truewater$surface = new WaterField.Surface();
        return field.surface(getX(), getY(), getZ(), truewater$surface);
    }

    @Inject(method = "checkBoatInWater", at = @At("HEAD"), cancellable = true)
    private void truewater$onWave(CallbackInfoReturnable<Boolean> cir) {
        if (!truewater$find()) return;
        waterLevel = truewater$surface.y;
        cir.setReturnValue(getBoundingBox().minY < truewater$surface.y);
    }

    @Inject(method = "getUnderWaterLocation", at = @At("HEAD"), cancellable = true)
    private void truewater$underWave(CallbackInfoReturnable<Object> cir) {
        // a boat in the hollow between two waves is not a sinking boat
        if (truewater$find() && getBoundingBox().maxY > truewater$surface.y - 0.1) cir.setReturnValue(null);
    }

    @Inject(method = "getWaterHeightBelow", at = @At("HEAD"), cancellable = true)
    private void truewater$landOnWave(CallbackInfoReturnable<Float> cir) {
        if (truewater$find()) cir.setReturnValue((float) truewater$surface.y);
    }

    @Inject(method = "updateVelocity", at = @At("TAIL"))
    private void truewater$drift(CallbackInfo ci) {
        if (!truewater$find() || getY() > truewater$surface.y + 0.1) return;
        Vec3d v = getVelocity();
        setVelocity(v.x + truewater$surface.flowX * 0.08 + truewater$surface.wave.speedEast * 0.0012, v.y,
                v.z + truewater$surface.flowZ * 0.08 + truewater$surface.wave.speedSouth * 0.0012);
    }
}
