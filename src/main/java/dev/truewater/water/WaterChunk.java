package dev.truewater.water;

import java.util.Arrays;

/** What is known about the open water in one chunk. Values with 289 entries belong to the 17 x 17 block corners. */
public final class WaterChunk {
    public static final int NONE = Integer.MIN_VALUE;

    public final int x, z;
    /** Height of the top water block in each column, or NONE. Only bodies of water that move are in here. */
    public final int[] top = new int[256];
    public final float[] bank = new float[289], depth = new float[289];
    public final float[] shoreX = new float[289], shoreZ = new float[289];
    public final float[] energy = new float[289], river = new float[289];
    /** The river's current, in blocks per tick. */
    public final float[] flowX = new float[289], flowZ = new float[289];
    public boolean any;
    long builtTick;

    // ---- only used by the client

    /** Water colour and light at the corners. */
    public int[] color, light;
    /** Dry blocks next to the water that waves can wash over: local x, local z, height of the water. */
    public int[] beach = new int[0];
    /** When the game first drew this chunk without its own water surface, in nanoseconds, or 0. */
    public volatile long clearedAt;

    WaterChunk(int x, int z) {
        this.x = x;
        this.z = z;
        Arrays.fill(top, NONE);
    }

    public float mix(float[] a, float px, float pz) {
        int ix = Math.max(0, Math.min(15, (int) px)), iz = Math.max(0, Math.min(15, (int) pz));
        float fx = px - ix, fz = pz - iz;
        int i = iz * 17 + ix;
        float n = a[i] + (a[i + 1] - a[i]) * fx, s = a[i + 17] + (a[i + 18] - a[i + 17]) * fx;
        return n + (s - n) * fz;
    }

    public boolean sameSurface(WaterChunk o) {
        return Arrays.equals(top, o.top);
    }
}
