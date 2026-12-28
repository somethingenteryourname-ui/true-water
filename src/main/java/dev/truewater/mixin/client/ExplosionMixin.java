package dev.truewater.mixin.client;

import dev.truewater.client.ClientWater;
import dev.truewater.client.TrueWaterClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class ExplosionMixin {
    @Inject(method = "onExplosion", at = @At("TAIL"))
    private void truewater$splash(ExplosionS2CPacket packet, CallbackInfo ci) {
        ClientWater water = TrueWaterClient.water();
        if (water != null) water.splashes.explosion(packet.center().x, packet.center().y, packet.center().z, packet.radius());
    }
}
