package dev.truewater.client;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.truewater.Config;
import dev.truewater.Hello;
import dev.truewater.water.WaterField;
import dev.truewater.water.WaterFields;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class TrueWaterClient implements ClientModInitializer {
    private static ClientWater water;

    /** The water of the world on screen, or null. Only for the main thread. */
    public static ClientWater water() {
        return water;
    }

    @Override
    public void onInitializeClient() {
        WaterRenderer.init();
        WaterFields.client = world -> water != null && water.world == world && serverAgrees() ? water : null;
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null) {
                water = null;
                return;
            }
            if (water == null || water.world != client.world) water = new ClientWater(client.world);
            if (!client.isPaused()) water.tick(client);
        });
        WorldRenderEvents.END_EXTRACTION.register(context -> {
            WaterRenderer.frustum = context.frustum();
            WaterRenderer.tick = context.tickCounter().getTickProgress(false);
        });
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(WaterRenderer::draw);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(literal("truewater")
                .executes(c -> status(c.getSource()))
                .then(literal("on").executes(c -> set(c.getSource(), () -> Config.get().enabled = true)))
                .then(literal("off").executes(c -> set(c.getSource(), () -> Config.get().enabled = false)))
                .then(literal("waves").then(argument("size", FloatArgumentType.floatArg(0, 3))
                        .executes(c -> set(c.getSource(), () -> Config.get().waveHeight = FloatArgumentType.getFloat(c, "size")))))
                .then(literal("splashes").then(argument("size", FloatArgumentType.floatArg(0, 3))
                        .executes(c -> set(c.getSource(), () -> Config.get().splashSize = FloatArgumentType.getFloat(c, "size")))))
                .then(literal("distance").then(argument("chunks", IntegerArgumentType.integer(2, 12))
                        .executes(c -> set(c.getSource(), () -> Config.get().radius = IntegerArgumentType.getInteger(c, "chunks")))))
                .then(literal("physics")
                        .then(literal("on").executes(c -> set(c.getSource(), () -> Config.get().physics = true)))
                        .then(literal("off").executes(c -> set(c.getSource(), () -> Config.get().physics = false))))
                .then(literal("splash").then(argument("size", FloatArgumentType.floatArg(0.05f, 4))
                        .executes(c -> splash(c.getSource(), FloatArgumentType.getFloat(c, "size")))))));
    }

    /** On a server without the mod only the looks change, so that boats don't upset its movement checks. */
    private static boolean serverAgrees() {
        return MinecraftClient.getInstance().isInSingleplayer() || ClientPlayNetworking.canSend(Hello.ID);
    }

    private static int set(FabricClientCommandSource source, Runnable change) {
        change.run();
        Config.save();
        return status(source);
    }

    private static int status(FabricClientCommandSource source) {
        Config c = Config.get();
        source.sendFeedback(Text.literal("True Water is " + (c.enabled ? Shaderpacks.active() ? "waiting (a shader pack is drawing the water)" : "on" : "off")
                + "\nwaves " + c.waveHeight + ", splashes " + c.splashSize + ", distance " + c.radius + " chunks, physics " + (c.physics ? serverAgrees() ? "on" : "off on this server" : "off")
                + "\n" + ClientWater.count() + " chunks of water, " + WaterRenderer.lastQuads + " faces, " + WaterRenderer.lastMicros / 1000f + " ms a frame"));
        return 1;
    }

    /** Makes a splash where you look, to try the sizes. */
    private static int splash(FabricClientCommandSource source, float size) {
        if (water == null) return 0;
        Vec3d eye = source.getPlayer().getEyePos(), look = source.getPlayer().getRotationVec(1f);
        WaterField.Surface s = new WaterField.Surface();
        for (double d = 1; d < 60; d += 0.25) {
            Vec3d p = eye.add(look.multiply(d));
            if (water.surface(p.x, p.y, p.z, s) && p.y <= s.y) {
                water.splashes.splash(p.x, p.y, p.z, size);
                return 1;
            }
        }
        source.sendError(Text.literal("Look at some open water first."));
        return 0;
    }
}
