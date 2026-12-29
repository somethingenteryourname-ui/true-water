package dev.truewater.water;

/**
 * The wind waves. Six Gerstner waves that follow the real deep water relation between length and speed (long waves
 * travel faster), plus a shore wave that always rolls towards the nearest bank.
 * Everything comes from the world's clock, so the client and the server agree without sending anything.
 */
public final class Waves {
    private static final int N = 6;
    private static final double GRAVITY = 9.81;
    private static final float[] LENGTH = {26f, 17f, 11f, 6.5f, 3.9f, 2.4f};
    private static final float[] HEIGHT = {0.20f, 0.13f, 0.09f, 0.05f, 0.028f, 0.015f};
    private static final float[] ANGLE = {20, 50, -10, 75, -40, 110};
    private static final float[] DX = new float[N], DZ = new float[N], K = new float[N], OMEGA = new float[N];
    /** The same directions, scaled so that a place gives a position in the sine table straight away. */
    private static final double[] TABLE_X = new double[N], TABLE_Z = new double[N];
    /** How far the water also moves sideways, which makes crests sharp and troughs wide. */
    private static final float SHARP = 0.8f;

    private static final float SHORE_K = (float) (Math.PI * 2 / 5);
    private static final float SHORE_OMEGA = (float) (Math.PI * 2 / 2.8);

    private static final float[] SIN = new float[65536];
    private static final double TO_INDEX = 65536 / (Math.PI * 2);

    static {
        for (int i = 0; i < SIN.length; i++) SIN[i] = (float) Math.sin(i / TO_INDEX);
        for (int i = 0; i < N; i++) {
            double a = Math.toRadians(ANGLE[i]);
            DX[i] = (float) Math.cos(a);
            DZ[i] = (float) Math.sin(a);
            K[i] = (float) (Math.PI * 2 / LENGTH[i]);
            OMEGA[i] = (float) Math.sqrt(GRAVITY * K[i]);
            TABLE_X[i] = K[i] * DX[i] * TO_INDEX;
            TABLE_Z[i] = K[i] * DZ[i] * TO_INDEX;
        }
    }

    private Waves() {
    }

    static float sin(double angle) {
        return SIN[(int) (long) (angle * TO_INDEX) & 65535];
    }

    static float cos(double angle) {
        return SIN[((int) (long) (angle * TO_INDEX) + 16384) & 65535];
    }

    /** The state of the sea at one moment. */
    public static final class Moment {
        private final double[] turned = new double[N];
        private double shore;
        /** 1 on a calm day, up to 3 in a thunderstorm. */
        public float sea;

        public Moment set(double seconds, float rain, float thunder, float size) {
            for (int i = 0; i < N; i++) turned[i] = seconds * OMEGA[i] % (Math.PI * 2) * TO_INDEX;
            shore = seconds * SHORE_OMEGA % (Math.PI * 2);
            sea = (1f + 0.8f * rain + 1.2f * thunder) * size;
            return this;
        }
    }

    /** What the water does at one point. Lengths in blocks, speeds in blocks per second. */
    public static final class Point {
        public float up, east, south;
        public float slopeX, slopeZ;
        public float speedUp, speedEast, speedSouth;
        /** 0 to 1, how close this is to the top of a wave. */
        public float crest;
        /** 0 to 1, how much of a shore wave is arriving here. */
        public float shore;
    }

    static float smooth(float from, float to, float v) {
        float t = Math.max(0f, Math.min(1f, (v - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    /**
     * @param bank   distance to the nearest bank in blocks
     * @param depth  water depth in blocks
     * @param energy 1 for an ocean, less for lakes and rivers
     * @param river  1 in a river
     * @param shoreX direction away from the bank
     */
    public static void at(Moment m, double x, double z, float bank, float depth, float energy, float river, float shoreX, float shoreZ, Point o) {
        float up = 0, east = 0, south = 0, sx = 0, sz = 0, vy = 0, vx = 0, vz = 0, most = 0;
        float power = energy * m.sea;
        for (int i = 0; i < N; i++) {
            // a long wave needs room and depth to exist, so small ponds only get small ripples
            float a = HEIGHT[i] * power;
            if (bank < LENGTH[i] * 0.35f) a *= smooth(0, LENGTH[i] * 0.35f, bank);
            if (depth < LENGTH[i] * 0.1f) a *= depth / (LENGTH[i] * 0.1f);
            if (a < 1e-4f) continue;
            int phase = (int) (long) (TABLE_X[i] * x + TABLE_Z[i] * z - m.turned[i]);
            float s = SIN[phase & 65535], c = SIN[phase + 16384 & 65535];
            up += a * c;
            most += a;
            float side = -a * s * SHARP;
            east += side * DX[i];
            south += side * DZ[i];
            float slope = -a * K[i] * s;
            sx += slope * DX[i];
            sz += slope * DZ[i];
            float w = a * OMEGA[i];
            vy += w * s;
            vx += w * c * DX[i];
            vz += w * c * DZ[i];
        }
        o.crest = most < 0.05f ? 0 : Math.max(0f, up / most) * Math.min(1f, most);

        o.up = up;
        o.east = east;
        o.south = south;
        o.slopeX = sx;
        o.slopeZ = sz;
        o.speedUp = vy;
        o.speedEast = vx;
        o.speedSouth = vz;
        o.shore = 0;
        if (bank >= 9f) return;

        float calm = Math.max(0f, energy - 0.3f) * 1.4f * (1 - river) * Math.min(1.4f, m.sea);
        float zone = smooth(0f, 1.5f, bank) * (1 - smooth(5f, 9f, bank));
        double phase = SHORE_K * bank + m.shore;
        float s = sin(phase), c = cos(phase);
        o.shore = Math.max(0f, c) * Math.min(1f, calm) * (1 - smooth(4f, 8f, bank));
        float a = 0.11f * calm * zone;
        o.up += a * c;
        o.speedUp -= a * SHORE_OMEGA * s;
        o.slopeX -= a * SHORE_K * s * shoreX;
        o.slopeZ -= a * SHORE_K * s * shoreZ;
    }
}
