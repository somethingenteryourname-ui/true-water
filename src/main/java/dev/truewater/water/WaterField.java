package dev.truewater.water;

import dev.truewater.Config;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Waterloggable;
import net.minecraft.fluid.Fluids;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Arrays;

/** Finds the lakes, ponds, rivers and oceans of a world and answers where their surface is right now. */
public class WaterField {
    public static final int NONE = WaterChunk.NONE;
    /** Height of still water inside its block. */
    public static final float STILL = 8f / 9f;
    /** Banks farther away than this make no difference. */
    static final int MARGIN = 10;
    private static final int SIZE = 16 + 2 * MARGIN;
    private static final int LOOK_DOWN = 24;
    private static final int UNKNOWN = Integer.MIN_VALUE + 1;
    /** Direction all rivers roughly run in; a river follows it along its own bed. */
    private static final float DOWNHILL_X = 0.8f, DOWNHILL_Z = 0.6f, CURRENT = 0.05f;

    protected static final class Scan {
        public final int[] top = new int[256];
        public final byte[] depth = new byte[256];
        public boolean any;
        public long tick;

        public boolean same(Scan o) {
            return Arrays.equals(top, o.top) && Arrays.equals(depth, o.depth);
        }
    }

    public final World world;
    protected final Long2ObjectOpenHashMap<Scan> scans = new Long2ObjectOpenHashMap<>();
    protected final Long2ObjectOpenHashMap<WaterChunk> chunks = new Long2ObjectOpenHashMap<>();
    private final Waves.Moment moment = new Waves.Moment();
    private long momentTick = Long.MIN_VALUE;
    private final Waves.Point first = new Waves.Point();
    private long lastSweep;

    public WaterField(World world) {
        this.world = world;
    }

    public static long key(int x, int z) {
        return x & 0xFFFFFFFFL | (long) z << 32;
    }

    protected WorldChunk loaded(int cx, int cz) {
        return world.getChunkManager().getWorldChunk(cx, cz, false);
    }

    // ------------------------------------------------------------------ finding water

    private static boolean isOpenWater(BlockState s) {
        return s.getFluidState().isOf(Fluids.WATER) && !(s.getBlock() instanceof Waterloggable);
    }

    protected Scan scan(WorldChunk chunk) {
        Scan out = new Scan();
        out.tick = world.getTime();
        BlockPos.Mutable p = new BlockPos.Mutable();
        int x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ(), bottom = world.getBottomY();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int i = z << 4 | x;
            out.top[i] = NONE;
            int start = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, x, z) + 1;
            boolean clear = true;
            for (int y = start; y > start - LOOK_DOWN && y >= bottom; y--) {
                BlockState s = chunk.getBlockState(p.set(x0 + x, y, z0 + z));
                if (isOpenWater(s)) {
                    if (!clear) break;
                    int d = 1;
                    while (d < 15 && y - d >= bottom && chunk.getBlockState(p.set(x0 + x, y - d, z0 + z)).getFluidState().isOf(Fluids.WATER)) d++;
                    out.top[i] = y;
                    out.depth[i] = (byte) d;
                    out.any = true;
                    break;
                }
                clear = s.getFluidState().isEmpty() && !s.isOpaqueFullCube();
            }
        }
        return out;
    }

    /** The scan of a chunk, or null when the chunk isn't loaded. */
    protected Scan scanOf(int cx, int cz) {
        Scan s = scans.get(key(cx, cz));
        if (s != null && world.getTime() - s.tick < 100 && world.getTime() >= s.tick) return s;
        WorldChunk c = loaded(cx, cz);
        if (c == null) return s;
        s = scan(c);
        scans.put(key(cx, cz), s);
        return s;
    }

    protected WaterChunk build(int cx, int cz) {
        WaterChunk out = new WaterChunk(cx, cz);
        out.builtTick = world.getTime();
        Scan mid = scanOf(cx, cz);
        if (mid == null || !mid.any) return out;

        int[] top = new int[SIZE * SIZE];
        byte[] deep = new byte[SIZE * SIZE];
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            Scan s = scanOf(cx + dx, cz + dz);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int wx = dx * 16 + x + MARGIN, wz = dz * 16 + z + MARGIN;
                if (wx < 0 || wz < 0 || wx >= SIZE || wz >= SIZE) continue;
                int i = wz * SIZE + wx;
                top[i] = s == null ? UNKNOWN : s.top[z << 4 | x];
                deep[i] = s == null ? 15 : s.depth[z << 4 | x];
            }
        }
        dropSmallWater(top);

        // distance to the nearest bank, in two passes over the window
        float[] bank = new float[SIZE * SIZE];
        for (int i = 0; i < bank.length; i++) bank[i] = top[i] == NONE ? 0 : MARGIN;
        for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            int i = z * SIZE + x;
            if (top[i] == NONE || top[i] == UNKNOWN) continue;
            // a step to water at another height counts as a bank too
            if (step(top, i, x > 0, -1) || step(top, i, x < SIZE - 1, 1) || step(top, i, z > 0, -SIZE) || step(top, i, z < SIZE - 1, SIZE)) bank[i] = 1;
        }
        for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            int i = z * SIZE + x;
            float b = bank[i];
            if (x > 0) b = Math.min(b, bank[i - 1] + 1);
            if (z > 0) b = Math.min(b, bank[i - SIZE] + 1);
            if (x > 0 && z > 0) b = Math.min(b, bank[i - SIZE - 1] + 1.414f);
            if (x < SIZE - 1 && z > 0) b = Math.min(b, bank[i - SIZE + 1] + 1.414f);
            bank[i] = b;
        }
        for (int z = SIZE - 1; z >= 0; z--) for (int x = SIZE - 1; x >= 0; x--) {
            int i = z * SIZE + x;
            float b = bank[i];
            if (x < SIZE - 1) b = Math.min(b, bank[i + 1] + 1);
            if (z < SIZE - 1) b = Math.min(b, bank[i + SIZE] + 1);
            if (x < SIZE - 1 && z < SIZE - 1) b = Math.min(b, bank[i + SIZE + 1] + 1.414f);
            if (x > 0 && z < SIZE - 1) b = Math.min(b, bank[i + SIZE - 1] + 1.414f);
            bank[i] = b;
        }

        int height = NONE;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int t = top[(z + MARGIN) * SIZE + x + MARGIN];
            if (t == NONE || t == UNKNOWN) continue;
            out.top[z << 4 | x] = t;
            out.any = true;
            height = t;
        }
        if (!out.any) return out;

        float[][] kind = new float[4][];
        for (int i = 0; i < 4; i++) kind[i] = kind(new BlockPos((cx + (i & 1)) << 4, height, (cz + (i >> 1)) << 4));

        for (int z = 0; z <= 16; z++) for (int x = 0; x <= 16; x++) {
            int c = z * 17 + x, i = (z + MARGIN) * SIZE + x + MARGIN;
            // the corner sits between the cells i - SIZE - 1, i - SIZE, i - 1 and i
            out.bank[c] = (bank[i] + bank[i - 1] + bank[i - SIZE] + bank[i - SIZE - 1]) / 4;
            out.depth[c] = (deep(top, deep, i) + deep(top, deep, i - 1) + deep(top, deep, i - SIZE) + deep(top, deep, i - SIZE - 1)) / 4f;
            float gx = 0, gz = 0;
            for (int o = -2; o < 2; o++) {
                gx += bank[i + o * SIZE + 1] - bank[i + o * SIZE - 2];
                gz += bank[i + SIZE + o] - bank[i - 2 * SIZE + o];
            }
            float len = (float) Math.sqrt(gx * gx + gz * gz);
            float nx = len < 0.5f ? 0 : gx / len, nz = len < 0.5f ? 0 : gz / len;
            out.shoreX[c] = nx;
            out.shoreZ[c] = nz;
            float fx = x / 16f, fz = z / 16f;
            out.energy[c] = MathHelper.lerp(fz, MathHelper.lerp(fx, kind[0][0], kind[1][0]), MathHelper.lerp(fx, kind[2][0], kind[3][0]));
            float r = MathHelper.lerp(fz, MathHelper.lerp(fx, kind[0][1], kind[1][1]), MathHelper.lerp(fx, kind[2][1], kind[3][1]));
            out.river[c] = r;
            float into = (nx * DOWNHILL_X + nz * DOWNHILL_Z) * (1 - Waves.smooth(3f, 8f, out.bank[c]));
            float speed = CURRENT * r * Waves.smooth(0f, 2.5f, out.bank[c]);
            out.flowX[c] = (DOWNHILL_X - nx * into) * speed;
            out.flowZ[c] = (DOWNHILL_Z - nz * into) * speed;
        }
        return out;
    }

    private static boolean step(int[] top, int i, boolean inside, int by) {
        return inside && top[i + by] != NONE && top[i + by] != UNKNOWN && top[i + by] != top[i];
    }

    private static int deep(int[] top, byte[] deep, int i) {
        return top[i] == NONE ? 0 : deep[i];
    }

    /** How much energy the waves have here, and how much of a river it is. */
    private float[] kind(BlockPos p) {
        RegistryEntry<Biome> b = world.getBiome(p);
        if (b.isIn(BiomeTags.IS_DEEP_OCEAN)) return new float[]{1.25f, 0};
        if (b.isIn(BiomeTags.IS_OCEAN)) return new float[]{1f, 0};
        if (b.isIn(BiomeTags.IS_BEACH)) return new float[]{0.85f, 0};
        if (b.isIn(BiomeTags.IS_RIVER)) return new float[]{0.4f, 1};
        return new float[]{0.55f, 0};
    }

    /** Farms, wells and infinite springs are not nature: leave them as they are. */
    private static void dropSmallWater(int[] top) {
        int least = Config.get().minimumBlocks;
        boolean[] seen = new boolean[top.length];
        int[] queue = new int[top.length];
        for (int start = 0; start < top.length; start++) {
            if (seen[start] || top[start] == NONE || top[start] == UNKNOWN) continue;
            int head = 0, tail = 0;
            boolean goesOn = false;
            queue[tail++] = start;
            seen[start] = true;
            while (head < tail) {
                int i = queue[head++], x = i % SIZE, z = i / SIZE;
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (nx < 0 || nz < 0 || nx >= SIZE || nz >= SIZE) {
                        goesOn = true;
                        continue;
                    }
                    int n = nz * SIZE + nx;
                    if (top[n] == UNKNOWN) goesOn = true;
                    if (!seen[n] && top[n] == top[start]) {
                        seen[n] = true;
                        queue[tail++] = n;
                    }
                }
            }
            if (!goesOn && tail < least) for (int i = 0; i < tail; i++) top[queue[i]] = NONE;
        }
    }

    // ------------------------------------------------------------------ asking about it

    protected WaterChunk chunk(int cx, int cz) {
        long now = world.getTime();
        if (now - lastSweep > 1200 || now < lastSweep) {
            lastSweep = now;
            chunks.values().removeIf(c -> now - c.builtTick > 1200 || now < c.builtTick);
            scans.values().removeIf(s -> now - s.tick > 1200 || now < s.tick);
        }
        WaterChunk c = chunks.get(key(cx, cz));
        if (c == null || now - c.builtTick > 100 || now < c.builtTick) {
            if (loaded(cx, cz) == null) return null;
            c = build(cx, cz);
            chunks.put(key(cx, cz), c);
        }
        return c;
    }

    protected Waves.Moment moment() {
        long now = world.getTime();
        if (now != momentTick) {
            momentTick = now;
            moment.set(now / 20.0, world.getRainGradient(1f), world.getThunderGradient(1f), Config.get().waveHeight);
        }
        return moment;
    }

    /** Extra height from ripples and splashes, which only the client knows about. */
    protected float ripple(double x, double z) {
        return 0;
    }

    /** The answer to {@link #surface}. */
    public static final class Surface {
        public double y;
        /** The top water block. */
        public int block;
        public float bank, flowX, flowZ;
        public final Waves.Point wave = new Waves.Point();
    }

    /** Fills in where the surface is above or below this place. False when there is no moving water near this height. */
    public boolean surface(double x, double y, double z, Surface out) {
        return surface(x, y, z, moment(), out);
    }

    public boolean surface(double x, double y, double z, Waves.Moment m, Surface out) {
        if (!Config.get().enabled) return false;
        int bx = MathHelper.floor(x), bz = MathHelper.floor(z);
        WaterChunk c = chunk(bx >> 4, bz >> 4);
        if (c == null || !c.any) return false;
        int top = c.top[(bz & 15) << 4 | bx & 15];
        if (top == NONE || Math.abs(y - top - STILL) > 4) return false;
        float px = (float) (x - (c.x << 4)), pz = (float) (z - (c.z << 4));
        float bank = c.mix(c.bank, px, pz), depth = c.mix(c.depth, px, pz), energy = c.mix(c.energy, px, pz), river = c.mix(c.river, px, pz);
        float sx = c.mix(c.shoreX, px, pz), sz = c.mix(c.shoreZ, px, pz);
        // the water that is here now came from slightly beside it
        Waves.at(m, x, z, bank, depth, energy, river, sx, sz, first);
        Waves.at(m, x - first.east, z - first.south, bank, depth, energy, river, sx, sz, out.wave);
        out.block = top;
        out.bank = bank;
        out.y = top + STILL + out.wave.up + ripple(x, z);
        out.flowX = c.mix(c.flowX, px, pz);
        out.flowZ = c.mix(c.flowZ, px, pz);
        return true;
    }

}
