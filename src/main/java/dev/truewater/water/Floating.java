package dev.truewater.water;

import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;

/** How waves and currents move things that are in the water. Speeds here are blocks per tick. */
public final class Floating {
    private Floating() {
    }

    /** Dropped items ride on the surface instead of sitting at a fixed height. */
    public static void item(Entity e) {
        WaterField f = near(e);
        if (f == null) return;
        WaterField.Surface s = new WaterField.Surface();
        if (!f.surface(e.getX(), e.getY(), e.getZ(), s)) return;
        double under = s.y - 0.18 - e.getY();
        Vec3d v = e.getVelocity();
        if (under < -0.05) {
            // the wave went down and left it behind: let it fall after the water
            if (e.isTouchingWater()) e.setVelocity(v.x, v.y - 0.04, v.z);
            return;
        }
        double up = v.y * 0.8 + 0.032 + Math.max(-0.02, Math.min(0.12, under * 0.12));
        e.setVelocity(v.x * 0.97 + s.flowX * 0.05 + s.wave.speedEast * 0.0025, Math.min(up, 0.35), v.z * 0.97 + s.flowZ * 0.05 + s.wave.speedSouth * 0.0025);
    }

    /** Swimmers near the surface are lifted and lowered by it, and rivers carry them along. */
    public static void swimmer(Entity e) {
        if (!e.isTouchingWater() || e.hasVehicle()) return;
        WaterField f = near(e);
        if (f == null) return;
        WaterField.Surface s = new WaterField.Surface();
        if (!f.surface(e.getX(), e.getY() + e.getHeight() * 0.6, e.getZ(), s)) return;
        double deep = s.y - (e.getY() + e.getHeight());
        if (e.isOnGround() || deep > 4) return;
        // the pull of a wave dies away with depth
        double k = 0.2 / 20 * Math.exp(-Math.max(0, deep) * 0.6);
        Vec3d v = e.getVelocity();
        e.setVelocity(v.x + s.wave.speedEast * k * 0.6 + s.flowX * 0.12, v.y + s.wave.speedUp * k, v.z + s.wave.speedSouth * k * 0.6 + s.flowZ * 0.12);
    }

    private static WaterField near(Entity e) {
        return WaterFields.forPhysics(e.getEntityWorld());
    }
}
