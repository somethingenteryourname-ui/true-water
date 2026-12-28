package dev.truewater;

import dev.truewater.water.WaterFields;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TrueWater implements ModInitializer {
    public static final String ID = "truewater";
    public static final Logger LOG = LoggerFactory.getLogger("True Water");

    @Override
    public void onInitialize() {
        Config.load();
        // Only there so that a client can see whether the server has the mod too.
        PayloadTypeRegistry.playC2S().register(Hello.ID, Hello.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Hello.ID, (payload, context) -> {
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WaterFields.clearServer());
    }
}
