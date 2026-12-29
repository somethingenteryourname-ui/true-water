package dev.truewater.client;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.truewater.Config;
import dev.truewater.TrueWater;
import dev.truewater.water.WaterChunk;
import dev.truewater.water.WaterField;
import dev.truewater.water.Waves;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.MappableRingBuffer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** Builds the moving surface and the flying drops every frame and draws them just before the game's own translucent blocks. */
public final class WaterRenderer {
    private static final RenderPipeline WATER = pipeline("water");
    private static final RenderPipeline DROPS = pipeline("drops");

    private static final class Mesh {
        final BufferAllocator allocator;
        final String name;
        MappableRingBuffer gpu;

        Mesh(String name, int bytes) {
            this.name = name;
            this.allocator = new BufferAllocator(bytes);
        }
    }

    private static final Mesh WATER_MESH = new Mesh("water", 1 << 22), DROP_MESH = new Mesh("drops", 1 << 18);
    /** Set at the start of each frame. */
    public static Frustum frustum;
    public static float tick;
    /** For the /truewater command. */
    public static volatile int lastQuads, lastMicros;

    private static final int MOST = 33 * 33;
    private static final float[] PX = new float[MOST], PY = new float[MOST], PZ = new float[MOST];
    private static final float[] NX = new float[MOST], NY = new float[MOST], NZ = new float[MOST];
    private static final float[] FOAM = new float[MOST], DEEP = new float[MOST];
    private static final int[] TINT = new int[MOST], LIGHT = new int[MOST], FLOW = new int[MOST];
    private static final float[] SURGE = new float[MOST];
    private static final Waves.Point POINT = new Waves.Point();
    private static final float[] RIPPLE = new float[4];

    private WaterRenderer() {
    }

    private static RenderPipeline pipeline(String name) {
        Identifier shader = Identifier.of(TrueWater.ID, "core/" + name);
        RenderPipeline.Builder b = RenderPipeline.builder(RenderPipelines.TRANSFORMS_PROJECTION_FOG_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.of(TrueWater.ID, "pipeline/" + name))
                .withVertexShader(shader)
                .withFragmentShader(shader)
                .withSampler("Sampler2")
                .withVertexFormat(VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL, VertexFormat.DrawMode.QUADS)
                .withBlend(BlendFunction.TRANSLUCENT)
                .withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
                .withDepthWrite(name.equals("water"))
                .withCull(false);
        // only the surface uses the block textures
        if (name.equals("water")) b.withSampler("Sampler0");
        return RenderPipelines.register(b.build());
    }

    /** Makes sure the pipelines are registered before the game loads its shaders. */
    public static void init() {
    }

    public static void draw(WorldRenderContext context) {
        ClientWater water = TrueWaterClient.water();
        MinecraftClient client = MinecraftClient.getInstance();
        if (water == null || client.world == null || !Config.get().enabled || Shaderpacks.active()) return;
        long start = System.nanoTime();
        Vec3d eye = context.worldState().cameraRenderState.pos;
        Uniforms u = uniforms(context, client);

        BufferBuilder b = new BufferBuilder(WATER_MESH.allocator, VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
        int quads = surface(b, water, eye);
        finish(client, WATER_MESH, WATER, b, u);

        if (water.splashes.count > 0) {
            b = new BufferBuilder(DROP_MESH.allocator, VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
            drops(b, client, water, eye);
            finish(client, DROP_MESH, DROPS, b, u);
        }
        lastQuads = quads;
        lastMicros = (int) ((System.nanoTime() - start) / 1000);
    }

    // ------------------------------------------------------------------ the surface

    private static int surface(BufferBuilder b, ClientWater water, Vec3d eye) {
        Waves.Moment moment = water.moment(tick);
        int mx = MathHelper.floor(eye.x) >> 4, mz = MathHelper.floor(eye.z) >> 4;
        long now = System.nanoTime();
        List<WaterChunk> list = new ArrayList<>();
        for (WaterChunk c : ClientWater.visible()) {
            // until the game has drawn this chunk without its flat water there is nothing to replace
            if (!c.any || c.color == null || c.clearedAt == 0 || now - c.clearedAt < 60_000_000L) continue;
            if (frustum != null && !frustum.isVisible(box(c))) continue;
            list.add(c);
        }
        // far to near, so that the front of a wave blends over what is behind it
        list.sort((p, q) -> Integer.compare(away(q, mx, mz), away(p, mx, mz)));
        int quads = 0;
        for (WaterChunk c : list) quads += chunk(b, water, moment, c, eye, mx, mz);
        return quads;
    }

    private static int away(WaterChunk c, int mx, int mz) {
        return Math.abs(c.x - mx) + Math.abs(c.z - mz);
    }

    private static Box box(WaterChunk c) {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int y : c.top) {
            if (y == WaterField.NONE) continue;
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        return new Box((c.x << 4) - 1, low - 2, (c.z << 4) - 1, (c.x << 4) + 17, high + 4, (c.z << 4) + 17);
    }

    private static boolean fine(int cx, int cz, int mx, int mz) {
        return Math.abs(cx - mx) <= 1 && Math.abs(cz - mz) <= 1;
    }

    private static int chunk(BufferBuilder b, ClientWater water, Waves.Moment moment, WaterChunk c, Vec3d eye, int mx, int mz) {
        boolean fine = fine(c.x, c.z, mx, mz);
        int n = fine ? 32 : 16, w = n + 1, cells = n / 16;
        int x0 = c.x << 4, z0 = c.z << 4;
        float fadeEnd = Config.get().radius * 16 - 3, fadeStart = fadeEnd - 18;
        for (int iz = 0; iz < w; iz++) for (int ix = 0; ix < w; ix++) {
            int i = iz * w + ix;
            float lx = (float) ix / cells, lz = (float) iz / cells;
            float bank, depth, energy, river, sx, sz, flowX, flowZ;
            int color, light;
            if ((ix % cells | iz % cells) == 0) {
                int k = iz / cells * 17 + ix / cells;
                bank = c.bank[k];
                depth = c.depth[k];
                energy = c.energy[k];
                river = c.river[k];
                sx = c.shoreX[k];
                sz = c.shoreZ[k];
                flowX = c.flowX[k];
                flowZ = c.flowZ[k];
            } else {
                bank = c.mix(c.bank, lx, lz);
                depth = c.mix(c.depth, lx, lz);
                energy = c.mix(c.energy, lx, lz);
                river = c.mix(c.river, lx, lz);
                sx = c.mix(c.shoreX, lx, lz);
                sz = c.mix(c.shoreZ, lx, lz);
                flowX = c.mix(c.flowX, lx, lz);
                flowZ = c.mix(c.flowZ, lx, lz);
            }
            color = mixColor(c.color, lx, lz);
            light = mixLight(c.light, lx, lz);
            double wx = x0 + lx, wz = z0 + lz;
            float dist = (float) Math.max(Math.abs(wx - eye.x), Math.abs(wz - eye.z));
            float edge = 1 - Math.max(0, Math.min(1, (dist - fadeStart) / (fadeEnd - fadeStart)));
            Waves.at(moment, wx, wz, bank, depth, energy * edge, river, sx, sz, POINT);
            water.ripples.corner((int) Math.round(wx * Ripples.FINE), (int) Math.round(wz * Ripples.FINE), tick, RIPPLE);
            float up = POINT.up + RIPPLE[0];
            // next to a bank the water may not rise above the block beside it
            if (bank < 1.5f) up = Math.min(up, 0.1f + Math.max(0, bank - 0.8f) * 0.6f);
            // and it can never drop below the ground
            up = Math.max(up, -Math.max(0.3f, depth * 0.8f - 0.1f));
            PX[i] = (float) (wx - eye.x) + POINT.east;
            PY[i] = up;
            PZ[i] = (float) (wz - eye.z) + POINT.south;
            float slopeX = POINT.slopeX + RIPPLE[1], slopeZ = POINT.slopeZ + RIPPLE[2];
            float len = (float) Math.sqrt(slopeX * slopeX + 1 + slopeZ * slopeZ);
            NX[i] = -slopeX / len;
            NY[i] = 1 / len;
            NZ[i] = -slopeZ / len;
            float rough = Math.max(0, moment.sea * energy - 1.15f) * 0.75f;
            float shore = Math.max(0, 1 - bank / 2.2f) * (0.42f + 0.55f * POINT.shore);
            FOAM[i] = Math.min(1, (shore + smooth(POINT.crest, 0.45f, 1f) * rough) * edge + RIPPLE[3]);
            SURGE[i] = POINT.shore;
            DEEP[i] = Math.min(1, depth / 12f);
            int crest = (int) (255 * Math.max(0, Math.min(1, 0.35f + up * 0.9f)));
            TINT[i] = crest << 24 | color;
            LIGHT[i] = light;
            FLOW[i] = (short) (flowX * 8000) & 0xFFFF | (short) (flowZ * 8000) << 16;
        }
        if (fine) closeGaps(c, n, w, mx, mz);

        int quads = 0;
        double nearX = eye.x - x0, nearZ = eye.z - z0;
        for (int r = 0; r < n; r++) {
            int cz = farFirst(r, n, nearZ * cells);
            for (int q = 0; q < n; q++) {
                int cx = farFirst(q, n, nearX * cells);
                int top = c.top[(cz / cells) << 4 | cx / cells];
                if (top == WaterField.NONE) continue;
                float y = (float) (top + WaterField.STILL - eye.y);
                int a = cz * w + cx;
                corner(b, a, y);
                corner(b, a + w, y);
                corner(b, a + w + 1, y);
                corner(b, a + 1, y);
                quads++;
            }
        }
        return quads + beach(b, c, eye, cells, w);
    }

    /** Where a fine chunk touches a coarse one, the extra corners go exactly onto the coarse edge. */
    private static void closeGaps(WaterChunk c, int n, int w, int mx, int mz) {
        if (!fine(c.x - 1, c.z, mx, mz)) for (int i = 1; i < n; i += 2) between(i * w, w);
        if (!fine(c.x + 1, c.z, mx, mz)) for (int i = 1; i < n; i += 2) between(i * w + n, w);
        if (!fine(c.x, c.z - 1, mx, mz)) for (int i = 1; i < n; i += 2) between(i, 1);
        if (!fine(c.x, c.z + 1, mx, mz)) for (int i = 1; i < n; i += 2) between(n * w + i, 1);
    }

    private static void between(int i, int by) {
        PX[i] = (PX[i - by] + PX[i + by]) / 2;
        PY[i] = (PY[i - by] + PY[i + by]) / 2;
        PZ[i] = (PZ[i - by] + PZ[i + by]) / 2;
    }

    /** Counts 0 to n - 1 so that the cells closest to the camera come last. */
    static int farFirst(int i, int n, double camera) {
        int m = Math.max(0, Math.min(n, (int) Math.floor(camera)));
        return i < m ? i : n - 1 - (i - m);
    }

    private static void corner(BufferBuilder b, int i, float y) {
        b.vertex(PX[i], PY[i] + y, PZ[i], TINT[i], FOAM[i], DEEP[i], FLOW[i], LIGHT[i], NX[i], NY[i], NZ[i]);
    }

    /** Thin foam that runs up the first dry block when a shore wave arrives. */
    private static int beach(BufferBuilder b, WaterChunk c, Vec3d eye, int cells, int w) {
        int quads = 0;
        for (int i = 0; i < c.beach.length; i += 3) {
            int x = c.beach[i], z = c.beach[i + 1];
            float y = (float) (c.beach[i + 2] + 1.012 - eye.y);
            float most = 0;
            for (int k = 0; k < 4; k++) most = Math.max(most, SURGE[(z + (k >> 1)) * cells * w + (x + (k & 1)) * cells]);
            if (most < 0.05f) continue;
            for (int k = 0; k < 4; k++) {
                int px = x + (k >> 1), pz = z + (k == 1 || k == 2 ? 1 : 0), v = pz * cells * w + px * cells;
                boolean wet = c.bank[pz * 17 + px] > 0.01f;
                float foam = wet ? SURGE[v] * 0.9f : Math.max(0, most - 0.55f) * 0.9f;
                b.vertex((float) ((c.x << 4) + px - eye.x), y, (float) ((c.z << 4) + pz - eye.z), TINT[v] == 0 ? 0xFFFFFFFF : TINT[v], foam, -1f, 0, LIGHT[v], 0, 1, 0);
            }
            quads++;
        }
        return quads;
    }

    private static float smooth(float v, float from, float to) {
        float t = Math.max(0, Math.min(1, (v - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    private static int mixColor(int[] a, float px, float pz) {
        int ix = Math.min(15, (int) px), iz = Math.min(15, (int) pz), i = iz * 17 + ix;
        float fx = px - ix, fz = pz - iz;
        if (a[i] == a[i + 1] && a[i] == a[i + 17] && a[i] == a[i + 18]) return a[i];
        int out = 0;
        float total = 0, r = 0, g = 0, bl = 0;
        for (int k = 0; k < 4; k++) {
            int c = a[i + (k & 1) + (k >> 1) * 17];
            if (c == 0) continue;
            float f = ((k & 1) == 0 ? 1 - fx : fx) * ((k >> 1) == 0 ? 1 - fz : fz);
            total += f;
            r += f * (c >> 16 & 255);
            g += f * (c >> 8 & 255);
            bl += f * (c & 255);
        }
        if (total > 0) out = (int) (r / total) << 16 | (int) (g / total) << 8 | (int) (bl / total);
        return out;
    }

    private static int mixLight(int[] a, float px, float pz) {
        int ix = Math.min(15, (int) px), iz = Math.min(15, (int) pz), i = iz * 17 + ix;
        if (a[i] == a[i + 1] && a[i] == a[i + 17] && a[i] == a[i + 18]) return a[i];
        float fx = px - ix, fz = pz - iz, block = 0, sky = 0;
        for (int k = 0; k < 4; k++) {
            int l = a[i + (k & 1) + (k >> 1) * 17];
            float f = ((k & 1) == 0 ? 1 - fx : fx) * ((k >> 1) == 0 ? 1 - fz : fz);
            block += f * (l & 0xFFFF);
            sky += f * (l >>> 16);
        }
        return (int) block | (int) sky << 16;
    }

    // ------------------------------------------------------------------ drops and mist

    private static void drops(BufferBuilder b, MinecraftClient client, ClientWater water, Vec3d eye) {
        Splashes s = water.splashes;
        Vector3f right = new Vector3f(), up = new Vector3f(), along = new Vector3f(), side = new Vector3f(), view = new Vector3f();
        client.gameRenderer.getCamera().getRotation().transform(right.set(1, 0, 0));
        client.gameRenderer.getCamera().getRotation().transform(up.set(0, 1, 0));
        BlockPos.Mutable p = new BlockPos.Mutable();
        long lastPlace = Long.MIN_VALUE;
        int light = 0xF00000;
        for (int i = 0; i < s.count; i++) {
            double wx = s.baseX + (double) s.x[i] - s.vx[i] * (1 - tick), wz = s.baseZ + (double) s.z[i] - s.vz[i] * (1 - tick);
            double wy = s.y[i] - s.vy[i] * (1 - tick);
            p.set(MathHelper.floor(wx), MathHelper.floor(wy + 0.3), MathHelper.floor(wz));
            if (p.asLong() != lastPlace) {
                lastPlace = p.asLong();
                light = net.minecraft.client.render.WorldRenderer.getLightmapCoordinates(client.world, p);
            }
            float x = (float) (wx - eye.x), y = (float) (wy - eye.y), z = (float) (wz - eye.z), big = s.size[i];
            int color;
            if (s.lifeStart[i] > 0) {
                float age = 1 - (s.life[i] - tick) / s.lifeStart[i];
                big *= 0.6f + age;
                color = (int) (110 * Math.max(0, 1 - age)) << 24 | 0xF2F8FF;
                along.set(up).mul(big);
                side.set(right).mul(big);
                quad(b, x, y, z, along, side, color, light, 1);
            } else {
                // fast drops stretch along their path
                along.set(s.vx[i], s.vy[i], s.vz[i]);
                float speed = along.length();
                view.set(x, y, z);
                along.cross(view, side);
                if (speed < 0.01f || side.lengthSquared() < 1e-8f) {
                    along.set(up).mul(big);
                    side.set(right).mul(big);
                } else {
                    along.mul(big * (1 + Math.min(2.5f, speed * 4)) / speed);
                    side.normalize(big);
                }
                quad(b, x, y, z, along, side, 0xD8E4F2FF, light, 0);
            }
        }
    }

    private static void quad(BufferBuilder b, float x, float y, float z, Vector3f a, Vector3f s, int color, int light, int mist) {
        b.vertex(x - a.x - s.x, y - a.y - s.y, z - a.z - s.z, color, -1, -1, mist, light, 0, 1, 0);
        b.vertex(x - a.x + s.x, y - a.y + s.y, z - a.z + s.z, color, 1, -1, mist, light, 0, 1, 0);
        b.vertex(x + a.x + s.x, y + a.y + s.y, z + a.z + s.z, color, 1, 1, mist, light, 0, 1, 0);
        b.vertex(x + a.x - s.x, y + a.y - s.y, z + a.z - s.z, color, -1, 1, mist, light, 0, 1, 0);
    }

    // ------------------------------------------------------------------ handing it to the graphics card

    private record Uniforms(Vector4f sky, Vector3f sun, Matrix4f extra) {
    }

    /**
     * The shader gets what it needs through the game's own per-draw values: sky colour in ColorModulator, direction to
     * the sun or moon in ModelOffset, and the rest in the columns of TextureMat.
     */
    private static Uniforms uniforms(WorldRenderContext context, MinecraftClient client) {
        int sky = context.worldState().skyRenderState.skyColor;
        double day = MathHelper.fractionalPart(client.world.getTimeOfDay() / 24000.0 - 0.25);
        double angle = (day * 2 + (0.5 - Math.cos(day * Math.PI) / 2)) / 3 * Math.PI * 2;
        Vector3f sun = new Vector3f((float) -Math.sin(angle), (float) Math.cos(angle), 0.12f).normalize();
        boolean night = sun.y < -0.04f;
        if (night) sun.set(-sun.x, -sun.y, sun.z);
        float low = 1 - Math.min(1, Math.max(0, sun.y) * 2.2f), clear = 1 - client.world.getRainGradient(tick) * 0.95f;
        float strength = (night ? 0.35f : 1.5f) * clear * Math.min(1, Math.max(0, sun.y + 0.06f) * 6);
        Vector4f shine = night ? new Vector4f(0.75f, 0.85f, 1f, strength) : new Vector4f(1f, 0.95f - 0.35f * low, 0.85f - 0.55f * low, strength);
        SpriteAtlasTexture atlas = (SpriteAtlasTexture) client.getTextureManager().getTexture(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
        Sprite s = atlas.getSprite(Identifier.ofVanilla("block/water_still"));
        float end = Config.get().radius * 16 - 3;
        Matrix4f extra = new Matrix4f();
        extra.setColumn(0, new Vector4f(s.getMinU(), s.getMinV(), s.getMaxU(), s.getMaxV()));
        extra.setColumn(1, new Vector4f(end - 22, end, 0, 0));
        extra.setColumn(2, shine);
        extra.setColumn(3, new Vector4f(client.world.getRainGradient(tick), 0, 0, 1));
        return new Uniforms(new Vector4f((sky >> 16 & 255) / 255f, (sky >> 8 & 255) / 255f, (sky & 255) / 255f, 1), sun, extra);
    }

    private static void finish(MinecraftClient client, Mesh mesh, RenderPipeline pipeline, BufferBuilder b, Uniforms u) {
        try (BuiltBuffer built = b.endNullable()) {
            if (built == null) return;
            int bytes = built.getBuffer().remaining();
            if (mesh.gpu == null || mesh.gpu.size() < bytes) {
                if (mesh.gpu != null) mesh.gpu.close();
                mesh.gpu = new MappableRingBuffer(() -> "True Water " + mesh.name, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE, Math.max(1 << 16, bytes + bytes / 2));
            }
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            GpuBuffer vertices = mesh.gpu.getBlocking();
            try (GpuBuffer.MappedView view = encoder.mapBuffer(vertices.slice(0, bytes), false, true)) {
                MemoryUtil.memCopy(built.getBuffer(), view.data());
            }
            int count = built.getDrawParameters().indexCount();
            RenderSystem.ShapeIndexBuffer shape = RenderSystem.getSequentialBuffer(VertexFormat.DrawMode.QUADS);
            GpuBuffer indices = shape.getIndexBuffer(count);
            GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().write(RenderSystem.getModelViewMatrix(), u.sky, u.sun, u.extra);
            Framebuffer target = client.getFramebuffer();
            try (RenderPass pass = encoder.createRenderPass(() -> "True Water " + mesh.name, target.getColorAttachmentView(), OptionalInt.empty(), target.getDepthAttachmentView(), OptionalDouble.empty())) {
                pass.setPipeline(pipeline);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", transforms);
                if (pipeline == WATER) pass.bindTexture("Sampler0", client.getTextureManager().getTexture(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE).getGlTextureView(), RenderSystem.getSamplerCache().get(FilterMode.NEAREST, true));
                pass.bindTexture("Sampler2", client.gameRenderer.getLightmapTextureManager().getGlTextureView(), RenderSystem.getSamplerCache().get(FilterMode.LINEAR));
                pass.setVertexBuffer(0, vertices);
                pass.setIndexBuffer(indices, shape.getIndexType());
                pass.drawIndexed(0, 0, count, 1);
            }
            mesh.gpu.rotate();
        }
    }
}
