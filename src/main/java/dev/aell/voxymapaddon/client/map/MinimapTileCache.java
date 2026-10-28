package dev.aell.voxymapaddon.client.map;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.MapColor.Brightness;

/**
 * Плитки миникарты (16×16 колонок на чанк). Считаются в своём фоновом потоке: в кадре только находятся чанки
 * 3×3 вокруг плитки и забираются готовые результаты ({@link #drain}). Пока плитка считается, на карте остаётся
 * прежняя картинка.
 */
final class MinimapTileCache {
   static final int TILE_SIZE = 16;
   static final int Y_TOLERANCE_BLOCKS = 8;
   static final int ROOF_CLEARANCE_BLOCKS = 3;
   static final int CAVE_SOLID_SKIP_BLOCKS = 8;
   /** request: поставлена в очередь. */
   static final int QUEUED = 0;
   /** request: очередь полна — повторить позже. */
   static final int BUSY = 1;
   /** request: чанка нет. */
   static final int UNLOADED = 2;
   /** request: эта плитка уже считается. */
   static final int PENDING = 3;
   /** Сколько плиток может ждать расчёта сразу: очередь не копит работу для мест, откуда игрок уже ушёл. */
   private static final int MAX_PENDING = 96;
   private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
      Thread thread = new Thread(r, "VoxyMap minimap tiles");
      thread.setDaemon(true);
      thread.setPriority(Thread.NORM_PRIORITY - 1);
      return thread;
   });
   private final Map<Long, MinimapTileCache.Tile> tiles = new ConcurrentHashMap<>();
   private Level currentLevel;

   /** Полный сброс при выходе из мира: плитки, очередь и ссылка на уровень. */
   void forget() {
      this.clear();
      this.currentLevel = null;
   }

   /** Только для фонового потока. */
   private final TerrainTone writer = new TerrainTone();
   private ShadeEnv environment;
   /** Плитки в работе (только основной поток). */
   private final LongOpenHashSet pending = new LongOpenHashSet();
   /** Чанк поменялся, пока его плитка считалась: результат придёт уже устаревшим. */
   private final LongOpenHashSet changedWhilePending = new LongOpenHashSet();
   private final Queue<MinimapTileCache.Done> done = new ConcurrentLinkedQueue<>();
   /** Растёт при сбросе кэша: результаты старых расчётов отбрасываются. */
   private int generation;
   /** Окно карты сейчас: фоновый поток пропускает плитки, которые из него ушли. */
   private volatile long focus = key(0, 0);
   private volatile int focusRadius = Integer.MAX_VALUE;

   /** Окружение расчёта (число уровней освещения, пещерная высота): при смене кэш плиток сбрасывается. */
   void setEnvironment(ShadeEnv env) {
      ShadeEnv old = this.environment;
      if (old != null && (old.levels() != env.levels() || old.lighting() != env.lighting() || old.singleLevelBrightness() != env.singleLevelBrightness())) {
         this.clear();
      }

      this.environment = env;
   }

   /** Другой мир — кэш с нуля. */
   void bindLevel(Level level) {
      if (level != this.currentLevel) {
         this.clear();
         this.currentLevel = level;
      }
   }

   void focus(int centerChunkX, int centerChunkZ, int radiusChunks) {
      this.focus = key(centerChunkX, centerChunkZ);
      this.focusRadius = radiusChunks;
   }

   /**
    * Поставить расчёт плитки в очередь (основной поток): чанк и его соседи 3×3 находятся сейчас, сам расчёт идёт
    * в фоне. Готовое забирается {@link #drain}.
    */
   int request(Level level, int chunkX, int chunkZ, MinimapTileCache.ScanMode mode, int playerY) {
      long key = key(chunkX, chunkZ);
      if (this.pending.contains(key)) {
         return PENDING;
      }

      if (this.pending.size() >= MAX_PENDING) {
         return BUSY;
      }

      ChunkAccess chunk = level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
      if (chunk == null) {
         return UNLOADED;
      }

      ChunkAccess[] around = new ChunkAccess[9];
      for (int dz = -1; dz <= 1; dz++) {
         for (int dx = -1; dx <= 1; dx++) {
            around[(dz + 1) * 3 + dx + 1] = dx == 0 && dz == 0 ? chunk : level.getChunk(chunkX + dx, chunkZ + dz, ChunkStatus.FULL, false);
         }
      }

      // настройки снимаются здесь: фоновый поток их не читает
      boolean xaero = VoxyMapSettings.minimapColors() == VoxyMapSettings.MinimapColors.TEXTURES && level instanceof ClientLevel && this.environment != null;
      Set<MapOverlay> overlays = VoxyMapSettings.mapOverlays();
      Long slimeSeed = overlays.contains(MapOverlay.SLIME_CHUNKS) ? MinimapOverlays.slimeSeed(level) : null;
      ShadeEnv template = this.environment;
      int gen = this.generation;
      this.pending.add(key);
      WORKER.execute(() -> {
         int[][] colors = null;
         if (this.wanted(chunkX, chunkZ)) {
            try {
               colors = this.compute(level, around, chunkX, chunkZ, mode, playerY, xaero, template, overlays, slimeSeed);
            } catch (RuntimeException e) {
               // чанк меняли, пока он читался: плитка пересчитается при следующем запросе
               VoxyMapClient.LOGGER.debug("[VoxyMap] minimap tile {} {} failed", chunkX, chunkZ, e);
            }
         }

         this.done.add(new MinimapTileCache.Done(key, gen, colors, mode, playerY));
      });
      return QUEUED;
   }

   private boolean wanted(int chunkX, int chunkZ) {
      long f = this.focus;
      int r = this.focusRadius;
      return Math.abs(chunkX - keyX(f)) <= r && Math.abs(chunkZ - keyZ(f)) <= r;
   }

   /** Забрать готовые плитки (основной поток); arrived получает ключ каждой новой плитки. */
   void drain(LongConsumer arrived) {
      MinimapTileCache.Done d;
      while ((d = this.done.poll()) != null) {
         this.pending.remove(d.key());
         if (d.generation() != this.generation || d.colors() == null) {
            this.changedWhilePending.remove(d.key());
            continue;
         }

         this.tiles.put(d.key(), new MinimapTileCache.Tile(d.colors(), d.mode(), d.playerY(), this.changedWhilePending.remove(d.key())));
         arrived.accept(d.key());
      }
   }

   void retainWithin(int centerChunkX, int centerChunkZ, int radiusChunks) {
      this.tiles.keySet().removeIf(key -> Math.abs(keyX(key) - centerChunkX) > radiusChunks || Math.abs(keyZ(key) - centerChunkZ) > radiusChunks);
   }

   /** Блоки в чанке поменялись: плитка устарела, но её картинка видна до пересчёта. */
   void invalidate(int chunkX, int chunkZ) {
      if (this.pending.contains(key(chunkX, chunkZ))) {
         this.changedWhilePending.add(key(chunkX, chunkZ));
      }

      this.tiles.computeIfPresent(key(chunkX, chunkZ), (k, t) -> new MinimapTileCache.Tile(t.colors(), t.mode(), t.playerY(), true));
   }

   int size() {
      return this.tiles.size();
   }

   void clear() {
      this.tiles.clear();
      this.pending.clear();
      this.changedWhilePending.clear();
      this.generation++;
   }

   boolean isFreshFor(int chunkX, int chunkZ, MinimapTileCache.ScanMode mode, int playerY) {
      MinimapTileCache.Tile cached = this.tiles.get(key(chunkX, chunkZ));
      return cached != null && !cached.stale() && isFresh(cached.mode(), cached.playerY(), mode, playerY);
   }

   int[][] cached(int chunkX, int chunkZ) {
      MinimapTileCache.Tile cached = this.tiles.get(key(chunkX, chunkZ));
      return cached == null ? null : cached.colors();
   }

   static boolean isFresh(MinimapTileCache.ScanMode cachedMode, int cachedPlayerY, MinimapTileCache.ScanMode mode, int playerY) {
      return cachedMode != mode ? false : mode == MinimapTileCache.ScanMode.SURFACE || cachedPlayerY == playerY;
   }

   static MinimapTileCache.ScanMode scanMode(boolean dimensionHasCeiling, int playerY, int solidRoofTopY) {
      if (dimensionHasCeiling) {
         return MinimapTileCache.ScanMode.CAVE;
      } else {
         return playerY + 3 < solidRoofTopY ? MinimapTileCache.ScanMode.CAVE : MinimapTileCache.ScanMode.SURFACE;
      }
   }

   static long key(int chunkX, int chunkZ) {
      return (long)chunkX << 32 | chunkZ & 4294967295L;
   }

   static int keyX(long key) {
      return (int)(key >> 32);
   }

   static int keyZ(long key) {
      return (int)key;
   }

   /** Цвета плитки для всех уровней освещения (фоновый поток); в текстурном режиме — все уровни, в классическом — один. */
   private int[][] compute(
      Level level, ChunkAccess[] around, int chunkX, int chunkZ, MinimapTileCache.ScanMode mode, int playerY, boolean xaero, ShadeEnv template,
      Set<MapOverlay> overlays, Long slimeSeed
   ) {
      ChunkAccess chunk = around[4];
      if (!xaero) {
         return new int[][]{computeTile(level, chunk, around[1], around[3], chunkX, chunkZ, mode, playerY, overlays, slimeSeed)};
      }

      ClientLevel client = (ClientLevel)level;
      ShadeEnv env = new ShadeEnv(
         client,
         mode != MinimapTileCache.ScanMode.SURFACE ? playerY : TerrainTone.NO_CAVE,
         template.levels(),
         template.lighting(),
         template.singleLevelBrightness(),
         template.shadowR(),
         template.shadowG(),
         template.shadowB()
      );
      if (mode == MinimapTileCache.ScanMode.LAYERS) {
         // срез «как в Litematica», как у слоёв большой карты: всё выше среза убрано, вниз — до дна мира
         env = env.sliced(playerY, playerY - level.getMinY() + 1, true, false);
      }

      int[][] colors = this.writer.computeTile(env, around, chunkX, chunkZ);
      if (!overlays.isEmpty()) {
         int[] heights = new int[17 * 17];
         int minY = level.getMinY();
         for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
               heights[(lz + 1) * 17 + lx + 1] = Math.max(minY + 1, chunk.getHeight(Types.WORLD_SURFACE, lx, lz));
            }
         }

         for (int[] levelColors : colors) {
            applyOverlays(level, chunk, chunkX, chunkZ, heights, 17, minY, levelColors, overlays, slimeSeed);
         }
      }

      return colors;
   }

   /** Классическая плитка в основном потоке (плоская карта Spatial GUI). */
   static int[] computeTile(Level level, ChunkAccess chunk, int chunkX, int chunkZ, MinimapTileCache.ScanMode mode, int playerY) {
      Set<MapOverlay> overlays = VoxyMapSettings.mapOverlays();
      return computeTile(
         level, chunk, level.getChunk(chunkX, chunkZ - 1, ChunkStatus.FULL, false), level.getChunk(chunkX - 1, chunkZ, ChunkStatus.FULL, false), chunkX, chunkZ,
         mode, playerY, overlays, overlays.contains(MapOverlay.SLIME_CHUNKS) ? MinimapOverlays.slimeSeed(level) : null
      );
   }

   private static int[] computeTile(
      Level level, ChunkAccess chunk, ChunkAccess north, ChunkAccess west, int chunkX, int chunkZ, MinimapTileCache.ScanMode mode, int playerY,
      Set<MapOverlay> overlays, Long slimeSeed
   ) {
      boolean textured = VoxyMapSettings.minimapColors() == VoxyMapSettings.MinimapColors.TEXTURES;
      int baseX = chunkX << 4;
      int baseZ = chunkZ << 4;
      int minY = level.getMinY();
      int caveStartY = Math.max(playerY, minY + 1);
      int stride = 17;
      int[] heights = new int[stride * stride];
      MutableBlockPos scan = new MutableBlockPos();

      for (int lz = -1; lz < 16; lz++) {
         for (int lx = -1; lx < 16; lx++) {
            if (lz >= 0 || lx >= 0) {
               ChunkAccess source = lz < 0 ? north : (lx < 0 ? west : chunk);
               int index = (lz + 1) * stride + lx + 1;
               if (source == null) {
                  heights[index] = Integer.MIN_VALUE;
               } else {
                  heights[index] = columnHeight(level, source, scan, baseX + lx, baseZ + lz, mode, caveStartY, minY);
               }
            }
         }
      }

      for (int i = 1; i < stride; i++) {
         if (heights[i] == Integer.MIN_VALUE) {
            heights[i] = heights[stride + i];
         }

         if (heights[i * stride] == Integer.MIN_VALUE) {
            heights[i * stride] = heights[i * stride + 1];
         }
      }

      int[] colors = new int[256];
      MutableBlockPos pos = new MutableBlockPos();

      for (int lz = 0; lz < 16; lz++) {
         for (int lxx = 0; lxx < 16; lxx++) {
            int height = heights[(lz + 1) * stride + lxx + 1];
            int northHeight = heights[lz * stride + lxx + 1];
            int westHeight = heights[(lz + 1) * stride + lxx];
            colors[lz * 16 + lxx] = height <= minY
               ? 0
               : (
                  textured
                     ? texturedColor(level, chunk, pos, baseX + lxx, height, baseZ + lz, minY, northHeight, westHeight)
                     : classicColor(level, chunk, pos, baseX + lxx, height, baseZ + lz, northHeight)
               );
         }
      }

      if (!overlays.isEmpty()) {
         applyOverlays(level, chunk, chunkX, chunkZ, heights, stride, minY, colors, overlays, slimeSeed);
      }

      return colors;
   }

   private static void applyOverlays(
      Level level, ChunkAccess chunk, int chunkX, int chunkZ, int[] heights, int stride, int minY, int[] colors, Set<MapOverlay> overlays, Long seed
   ) {
      int baseX = chunkX << 4;
      int baseZ = chunkZ << 4;
      MutableBlockPos pos = new MutableBlockPos();
      if (overlays.contains(MapOverlay.BIOMES)) {
         for (int qz = 0; qz < 4; qz++) {
            for (int qx = 0; qx < 4; qx++) {
               int sampleX = qx * 4 + 2;
               int sampleZ = qz * 4 + 2;
               int height = Math.max(heights[(sampleZ + 1) * stride + sampleX + 1], minY + 1);
               pos.set(baseX + sampleX, height, baseZ + sampleZ);
               int biome = level.getBiome(pos).unwrapKey().map(key -> MinimapOverlays.biomeColor(key.identifier().toString())).orElse(0);
               if (biome != 0) {
                  for (int lz = qz * 4; lz < qz * 4 + 4; lz++) {
                     for (int lx = qx * 4; lx < qx * 4 + 4; lx++) {
                        int index = lz * 16 + lx;
                        if (colors[index] != 0) {
                           colors[index] = MapColorMath.lerp(colors[index], biome, 0.45);
                        }
                     }
                  }
               }
            }
         }
      }

      if (overlays.contains(MapOverlay.SLIME_CHUNKS)) {
         if (seed != null && MinimapOverlays.isSlimeChunk(seed, chunkX, chunkZ)) {
            for (int lz = 0; lz < 16; lz++) {
               for (int lxx = 0; lxx < 16; lxx++) {
                  int index = lz * 16 + lxx;
                  boolean border = lxx == 0 || lz == 0 || lxx == 15 || lz == 15;
                  colors[index] = MapColorMath.lerp(colors[index] == 0 ? -15722464 : colors[index], -11141291, border ? 0.65 : 0.3);
               }
            }
         }
      }

      if (overlays.contains(MapOverlay.SPAWN_LIGHT)) {
         MutableBlockPos above = new MutableBlockPos();

         for (int lz = 0; lz < 16; lz++) {
            for (int lxx = 0; lxx < 16; lxx++) {
               int index = lz * 16 + lxx;
               int height = heights[(lz + 1) * stride + lxx + 1];
               if (colors[index] != 0 && height > minY) {
                  pos.set(baseX + lxx, height - 1, baseZ + lz);
                  above.set(baseX + lxx, height, baseZ + lz);
                  if (mobsCanSpawn(level, chunk, pos, above)) {
                     colors[index] = MapColorMath.lerp(colors[index], -53200, (lxx + lz & 1) == 0 ? 0.7 : 0.3);
                  }
               }
            }
         }
      }
   }

   private static boolean mobsCanSpawn(Level level, ChunkAccess chunk, BlockPos floor, BlockPos above) {
      BlockState aboveState = chunk.getBlockState(above);
      if (aboveState.getFluidState().isEmpty() && aboveState.getCollisionShape(level, above).isEmpty()) {
         return !chunk.getBlockState(floor).isValidSpawn(level, floor, EntityTypes.ZOMBIE) ? false : level.getBrightness(LightLayer.BLOCK, above) == 0;
      } else {
         return false;
      }
   }

   private static int columnHeight(
      Level level, ChunkAccess source, MutableBlockPos scan, int x, int z, MinimapTileCache.ScanMode mode, int caveStartY, int minY
   ) {
      int startY = mode == MinimapTileCache.ScanMode.SURFACE ? Math.max(source.getHeight(Types.WORLD_SURFACE, x, z), minY + 1) : caveStartY;
      MinimapTileCache.AirCheck air = (sx, sy, sz) -> {
         BlockState state = source.getBlockState(scan.set(sx, sy, sz));
         return state.isAir() || state.getMapColor(level, scan) == MapColor.NONE;
      };
      return mode == MinimapTileCache.ScanMode.SURFACE ? surfaceHeight(air, x, z, startY, minY) : caveFloorHeight(air, x, z, startY, minY);
   }

   private static int classicColor(Level level, ChunkAccess chunk, MutableBlockPos pos, int x, int height, int z, int northHeight) {
      pos.set(x, height - 1, z);
      MapColor color = chunk.getBlockState(pos).getMapColor(level, pos);
      return color == MapColor.NONE ? 0 : color.calculateARGBColor(toMapColorBrightness(shadeOf(height, northHeight)));
   }

   private static int texturedColor(Level level, ChunkAccess chunk, MutableBlockPos pos, int x, int height, int z, int minY, int northHeight, int westHeight) {
      pos.set(x, height - 1, z);
      BlockState state = chunk.getBlockState(pos);
      int color;
      if (isWater(state)) {
         int water = MinimapBlockColors.waterColor(level, pos);
         if (water == 0) {
            water = mapColor(level, state, pos);
         }

         int depth = 1;

         int floorY;
         for (floorY = height - 2; floorY > minY && depth < 24 && isWater(chunk.getBlockState(pos.set(x, floorY, z))); floorY--) {
            depth++;
         }

         BlockState floor = chunk.getBlockState(pos.set(x, floorY, z));
         int floorColor = floorY > minY && !isWater(floor) ? baseColor(level, floor, pos) : 0;
         color = floorColor == 0 ? MapColorMath.scale(water, 0.8) : MapColorMath.lerp(floorColor, water, MapColorMath.waterOpacity(depth));
      } else {
         color = baseColor(level, state, pos);
      }

      return color == 0 ? 0 : MapColorMath.scale(color, MapColorMath.slopeFactor(height, northHeight, westHeight));
   }

   private static int baseColor(Level level, BlockState state, BlockPos pos) {
      int textured = MinimapBlockColors.blockColor(level, state, pos);
      return textured != 0 ? textured : mapColor(level, state, pos);
   }

   private static int mapColor(Level level, BlockState state, BlockPos pos) {
      MapColor color = state.getMapColor(level, pos);
      return color == MapColor.NONE ? 0 : color.calculateARGBColor(Brightness.NORMAL);
   }

   private static boolean isWater(BlockState state) {
      return state.getFluidState().getType().isSame(Fluids.WATER);
   }

   static MinimapTileCache.Shade shadeOf(int height, int northHeight) {
      if (northHeight > height) {
         return MinimapTileCache.Shade.LOW;
      } else {
         return northHeight < height ? MinimapTileCache.Shade.HIGH : MinimapTileCache.Shade.NORMAL;
      }
   }

   private static Brightness toMapColorBrightness(MinimapTileCache.Shade shade) {
      return switch (shade) {
         case LOW -> Brightness.LOW;
         case NORMAL -> Brightness.NORMAL;
         case HIGH -> Brightness.HIGH;
      };
   }

   static int caveFloorHeight(MinimapTileCache.AirCheck airCheck, int x, int z, int startY, int minY) {
      int y;
      for (y = startY; y > minY && !airCheck.isAir(x, y, z); y--) {
         if (startY - y >= 8) {
            return minY;
         }
      }

      return y <= minY ? minY : surfaceHeight(airCheck, x, z, y, minY);
   }

   static int surfaceHeight(MinimapTileCache.AirCheck airCheck, int x, int z, int startY, int minY) {
      for (int y = startY; y > minY; y--) {
         if (!airCheck.isAir(x, y, z)) {
            return y + 1;
         }
      }

      return minY;
   }

   @FunctionalInterface
   interface AirCheck {
      boolean isAir(int var1, int var2, int var3);
   }

   static enum ScanMode {
      SURFACE,
      CAVE,
      /** Срез слоёв большой карты. */
      LAYERS;
   }

   static enum Shade {
      LOW,
      NORMAL,
      HIGH;
   }

   private record Tile(int[][] colors, MinimapTileCache.ScanMode mode, int playerY, boolean stale) {
      Tile(int[][] colors, MinimapTileCache.ScanMode mode, int playerY) {
         this(colors, mode, playerY, false);
      }
   }

   private record Done(long key, int generation, int[][] colors, MinimapTileCache.ScanMode mode, int playerY) {
   }
}
