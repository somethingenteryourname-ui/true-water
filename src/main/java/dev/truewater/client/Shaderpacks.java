package dev.truewater.client;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;

/** Shader packs draw their own water, so this mod steps aside while an Iris shader pack is on. */
final class Shaderpacks {
    private static Object api;
    private static Method inUse;

    static {
        if (FabricLoader.getInstance().isModLoaded("iris")) {
            try {
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                api = c.getMethod("getInstance").invoke(null);
                inUse = c.getMethod("isShaderPackInUse");
            } catch (ReflectiveOperationException | LinkageError e) {
                dev.truewater.TrueWater.LOG.warn("Could not ask Iris about shader packs", e);
            }
        }
    }

    static boolean active() {
        try {
            return inUse != null && (boolean) inUse.invoke(api);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
