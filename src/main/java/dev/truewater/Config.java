package dev.truewater;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Saved in config/truewater.json. The /truewater command changes the same values while you play. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile Config current = new Config();

    /** Draw moving water. Off means Minecraft's own flat water. */
    public boolean enabled = true;
    /** Wave size. 1 is normal, 0 is flat, 3 is huge. */
    public float waveHeight = 1f;
    /** Splash size. 1 is normal. */
    public float splashSize = 1f;
    /** How many chunks around you have moving water. */
    public int radius = 5;
    /** Boats, items, mobs and players move with the waves. */
    public boolean physics = true;
    /** Water smaller than this many blocks (farms, wells, infinite springs) stays normal. */
    public int minimumBlocks = 20;

    public static Config get() {
        return current;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("truewater.json");
    }

    public static void load() {
        Path f = file();
        if (Files.exists(f)) {
            try {
                Config c = GSON.fromJson(Files.readString(f), Config.class);
                if (c != null) current = c;
            } catch (IOException | RuntimeException e) {
                TrueWater.LOG.warn("Could not read {}, using the normal settings", f, e);
            }
        }
        current.limit();
        save();
    }

    public static void save() {
        current.limit();
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(current));
        } catch (IOException e) {
            TrueWater.LOG.warn("Could not save the settings", e);
        }
    }

    private void limit() {
        waveHeight = clamp(waveHeight, 0f, 3f, 1f);
        splashSize = clamp(splashSize, 0f, 3f, 1f);
        radius = Math.max(2, Math.min(12, radius));
        minimumBlocks = Math.max(1, Math.min(400, minimumBlocks));
    }

    private static float clamp(float v, float lo, float hi, float fallback) {
        return Float.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : fallback;
    }
}
