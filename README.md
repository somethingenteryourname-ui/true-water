# True Water

A Fabric mod for Minecraft 1.21.11. Every natural body of water (oceans, lakes, rivers, ponds, swamps, cave lakes) gets a surface that really moves.

## What it does

- **Waves.** Oceans roll with six layers of waves, and long waves travel faster than short ones, like in real life. Lakes are gentler, ponds only ripple, and rivers have a current. Rain makes the waves bigger and thunderstorms make them much bigger.
- **Shores.** Waves shrink in shallow water, turn towards the shore, and wash foam up the beach.
- **Ripples.** A water simulation runs around you. Rings spread, slow down in shallow water, cross each other and bounce off the banks.
- **Splashes.** The size depends on how big the thing is and how fast it hits. An item makes a plop, a jump makes a splash, and a fall from a tower throws up a crown of drops, then a column of water, then big rings. Mobs, boats, arrows, items and TNT all count.
- **Wakes.** Swimming and boating leaves a V-shaped wake and foam.
- **Floating.** Boats ride the waves and lean with them. Items, mobs and swimmers bob up and down and drift with river currents.
- **Look.** Sky reflection, sun glint, foam, clearer shallow water, and light through the tops of the waves. It keeps the biome's water colour.

Small water that players make (farms, wells, 2x2 springs) stays normal. So do waterfalls and flowing water.

## Install

1. Get the jar from **Releases** (or the newest run under **Actions**).
2. Put it in your `mods` folder next to **Fabric API**. Sodium 0.8 or newer works too.

It works on servers that don't have the mod, but only the look changes there. Put it on the server as well to make boats and items float on the waves.

While an Iris shader pack is on, the pack draws the water and this mod pauses.

## Commands

| Command | What it does |
|---|---|
| `/truewater` | Shows the settings and how long the water takes to draw |
| `/truewater on` / `off` | Switches between moving and normal water |
| `/truewater waves 0-3` | Wave size, 1 is normal |
| `/truewater splashes 0-3` | Splash size, 1 is normal |
| `/truewater distance 2-12` | How many chunks around you have moving water, 5 is normal. Lower is faster |
| `/truewater physics on` / `off` | Whether waves move boats, items, mobs and players |
| `/truewater splash 0.05-4` | Makes a splash where you look |

The settings are saved in `config/truewater.json`. `minimumBlocks` in there sets how big water has to be before it moves.
