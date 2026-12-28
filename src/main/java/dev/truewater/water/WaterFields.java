package dev.truewater.water;

import net.minecraft.world.World;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** One field per world. The client sets its own up, because it also knows ripples. */
public final class WaterFields {
    private static final Map<World, WaterField> SERVER = new ConcurrentHashMap<>();
    /** Null on a dedicated server. */
    public static Function<World, WaterField> client;

    private WaterFields() {
    }

    /** The water of this world, or null when it shouldn't move things here. */
    public static WaterField forPhysics(World world) {
        if (!dev.truewater.Config.get().physics || !dev.truewater.Config.get().enabled) return null;
        if (world.isClient()) return client == null ? null : client.apply(world);
        return SERVER.computeIfAbsent(world, WaterField::new);
    }

    public static void clearServer() {
        SERVER.clear();
    }
}
