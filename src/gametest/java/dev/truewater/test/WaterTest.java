package dev.truewater.test;

import dev.truewater.Config;
import dev.truewater.client.ClientWater;
import dev.truewater.client.TrueWaterClient;
import dev.truewater.client.WaterRenderer;
import dev.truewater.water.WaterField;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.registry.tag.TagKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Runs on GitHub in the real game: takes pictures of the water and checks that things really float on it. */
public class WaterTest implements FabricClientGameTest {
    private static final List<String> RESULTS = new ArrayList<>();
    private static final String KIND = FabricLoader.getInstance().isModLoaded("sodium") ? "sodium" : "vanilla";

    private interface Step {
        void run() throws Throwable;
    }

    private static void log(String s) {
        System.out.println("WATERTEST " + s);
    }

    private static void check(String name, boolean ok, String details) {
        String line = (ok ? "CHECK PASS " : "CHECK FAIL ") + name + " :: " + details;
        RESULTS.add(line);
        log(line);
    }

    private static void section(String name, Step step) {
        log("---- " + name);
        try {
            step.run();
        } catch (Throwable e) {
            check("section " + name, false, "threw " + e);
            e.printStackTrace(System.out);
        }
    }

    private static void go(ClientGameTestContext ctx, TestSingleplayerContext sp, double x, double y, double z, float yaw, float pitch, boolean fly) {
        sp.getServer().runOnServer(server -> {
            ServerPlayerEntity p = server.getPlayerManager().getPlayerList().get(0);
            p.stopRiding();
            p.teleport((ServerWorld) p.getEntityWorld(), x, y, z, Set.of(), yaw, pitch, false);
            p.getAbilities().allowFlying = true;
            p.getAbilities().flying = fly;
            p.sendAbilitiesUpdate();
        });
    }

    private static String state(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ClientWater.count() + " chunks, " + WaterRenderer.lastQuads + " faces, " + WaterRenderer.lastMicros + " us, fps " + mc.getCurrentFps()
                + ", at " + mc.player.getBlockPos().toShortString());
    }

    private static void settle(ClientGameTestContext ctx) {
        int before = -1, same = 0;
        for (int i = 0; i < 90 && same < 6; i++) {
            ctx.waitTicks(10);
            int now = ctx.computeOnClient(mc -> mc.worldRenderer.isTerrainRenderComplete() ? WaterRenderer.lastQuads : -2);
            same = now == before && now >= 0 ? same + 1 : 0;
            before = now;
        }
    }

    private static void shot(ClientGameTestContext ctx, String name) {
        ctx.takeScreenshot(KIND + "_" + name);
        log("screenshot " + name + " " + state(ctx));
    }

    private static BlockPos find(TestSingleplayerContext sp, TagKey<Biome> tag) {
        return sp.getServer().computeOnServer(server -> {
            var found = server.getOverworld().locateBiome(b -> b.isIn(tag), new BlockPos(0, 63, 0), 6400, 32, 64);
            return found == null ? null : found.getFirst();
        });
    }

    /** Looks for a spot whose distance to land is what we want. */
    private static double[] spot(ClientGameTestContext ctx, float least, float most) {
        return ctx.computeOnClient(mc -> {
            ClientWater w = TrueWaterClient.water();
            WaterField.Surface s = new WaterField.Surface();
            BlockPos c = mc.player.getBlockPos();
            for (int r = 0; r < 70; r++) for (int a = 0; a < 48; a++) {
                double x = c.getX() + 0.5 + Math.cos(a * Math.PI / 24) * r, z = c.getZ() + 0.5 + Math.sin(a * Math.PI / 24) * r;
                if (w.surface(x, 63, z, s) && s.bank >= least && s.bank <= most) return new double[]{x, s.block + 1, z};
            }
            return null;
        });
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.options.getMaxFps().setValue(60);
            mc.options.getViewDistance().setValue(8);
            mc.options.getSimulationDistance().setValue(6);
            Config.get().radius = 5;
        });
        try (TestSingleplayerContext sp = ctx.worldBuilder().adjustSettings(c -> c.setSeed("8675309")).setUseConsistentSettings(false).create()) {
            for (String c : new String[]{"gamemode creative @a", "time set 2500", "gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false", "weather clear"}) sp.getServer().runCommand(c);
            ctx.runOnClient(mc -> mc.options.hudHidden = true);
            section("ocean", () -> ocean(ctx, sp));
            section("coast", () -> place(ctx, sp, BiomeTags.IS_BEACH, "coast", 1f, 3f));
            section("river", () -> place(ctx, sp, BiomeTags.IS_RIVER, "river", 2f, 4f));
            section("small water", () -> small(ctx, sp));
            log("==== SUMMARY " + KIND);
            for (String s : RESULTS) log(s);
        }
    }

    private void ocean(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        BlockPos o = find(sp, BiomeTags.IS_DEEP_OCEAN);
        go(ctx, sp, o.getX() + 0.5, 70, o.getZ() + 0.5, 0, 12, true);
        ctx.waitTicks(100);
        settle(ctx);
        check("ocean has moving water", ctx.computeOnClient(mc -> ClientWater.count()) > 60, state(ctx));
        double[] at = spot(ctx, 9f, 11f);
        check("open water found", at != null, "");
        double x = at[0], z = at[2];
        go(ctx, sp, x, 66, z, -70, 10, true);
        ctx.waitTicks(40);
        settle(ctx);
        shot(ctx, "01_ocean_calm");
        ctx.waitTicks(25);
        shot(ctx, "02_ocean_calm_later");
        go(ctx, sp, x, 100, z, 45, 40, true);
        ctx.waitTicks(40);
        settle(ctx);
        shot(ctx, "03_ocean_from_above");
        go(ctx, sp, x, 74, z, -90, 18, true);
        sp.getServer().runCommand("time set 12300");
        ctx.waitTicks(40);
        go(ctx, sp, x, 66, z, 90, 4, true);
        ctx.waitTicks(20);
        shot(ctx, "04_sunset");
        sp.getServer().runCommand("time set 6000");

        section("floating", () -> {
            go(ctx, sp, x, 70, z, 0, 40, true);
            sp.getServer().runCommand("summon oak_boat " + x + " 64 " + (z + 5));
            sp.getServer().runCommand("summon item " + (x + 2) + " 64 " + (z + 3) + " {Item:{id:\"minecraft:apple\",count:1}}");
            ctx.waitTicks(80);
            double[] worst = new double[4];
            worst[2] = 1e9;
            worst[3] = -1e9;
            for (int i = 0; i < 120; i++) {
                ctx.waitTicks(1);
                double[] now = ctx.computeOnClient(mc -> {
                    double boat = 99, item = 99, y = 0;
                    WaterField.Surface s = new WaterField.Surface();
                    for (Entity e : mc.world.getEntities()) {
                        if (!(e instanceof AbstractBoatEntity || e instanceof ItemEntity) || !TrueWaterClient.water().surface(e.getX(), e.getY(), e.getZ(), s)) continue;
                        if (e instanceof ItemEntity) item = e.getY() - s.y;
                        else {
                            boat = e.getY() - s.y;
                            y = e.getY();
                        }
                    }
                    return new double[]{boat, item, y};
                });
                if (i == 0) log("boat " + now[0] + " item " + now[1]);
                worst[0] = Math.max(worst[0], Math.abs(now[0]));
                worst[1] = Math.max(worst[1], Math.abs(now[1]));
                worst[2] = Math.min(worst[2], now[2]);
                worst[3] = Math.max(worst[3], now[2]);
            }
            check("boat stays on the wave", worst[0] < 0.75, "at most " + worst[0] + " off");
            check("item stays on the wave", worst[1] < 0.75, "at most " + worst[1] + " off");
            check("boat goes up and down", worst[3] - worst[2] > 0.15, worst[2] + " to " + worst[3]);
            shot(ctx, "05_boat");
        });
        float[] small = new float[1], big = new float[1];
        section("splash from 3 blocks", () -> small[0] = fall(ctx, sp, x, z, 3, "06_jump"));
        section("splash from 45 blocks", () -> big[0] = fall(ctx, sp, x, z, 45, "07_fall"));
        check("a higher fall makes a bigger splash", small[0] > 0.1 && big[0] > small[0] * 2, small[0] + " and " + big[0]);
        section("under water", () -> {
            go(ctx, sp, x, 58, z, 0, -35, true);
            ctx.waitTicks(40);
            shot(ctx, "08_under_water");
        });
        section("storm", () -> {
            go(ctx, sp, x, 68, z, 30, 8, true);
            sp.getServer().runCommand("weather thunder");
            ctx.waitTicks(240);
            settle(ctx);
            shot(ctx, "09_storm");
            ctx.waitTicks(30);
            shot(ctx, "10_storm_later");
            sp.getServer().runCommand("weather clear");
            ctx.waitTicks(200);
        });
        section("off and on", () -> {
            go(ctx, sp, x, 74, z, 30, 15, true);
            ctx.runOnClient(mc -> Config.get().enabled = false);
            ctx.waitTicks(100);
            shot(ctx, "11_vanilla_for_comparison");
            check("off gives the water back", ctx.computeOnClient(mc -> ClientWater.count()) == 0, state(ctx));
            ctx.runOnClient(mc -> Config.get().enabled = true);
            ctx.waitTicks(100);
            settle(ctx);
            check("on again", ctx.computeOnClient(mc -> ClientWater.count()) > 60, state(ctx));
        });
    }

    private float fall(ClientGameTestContext ctx, TestSingleplayerContext sp, double x, double z, int height, String name) {
        // the picture is taken by an onlooker's camera: third person from behind
        ctx.runOnClient(mc -> {
            TrueWaterClient.water().splashes.lastSplash = 0;
            mc.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
        });
        go(ctx, sp, x, 63 + height, z, 0, 25, false);
        float got = 0;
        for (int i = 0; i < 150 && got == 0; i++) {
            ctx.waitTicks(1);
            got = ctx.computeOnClient(mc -> TrueWaterClient.water().splashes.lastSplash);
        }
        log("splash " + got);
        ctx.waitTicks(4);
        shot(ctx, name + "_a");
        ctx.waitTicks(8);
        shot(ctx, name + "_b");
        go(ctx, sp, x, 72, z - 9, 0, 38, true);
        ctx.waitTicks(8);
        ctx.runOnClient(mc -> mc.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON));
        ctx.waitTicks(4);
        shot(ctx, name + "_rings");
        return got;
    }

    private void place(ClientGameTestContext ctx, TestSingleplayerContext sp, TagKey<Biome> tag, String name, float least, float most) {
        BlockPos b = find(sp, tag);
        go(ctx, sp, b.getX() + 0.5, 90, b.getZ() + 0.5, 0, 30, true);
        ctx.waitTicks(100);
        settle(ctx);
        double[] at = spot(ctx, least, most);
        check(name + " has moving water", at != null, state(ctx));
        if (at == null) return;
        go(ctx, sp, at[0], at[1] + 9, at[2], 0, 40, true);
        ctx.waitTicks(60);
        settle(ctx);
        shot(ctx, name + "_1");
        go(ctx, sp, at[0], at[1] + 1.5, at[2], 90, 15, true);
        ctx.waitTicks(20);
        shot(ctx, name + "_2");
        go(ctx, sp, at[0], at[1] + 5, at[2], 180, 25, true);
        ctx.waitTicks(20);
        shot(ctx, name + "_3");
    }

    private void small(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        go(ctx, sp, 0.5, 205, -3.5, 0, 35, true);
        ctx.waitTicks(60);
        for (String c : new String[]{"fill -12 196 -2 16 200 20 stone", "fill -10 200 2 -9 200 3 water", "fill -4 197 1 12 200 17 water", "setblock 2 201 -1 stone"}) sp.getServer().runCommand(c);
        ctx.waitTicks(80);
        settle(ctx);
        String r = ctx.computeOnClient(mc -> {
            WaterField.Surface s = new WaterField.Surface();
            return TrueWaterClient.water().surface(-9.5, 200, 2.5, s) + " " + TrueWaterClient.water().surface(4.5, 200, 9.5, s);
        });
        check("a 2x2 spring stays vanilla, a pond moves", r.equals("false true"), r);
        ctx.runOnClient(mc -> TrueWaterClient.water().splashes.splash(4.5, 201, 9.5, 0.8f));
        ctx.waitTicks(9);
        shot(ctx, "pond_ripples_1");
        ctx.waitTicks(25);
        shot(ctx, "pond_ripples_2_bounced");
    }
}
