package dev.truewater.client;

import dev.truewater.Config;
import dev.truewater.water.WaterChunk;
import dev.truewater.water.WaterField;
import dev.truewater.water.Waves;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;

/** The water around the camera: which chunks have moving water, and telling the game not to draw its flat one there. */
public final class ClientWater extends WaterField {
    private static final Long2ObjectOpenHashMap<WaterChunk> NOTHING = new Long2ObjectOpenHashMap<>();
    /** Read by the threads that build chunk meshes, so these maps are never changed, only replaced. */
    private static volatile Long2ObjectOpenHashMap<WaterChunk> taken = NOTHING;
    /** Chunks being handed back to the game. They stay visible until the game has drawn its own water again. */
    private static volatile Long2ObjectOpenHashMap<WaterChunk> returning = NOTHING;

    public final Ripples ripples = new Ripples();
    public final Splashes splashes = new Splashes(this);
    private final LongOpenHashSet dirty = new LongOpenHashSet();
    private final Waves.Moment drawn = new Waves.Moment();
    private int round, ticks;
    private boolean banksChanged;

    public ClientWater(ClientWorld world) {
        super(world);
        taken = NOTHING;
        returning = NOTHING;
    }

    // ------------------------------------------------------------------ called while chunk meshes are built

    /** Should the game leave out the top of this water block? */
    public static boolean hides(int x, int y, int z) {
        long k = key(x >> 4, z >> 4);
        WaterChunk c = taken.get(k);
        if (c != null) {
            if (c.top[(z & 15) << 4 | x & 15] != y) return false;
            if (c.clearedAt == 0) c.clearedAt = System.nanoTime();
            return true;
        }
        c = returning.get(k);
        if (c != null && c.clearedAt != 0) c.clearedAt = 0;
        return false;
    }

    // ------------------------------------------------------------------ keeping up with the world

    /** The chunk as last seen, without looking again. */
    public WaterChunk known(int cx, int cz) {
        return chunks.get(key(cx, cz));
    }

    @Override
    protected WaterChunk chunk(int cx, int cz) {
        return known(cx, cz);
    }

    @Override
    protected Scan scanOf(int cx, int cz) {
        return scans.get(key(cx, cz));
    }

    @Override
    protected float ripple(double x, double z) {
        return ripples.heightAt(x, z);
    }

    public static Iterable<WaterChunk> visible() {
        List<WaterChunk> l = new ArrayList<>(taken.values());
        l.addAll(returning.values());
        return l;
    }

    public static int count() {
        return taken.size();
    }

    public Waves.Moment moment(float tick) {
        return drawn.set((world.getTime() + (double) tick) / 20.0, world.getRainGradient(tick), world.getThunderGradient(tick), Config.get().waveHeight);
    }

    /** Gives all water back to the game, for example when the mod is switched off. */
    public void release() {
        Long2ObjectOpenHashMap<WaterChunk> old = taken;
        taken = NOTHING;
        returning = NOTHING;
        for (WaterChunk c : old.values()) redraw(c);
        chunks.clear();
        scans.clear();
        dirty.clear();
        ripples.clear();
        splashes.clear();
    }

    public void tick(MinecraftClient client) {
        if (!Config.get().enabled || Shaderpacks.active()) {
            if (!taken.isEmpty() || !chunks.isEmpty()) release();
            return;
        }
        Vec3d eye = client.gameRenderer.getCamera().getBlockPos().toCenterPos();
        int mx = MathHelper.floor(eye.x) >> 4, mz = MathHelper.floor(eye.z) >> 4, r = Config.get().radius;
        ticks++;

        forgetFar(mx, mz, r);
        look(mx, mz, r);
        rebuild(mx, mz, r);

        if (ripples.follow(eye.x, eye.z) || banksChanged && ticks % 4 == 0) {
            ripples.readBanks(this);
            banksChanged = false;
        }
        splashes.tick(client);
        ripples.step();
        if (!returning.isEmpty()) {
            Long2ObjectOpenHashMap<WaterChunk> left = new Long2ObjectOpenHashMap<>(returning);
            if (left.values().removeIf(c -> c.clearedAt == 0 || System.nanoTime() - c.clearedAt > 60_000_000_000L)) returning = left;
        }
    }

    private void forgetFar(int mx, int mz, int r) {
        scans.long2ObjectEntrySet().removeIf(e -> far(e.getLongKey(), mx, mz, r + 2) || loaded((int) e.getLongKey(), (int) (e.getLongKey() >> 32)) == null);
        List<WaterChunk> gone = null;
        for (WaterChunk c : chunks.values()) {
            if (far(key(c.x, c.z), mx, mz, r + 1) || !scans.containsKey(key(c.x, c.z))) {
                if (gone == null) gone = new ArrayList<>();
                gone.add(c);
            }
        }
        if (gone == null) return;
        Long2ObjectOpenHashMap<WaterChunk> mine = new Long2ObjectOpenHashMap<>(taken), back = new Long2ObjectOpenHashMap<>(returning);
        for (WaterChunk c : gone) {
            long k = key(c.x, c.z);
            chunks.remove(k);
            if (mine.remove(k) != null && loaded(c.x, c.z) != null && c.clearedAt != 0) back.put(k, c);
        }
        returning = back;
        taken = mine;
        for (WaterChunk c : gone) redraw(c);
    }

    private static boolean far(long k, int mx, int mz, int r) {
        return Math.abs((int) k - mx) > r || Math.abs((int) (k >> 32) - mz) > r;
    }

    private void look(int mx, int mz, int r) {
        // close chunks often, so that building in the water shows quickly, the others in turn
        if (ticks % 8 == 0) for (int i = 0; i < 9; i++) look(mx + i % 3 - 1, mz + i / 3 - 1);
        int wide = 2 * (r + 1) + 1, budget = 6;
        for (int tried = 0; tried < wide * wide && budget > 0; tried++) {
            round = (round + 1) % (wide * wide);
            int cx = mx + round % wide - r - 1, cz = mz + round / wide - r - 1;
            Scan s = scans.get(key(cx, cz));
            if (s != null && world.getTime() - s.tick < 60 && world.getTime() >= s.tick) continue;
            if (look(cx, cz)) budget--;
        }
    }

    private boolean look(int cx, int cz) {
        WorldChunk c = loaded(cx, cz);
        if (c == null) return false;
        Scan now = scan(c), old = scans.put(key(cx, cz), now);
        if (old == null || !old.same(now)) {
            for (int i = 0; i < 9; i++) dirty.add(key(cx + i % 3 - 1, cz + i / 3 - 1));
        } else if (now.any && chunks.containsKey(key(cx, cz)) && ticks % 3 == 0) {
            paint(chunks.get(key(cx, cz)));
        }
        return true;
    }

    private void rebuild(int mx, int mz, int r) {
        for (int budget = 5; budget > 0 && !dirty.isEmpty(); budget--) {
            long best = 0;
            int near = Integer.MAX_VALUE;
            for (long k : dirty) {
                int dx = (int) k - mx, dz = (int) (k >> 32) - mz, d = dx * dx + dz * dz;
                if (d < near) {
                    near = d;
                    best = k;
                }
            }
            dirty.remove(best);
            int cx = (int) best, cz = (int) (best >> 32);
            if (far(best, mx, mz, r) && !chunks.containsKey(best) || !scans.containsKey(best)) continue;
            WaterChunk made = build(cx, cz), old = chunks.put(best, made);
            banksChanged = true;
            if (made.any) {
                paint(made);
                findBeach(made);
            }
            boolean had = old != null && old.any;
            if (had) made.clearedAt = old.clearedAt;
            if (!made.any && !had) continue;
            Long2ObjectOpenHashMap<WaterChunk> mine = new Long2ObjectOpenHashMap<>(taken);
            if (made.any) mine.put(best, made);
            else mine.remove(best);
            if (returning.containsKey(best)) {
                Long2ObjectOpenHashMap<WaterChunk> back = new Long2ObjectOpenHashMap<>(returning);
                back.remove(best);
                returning = back;
            }
            taken = mine;
            if (!had || !made.sameSurface(old)) {
                redraw(made);
                if (had) redraw(old);
            }
        }
    }

    /** Asks the game to build the parts of this chunk again that have a water surface in them. */
    private static void redraw(WaterChunk c) {
        WorldRenderer renderer = MinecraftClient.getInstance().worldRenderer;
        int last = NONE;
        LongOpenHashSet done = new LongOpenHashSet();
        for (int y : c.top) {
            if (y == NONE || y == last) continue;
            last = y;
            if (done.add(y >> 4)) renderer.scheduleChunkRender(c.x, y >> 4, c.z);
        }
    }

    // ------------------------------------------------------------------ colour, light and beaches

    private void paint(WaterChunk c) {
        ClientWorld w = (ClientWorld) world;
        int[] tint = new int[18 * 18], shine = new int[18 * 18];
        int height = NONE;
        for (int y : c.top) if (y != NONE) {
            height = y;
            break;
        }
        if (height == NONE) return;
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int z = 0; z < 18; z++) for (int x = 0; x < 18; x++) {
            int bx = (c.x << 4) + x - 1, bz = (c.z << 4) + z - 1, i = z * 18 + x;
            Scan s = scans.get(key(bx >> 4, bz >> 4));
            int y = s == null ? NONE : s.top[(bz & 15) << 4 | bx & 15];
            if (y == NONE) {
                shine[i] = -1;
                continue;
            }
            tint[i] = BiomeColors.getWaterColor(w, p.set(bx, y, bz));
            shine[i] = WorldRenderer.getLightmapCoordinates(w, p.set(bx, y + 1, bz));
        }
        int[] color = new int[289], light = new int[289];
        for (int z = 0; z <= 16; z++) for (int x = 0; x <= 16; x++) {
            int n = 0, r = 0, g = 0, b = 0, block = 0, sky = 0;
            for (int k = 0; k < 4; k++) {
                int i = (z + (k >> 1)) * 18 + x + (k & 1);
                if (shine[i] == -1) continue;
                n++;
                r += tint[i] >> 16 & 255;
                g += tint[i] >> 8 & 255;
                b += tint[i] & 255;
                block += shine[i] & 0xFFFF;
                sky += shine[i] >>> 16;
            }
            if (n == 0) continue;
            color[z * 17 + x] = r / n << 16 | g / n << 8 | b / n;
            light[z * 17 + x] = block / n | sky / n << 16;
        }
        c.color = color;
        c.light = light;
    }

    private void findBeach(WaterChunk c) {
        List<Integer> found = new ArrayList<>();
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (c.top[z << 4 | x] != NONE) continue;
            int bx = (c.x << 4) + x, bz = (c.z << 4) + z, y = NONE;
            for (int k = 0; k < 4 && y == NONE; k++) {
                int nx = bx + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = bz + (k == 2 ? 1 : k == 3 ? -1 : 0);
                // only inside this chunk, the light and distance of the others isn't here
                if (nx >> 4 != c.x || nz >> 4 != c.z) continue;
                y = c.top[(nz & 15) << 4 | nx & 15];
            }
            if (y == NONE) continue;
            BlockState ground = world.getBlockState(p.set(bx, y, bz)), above = world.getBlockState(p.set(bx, y + 1, bz));
            if (!ground.isOpaqueFullCube() || !above.getFluidState().isEmpty() || above.isOpaqueFullCube()) continue;
            found.add(x);
            found.add(z);
            found.add(y);
        }
        c.beach = found.stream().mapToInt(Integer::intValue).toArray();
    }
}
