package dev.truewater.mixin;

import dev.truewater.water.Floating;
import net.minecraft.entity.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void truewater$float(CallbackInfo ci) {
        ItemEntity self = (ItemEntity) (Object) this;
        if (!self.isRemoved()) Floating.item(self);
    }
}
