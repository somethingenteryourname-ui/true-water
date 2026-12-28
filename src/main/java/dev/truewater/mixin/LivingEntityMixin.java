package dev.truewater.mixin;

import dev.truewater.water.Floating;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "tickMovement", at = @At("TAIL"))
    private void truewater$swim(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.isLogicalSideForUpdatingMovement()) Floating.swimmer(self);
    }
}
