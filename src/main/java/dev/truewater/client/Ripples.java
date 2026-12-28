package dev.truewater.client;

import dev.truewater.water.WaterChunk;
import dev.truewater.water.WaterField;

import java.util.Arrays;

/**
 * A real water simulation (the 2D wave equation) on a grid of half blocks around the camera. Whatever touches the
 * water pushes it here, and the rings, wakes and echoes off the banks come out by themselves.
 */
public final class Ripples {
    public static final int N = 256;
    private static final int MASK = N - 1;
    /** Cells per block. */
    public static final int FINE = 2;
    private static final int SPONGE = 14;

    private float[] h = new float[N * N];
    private final float[] before = new float[N * N], v = new float[N * N], foam = new float[N * N];
    /** (wave speed * time step / cell size) squared, 0 where there is no water. */
    private final float[] speed = new float[N * N];
    private final float[] keep = new float[N * N];
    private int originX, originZ;
    private boolean placed;
    private int quiet;

    private static int at(int cx, int cz) {
        return (cz & MASK) * N + (cx & MASK);
    }

    private boolean inside(int cx, int cz) {
        return cx > originX && cz > originZ && cx < originX + N - 1 && cz < originZ + N - 1;
    }

    public void clear() {
        Arrays.fill(h, 0);
        Arrays.fill(before, 0);
        Arrays.fill(v, 0);
        Arrays.fill(foam, 0);
        placed = false;
        quiet = 100;
    }

    /** Keeps the grid around the camera. True when it moved and needs new banks. */
    public boolean follow(double x, double z) {
        int ox = ((int) Math.floor(x * FINE) - N / 2) & ~15, oz = ((int) Math.floor(z * FINE) - N / 2) & ~15;
        if (placed && Math.abs(ox - originX) < 32 && Math.abs(oz - originZ) < 32) return false;
        if (!placed || Math.abs(ox - originX) >= N || Math.abs(oz - originZ) >= N) {
            clear();
        } else {
            for (int cz = oz; cz < oz + N; cz++) for (int cx = ox; cx < ox + N; cx++) {
                if (cx >= originX && cz >= originZ && cx < originX + N && cz < originZ + N) continue;
                int i = at(cx, cz);
                h[i] = before[i] = v[i] = foam[i] = 0;
            }
        }
        originX = ox;
        originZ = oz;
        placed = true;
        return true;
    }

    /** Reads where the water is and how deep. Waves are slower in shallow water, which bends them towards the shore. */
    public void readBanks(ClientWater water) {
        WaterChunk c = null;
        int lastX = Integer.MIN_VALUE, lastZ = 0;
        for (int cz = originZ; cz < originZ + N; cz++) for (int cx = originX; cx < originX + N; cx++) {
            int i = at(cx, cz), bx = cx >> 1, bz = cz >> 1;
            if (c == null && lastX == Integer.MIN_VALUE || bx >> 4 != lastX || bz >> 4 != lastZ) {
                lastX = bx >> 4;
                lastZ = bz >> 4;
                c = water.known(lastX, lastZ);
            }
            float s = 0;
            if (c != null && inside(cx, cz) && c.top[(bz & 15) << 4 | bx & 15] != WaterField.NONE) {
                float deep = Math.max(0.7f, c.depth[(bz & 15) * 17 + (bx & 15)]);
                float blocksPerSecond = Math.min(5.5f, (float) Math.sqrt(9.81f * deep) * 0.8f);
                s = blocksPerSecond * FINE / 20f;
                s *= s;
            }
            speed[i] = s;
            if (s == 0) h[i] = v[i] = foam[i] = 0;
            int edge = Math.min(Math.min(cx - originX, cz - originZ), Math.min(originX + N - 1 - cx, originZ + N - 1 - cz));
            keep[i] = edge >= SPONGE ? 0.991f : 0.75f + 0.241f * edge / SPONGE;
        }
    }

    public void step() {
        System.arraycopy(h, 0, before, 0, h.length);
        if (quiet > 60) return;
        float most = 0;
        for (int z = 0; z < N; z++) {
            int row = z * N, up = ((z - 1) & MASK) * N, down = ((z + 1) & MASK) * N;
            for (int x = 0; x < N; x++) {
                int i = row + x;
                float s = speed[i];
                if (s == 0) continue;
                float here = h[i];
                int w = row + ((x - 1) & MASK), e = row + ((x + 1) & MASK), n = up + x, b = down + x;
                // a bank throws the wave back
                float push = (speed[w] == 0 ? 0 : h[w] - here) + (speed[e] == 0 ? 0 : h[e] - here)
                        + (speed[n] == 0 ? 0 : h[n] - here) + (speed[b] == 0 ? 0 : h[b] - here);
                v[i] = (v[i] + push * s) * keep[i];
            }
        }
        for (int i = 0; i < h.length; i++) {
            if (speed[i] == 0) continue;
            float a = Math.max(-1.4f, Math.min(1.4f, (h[i] + v[i]) * 0.998f));
            h[i] = a;
            foam[i] *= 0.965f;
            most = Math.max(most, Math.max(Math.abs(a), foam[i] * 0.02f));
        }
        quiet = most < 0.0006f ? quiet + 1 : 0;
    }

    /** Pushes the water down in the middle and up around it (or the other way round), without adding any water. */
    public void push(double x, double z, float radius, float amount) {
        if (!placed) return;
        float r = Math.max(0.5f, radius) * FINE;
        int reach = (int) Math.ceil(r * 2.6f), mx = (int) Math.round(x * FINE), mz = (int) Math.round(z * FINE);
        for (int cz = mz - reach; cz <= mz + reach; cz++) for (int cx = mx - reach; cx <= mx + reach; cx++) {
            if (!inside(cx, cz)) continue;
            int i = at(cx, cz);
            if (speed[i] == 0) continue;
            float dx = (float) (cx - x * FINE), dz = (float) (cz - z * FINE), q = (dx * dx + dz * dz) / (r * r);
            h[i] -= amount * (1 - q) * (float) Math.exp(-q);
        }
        quiet = 0;
    }

    public void addFoam(double x, double z, float radius, float amount) {
        if (!placed) return;
        float r = Math.max(0.5f, radius) * FINE;
        int reach = (int) Math.ceil(r), mx = (int) Math.round(x * FINE), mz = (int) Math.round(z * FINE);
        for (int cz = mz - reach; cz <= mz + reach; cz++) for (int cx = mx - reach; cx <= mx + reach; cx++) {
            if (!inside(cx, cz)) continue;
            int i = at(cx, cz);
            if (speed[i] == 0) continue;
            float dx = (float) (cx - x * FINE), dz = (float) (cz - z * FINE), q = 1 - (dx * dx + dz * dz) / (r * r);
            if (q > 0) foam[i] = Math.min(1f, foam[i] + amount * q);
        }
        quiet = 0;
    }

    /** Height, slope east, slope south and foam at a half-block corner. */
    public void corner(int cx, int cz, float tick, float[] out) {
        if (!placed || quiet > 60 || !inside(cx, cz)) {
            out[0] = out[1] = out[2] = out[3] = 0;
            return;
        }
        int i = at(cx, cz);
        float here = height(i, tick);
        int w = at(cx - 1, cz), e = at(cx + 1, cz), n = at(cx, cz - 1), s = at(cx, cz + 1);
        out[0] = here;
        out[1] = (height(e, tick) - height(w, tick)) * FINE / 2f;
        out[2] = (height(s, tick) - height(n, tick)) * FINE / 2f;
        out[3] = foam[i];
    }

    private float height(int i, float tick) {
        return before[i] + (h[i] - before[i]) * tick;
    }

    public float heightAt(double x, double z) {
        double gx = x * FINE, gz = z * FINE;
        int cx = (int) Math.floor(gx), cz = (int) Math.floor(gz);
        if (!placed || quiet > 60 || !inside(cx, cz) || !inside(cx + 1, cz + 1)) return 0;
        float fx = (float) (gx - cx), fz = (float) (gz - cz);
        float a = h[at(cx, cz)], b = h[at(cx + 1, cz)], c = h[at(cx, cz + 1)], d = h[at(cx + 1, cz + 1)];
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }
}
