package dev.truewater.client;

import dev.truewater.Config;
import dev.truewater.water.WaterField;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Watches everything that touches the water, and makes splashes, wakes and flying drops out of it. */
public final class Splashes {
    static final int MOST = 6000;
    private static final float FALL = 0.04f;

    private static final class Seen {
        double x, y, z;
        boolean under;
        int tick, wait;
    }

    private record Jet(double x, double z, double y, float size, int at) {
    }

    final float[] x = new float[MOST], y = new float[MOST], z = new float[MOST];
    final float[] vx = new float[MOST], vy = new float[MOST], vz = new float[MOST], size = new float[MOST];
    /** Drops have life 0; mist counts down from its age. */
    final short[] life = new short[MOST], lifeStart = new short[MOST];
    int count;
    /** Drops are stored relative to this block, so that they stay exact far away from the middle of the world. */
    int baseX, baseZ;

    private final ClientWater water;
    private final Int2ObjectOpenHashMap<Seen> seen = new Int2ObjectOpenHashMap<>();
    private final List<Jet> jets = new ArrayList<>();
    private final WaterField.Surface surface = new WaterField.Surface();
    private final Random random = new Random();
    private final BlockPos.Mutable pos = new BlockPos.Mutable();
    private int ticks;
    public float lastSplash;

    Splashes(ClientWater water) {
        this.water = water;
    }

    void clear() {
        count = 0;
        seen.clear();
        jets.clear();
    }

    void tick(MinecraftClient client) {
        ticks++;
        BlockPos eye = client.gameRenderer.getCamera().getBlockPos();
        if (count == 0) {
            baseX = eye.getX();
            baseZ = eye.getZ();
        }
        moveDrops();
        ClientWorld world = (ClientWorld) water.world;
        for (Entity e : world.getEntities()) {
            double dx = e.getX() - eye.getX(), dz = e.getZ() - eye.getZ();
            if (dx * dx + dz * dz < 60 * 60 && !e.isSpectator()) watch(e);
        }
        if (ticks % 40 == 0) seen.values().removeIf(s -> ticks - s.tick > 5);
        for (int i = jets.size() - 1; i >= 0; i--) {
            Jet j = jets.get(i);
            if (j.at > ticks) continue;
            jets.remove(i);
            jet(j);
        }
        rain(world, eye);
    }

    private void watch(Entity e) {
        Seen s = seen.get(e.getId());
        double ex = e.getX(), ey = e.getY(), ez = e.getZ();
        boolean fresh = s == null || ticks - s.tick > 3;
        if (s == null) seen.put(e.getId(), s = new Seen());
        double mx = ex - s.x, my = ey - s.y, mz = ez - s.z;
        boolean was = s.under;
        s.x = ex;
        s.y = ey;
        s.z = ez;
        s.tick = ticks;
        if (s.wait > 0) s.wait--;
        // something falling fast may be deep under the surface already when it is first seen in the water
        if (!water.surface(ex, ey - Math.min(0, my) * 0.5, ez, surface)) {
            s.under = false;
            return;
        }
        s.under = ey < surface.y;
        if (fresh || e.hasVehicle() || Math.abs(mx) + Math.abs(mz) + Math.abs(my) > 12) return;

        float wide = e.getWidth(), tall = e.getHeight();
        float bulk = (float) Math.cbrt(wide * wide * tall);
        if (!was && s.under && my < -0.12 && s.wait == 0) {
            s.wait = 6;
            splash(ex, ez, bulk * (float) Math.min(4, -my), true);
        } else if (was && !s.under && my > 0.28 && s.wait == 0) {
            s.wait = 6;
            splash(ex, ez, bulk * (float) Math.min(4, my) * 0.45f, true);
        }

        boolean crosses = s.under && ey + tall > surface.y - 0.35;
        double speed = Math.sqrt(mx * mx + mz * mz);
        if (!crosses) return;
        if (speed > 0.02) {
            // it shoves the water up in front and leaves a hollow behind: the V shaped wake follows from that
            double ax = mx / speed, az = mz / speed, half = wide * 0.5 + 0.2;
            float a = (float) Math.min(0.16, speed * (0.10 + wide * 0.22));
            water.ripples.push(ex + ax * half, ez + az * half, wide * 0.55f, -a);
            water.ripples.push(ex - ax * half, ez - az * half, wide * 0.55f, a);
            boolean boat = e instanceof AbstractBoatEntity;
            if (boat && speed > 0.1 || speed > 0.16) {
                water.ripples.addFoam(ex - ax * half * 1.3, ez - az * half * 1.3, wide * 0.7f, (float) Math.min(0.5, speed * 0.9));
                if (boat && speed > 0.2) for (int side = -1; side <= 1; side += 2) {
                    for (int i = 0; i < speed * 6; i++) drop(ex + ax * half - az * side * 0.6, surface.y + 0.1, ez + az * half + ax * side * 0.6,
                            (float) (mx * 0.6 - az * side * (0.05 + random.nextFloat() * 0.1)), 0.08f + random.nextFloat() * 0.14f,
                            (float) (mz * 0.6 + ax * side * (0.05 + random.nextFloat() * 0.1)), 0.03f + random.nextFloat() * 0.04f);
                }
            }
        }
        if (Math.abs(my) > 0.03) water.ripples.push(ex, ez, wide * 0.6f, (float) Math.max(-0.1, Math.min(0.1, -my * bulk * 0.35)));
    }

    /**
     * @param strength size of the thing times its speed. An item is about 0.05, a jump into a lake 0.4, a fall from a
     *                 tower 1.5 and up
     */
    public void splash(double sx, double sz, float strength, boolean sound) {
        strength = Math.min(4.5f, strength * Config.get().splashSize);
        if (strength < 0.02f || !water.surface(sx, surface.block + 1, sz, surface)) return;
        lastSplash = strength;
        double sy = surface.y;
        float s = (float) Math.pow(strength, 0.6), wide = 0.35f + strength * 0.75f;
        water.ripples.push(sx, sz, wide, Math.min(1.2f, 0.06f + strength * 0.62f));
        water.ripples.addFoam(sx, sz, wide * 1.7f, Math.min(1f, strength * 1.2f));

        // the crown: drops thrown up and out in a ring
        int n = Math.min(1800, (int) (8 + 380 * Math.pow(strength, 1.35)));
        for (int i = 0; i < n; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a), out = (0.03f + 0.15f * random.nextFloat() * (0.6f + 0.4f * (float) Math.sin(a * 5 + sx))) * s;
            float up = (0.12f + 0.42f * (float) Math.sqrt(random.nextFloat())) * s;
            drop(sx + cos * wide * 0.6, sy + 0.05, sz + sin * wide * 0.6, cos * out, up, sin * out, (0.018f + 0.034f * random.nextFloat() * random.nextFloat()) * (0.8f + s * 0.4f));
        }
        if (strength > 0.35f) {
            for (int i = 0; i < Math.min(60, strength * 16); i++) {
                double a = random.nextDouble() * Math.PI * 2;
                mist(sx + Math.cos(a) * wide * 0.7, sy + 0.2 + random.nextFloat() * s * 0.6, sz + Math.sin(a) * wide * 0.7,
                        (float) Math.cos(a) * 0.05f * s, (0.05f + 0.13f * random.nextFloat()) * s, (float) Math.sin(a) * 0.05f * s, 0.3f + 0.45f * s * random.nextFloat());
            }
            // the hole closes again and shoots a column of water up
            jets.add(new Jet(sx, sz, sy, strength, ticks + 4 + (int) (strength * 3)));
        }
        if (sound && strength > 0.12f) {
            float loud = Math.min(2.5f, 0.15f + strength * 0.8f), pitch = Math.max(0.45f, 1.25f - strength * 0.3f) + random.nextFloat() * 0.1f;
            water.world.playSoundClient(sx, sy, sz, strength > 0.9f ? SoundEvents.ENTITY_PLAYER_SPLASH_HIGH_SPEED : SoundEvents.ENTITY_GENERIC_SPLASH, SoundCategory.AMBIENT, loud, pitch, false);
        }
    }

    public void splash(double sx, double sy, double sz, float strength) {
        if (water.surface(sx, sy, sz, surface)) splash(sx, sz, strength, true);
    }

    private void jet(Jet j) {
        float s = (float) Math.pow(j.size, 0.6);
        water.ripples.push(j.x, j.z, 0.35f + j.size * 0.45f, -Math.min(1.1f, j.size * 0.5f));
        water.ripples.addFoam(j.x, j.z, 0.6f + j.size, 0.6f);
        for (int i = 0; i < Math.min(900, 190 * Math.pow(j.size, 1.2)); i++) {
            double a = random.nextDouble() * Math.PI * 2;
            float r = random.nextFloat(), out = 0.035f * r * s;
            drop(j.x + Math.cos(a) * 0.2 * s * r, j.y + 0.1, j.z + Math.sin(a) * 0.2 * s * r, (float) Math.cos(a) * out,
                    (0.15f + 0.6f * random.nextFloat()) * s, (float) Math.sin(a) * out, (0.02f + 0.045f * random.nextFloat() * random.nextFloat()) * (0.8f + s * 0.4f));
        }
    }

    /** An explosion in or just above the water. */
    public void explosion(double ex, double ey, double ez, float radius) {
        if (!water.surface(ex, ey, ez, surface)) return;
        double off = Math.abs(ey - surface.y);
        float strength = (float) (radius * 0.75 - off * 0.35);
        if (strength > 0.2f) splash(ex, ez, strength, true);
    }

    private void rain(ClientWorld world, BlockPos eye) {
        float rain = world.getRainGradient(1f);
        if (rain < 0.2f) return;
        for (int i = 0; i < 26 * rain; i++) {
            double rx = eye.getX() + random.nextDouble() * 40 - 20, rz = eye.getZ() + random.nextDouble() * 40 - 20;
            if (!water.surface(rx, eye.getY(), rz, surface) && !water.surface(rx, eye.getY() - 5, rz, surface)) continue;
            if (!world.hasRain(pos.set(rx, surface.block + 1, rz))) continue;
            water.ripples.push(rx, rz, 0.5f, 0.012f + random.nextFloat() * 0.012f);
            if (random.nextInt(3) == 0) drop(rx, surface.y + 0.03, rz, 0, 0.07f + random.nextFloat() * 0.05f, 0, 0.02f);
        }
    }

    // ------------------------------------------------------------------ drops

    private void drop(double dx, double dy, double dz, float mx, float my, float mz, float big) {
        add(dx, dy, dz, mx, my, mz, big, 0);
    }

    private void mist(double dx, double dy, double dz, float mx, float my, float mz, float big) {
        add(dx, dy, dz, mx, my, mz, big, 16 + random.nextInt(16));
    }

    private void add(double dx, double dy, double dz, float mx, float my, float mz, float big, int age) {
        if (count >= MOST) return;
        int i = count++;
        x[i] = (float) (dx - baseX);
        y[i] = (float) dy;
        z[i] = (float) (dz - baseZ);
        vx[i] = mx;
        vy[i] = my;
        vz[i] = mz;
        size[i] = big;
        life[i] = lifeStart[i] = (short) age;
    }

    private void moveDrops() {
        for (int i = count - 1; i >= 0; i--) {
            boolean fog = lifeStart[i] > 0;
            x[i] += vx[i];
            y[i] += vy[i];
            z[i] += vz[i];
            if (fog) {
                vx[i] *= 0.93f;
                vy[i] = vy[i] * 0.93f - 0.004f;
                vz[i] *= 0.93f;
                if (--life[i] <= 0) remove(i);
                continue;
            }
            vx[i] *= 0.985f;
            vy[i] = (vy[i] - FALL) * 0.985f;
            vz[i] *= 0.985f;
            double wx = baseX + (double) x[i], wz = baseZ + (double) z[i];
            boolean overWater = water.surface(wx, y[i], wz, surface);
            if (overWater && vy[i] < 0) {
                if (y[i] < surface.y) {
                    if (size[i] > 0.045f || (i & 7) == 0) water.ripples.push(wx, wz, 0.5f, Math.min(0.03f, size[i] * -vy[i] * 0.6f));
                    remove(i);
                }
            } else if (y[i] < water.world.getBottomY()) {
                remove(i);
            } else {
                pos.set(MathHelper.floor(wx), MathHelper.floor(y[i]), MathHelper.floor(wz));
                var state = water.world.getBlockState(pos);
                if (!state.isAir() && (!overWater && !state.getFluidState().isEmpty() || !state.getCollisionShape(water.world, pos).isEmpty())) remove(i);
            }
        }
    }

    private void remove(int i) {
        int l = --count;
        x[i] = x[l];
        y[i] = y[l];
        z[i] = z[l];
        vx[i] = vx[l];
        vy[i] = vy[l];
        vz[i] = vz[l];
        size[i] = size[l];
        life[i] = life[l];
        lifeStart[i] = lifeStart[l];
    }
}
