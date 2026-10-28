# VoxyMap Addon for Bobby — changelog

English release notes as published on CurseForge, newest first. The original Russian notes are in [CHANGELOG.ru.md](CHANGELOG.ru.md).

## 1.0.2 — 2026-10-25

**New: map mode and map-art markup**

- New **Maps** settings tab (with the vanilla filled-map icon): map grid, grid scale, grid colour, highlight shimmer, mark holograms and "Remove all markups".

- **Map mode** (2D map with the **Maps** grid on):

- the right-click menu starts with a gold **Mark this map** tile — it places 4 corner marks on the vanilla map cell under the cursor (or on the whole selection if you click inside it). Already marked → **Remove markup**. Works over unloaded areas too;

- right-drag selection snaps to map cells instead of chunks and shows "Maps: 2 × 2 (4)" with the block bounds and a **Mark** button;

- selected maps are highlighted in gold with a faint pastel shimmer (can be turned off); the frame stays inside the zone.

- Corner marks show up in the world as a translucent gold hologram of the block they stand on, like schematic blocks in Litematica (carpet → thin plate), with no beam or label. On the map and minimap they are regular waypoints.

- **Objects** list shows a markup as one row with a map icon ("Map 1", "Maps 2 (2×2)"), removable as a whole; new **Maps** filter.

- fix — map and chunk grids on the 2D map now sit exactly on block edges: drawn in screen pixels with the same origin as the map. Zoomed out the line is 1 screen pixel and no longer covers the edge rows of neighbouring maps.

## 1.0.1 — 2026-10-25

**New: map grid for map art**

- **Maps** button with a filled-map icon next to **Chunks** on the 2D map (right column). It draws dashed lines exactly where vanilla maps begin and end: a map made in-game snaps to a 128-block cell with edges at …, -64, 64, 192, 320 …

- Dashes stay in place when you pan and start at map corners; the line gets thicker up close.

- **Map grid scale** setting: 1:1 (128 blocks), 1:2 (256), 1:4 (512), 1:8 (1024), 1:16 (2048), the same cells as the cartography-table zoom levels.

- **Map grid colour** setting: red by default; type #RRGGBB or #AARRGGBB (with transparency).

- fix — the chunk grid was not drawn on the 2D map.

## 1.0.0 — 2026-10-25

Same code as 1.0.0; only the mod description shown in Mod Menu is shorter.
