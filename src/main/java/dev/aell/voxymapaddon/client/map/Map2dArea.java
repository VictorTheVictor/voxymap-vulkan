package dev.aell.voxymapaddon.client.map;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

/**
 * Квадрат w×w колонок (1 пиксель = 1 блок) с началом в (x0, z0) поверх сетки чанков — источник для {@link TerrainTone}.
 * Сетка покрывает и рамку в одну колонку с севера и запада: по ней считаются тени склонов на краю.
 * Окраска биомом — среднее 3×3 по размытым игрой биомам (BiomeManager того же мира, но с источником из этих чанков).
 */
final class Map2dArea implements ColumnSource, BlockAndTintGetter {
   private static final BlockState AIR = Blocks.AIR.defaultBlockState();
   private static final int CACHE_LIMIT = 1 << 17;

   private final ClientLevel level;
   private final int x0;
   private final int z0;
   /** Шаг колонок: 1 — каждая колонка, 2 и 4 — для уменьшенных уровней (детальность по масштабу). */
   private final int step;
   private final int cx0;
   private final int cz0;
   private final int span;
   private final Map2dChunks.Chunk[] chunks;
   private final int minY;
   private final int maxY;
   private final Long2ObjectOpenHashMap<Holder<Biome>> biomeCache = new Long2ObjectOpenHashMap<>();
   /**
    * Биом колонки и усреднённая окраска 3×3 — массивы на всю сетку (с запасом в колонку): одна проба биома на колонку
    * вместо девяти на пиксель. Высота пробы — та, на которой колонку спросили первой (верх рельефа): соседние колонки
    * почти всегда на той же высоте, а размытие биомов по высоте на карте не видно.
    */
   private final int gx0;
   private final int gz0;
   private final int gs;
   private final Holder<Biome>[] columnBiome;
   private final java.util.IdentityHashMap<ColorResolver, int[]> tints = new java.util.IdentityHashMap<>();
   private final Scratch scratch;
   private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

   /** Per-thread arrays for the biome grid and tint caches; one area at a time uses them on a given thread. */
   private static final class Scratch {
      @SuppressWarnings("unchecked")
      Holder<Biome>[] biomes = new Holder[0];
      final java.util.ArrayList<int[]> tintPool = new java.util.ArrayList<>();
      int tintsUsed;

      int[] tints(int cells) {
         if (this.tintsUsed == this.tintPool.size()) {
            this.tintPool.add(new int[cells]);
         }
         int[] cache = this.tintPool.get(this.tintsUsed);
         if (cache.length < cells) {
            cache = new int[cells];
            this.tintPool.set(this.tintsUsed, cache);
         } else {
            java.util.Arrays.fill(cache, 0, cells, 0);
         }
         this.tintsUsed++;
         return cache;
      }
   }

   /** chunks — span×span чанков с углом (cx0, cz0), индекс (cz - cz0)·span + (cx - cx0); null — чанка нет. */
   Map2dArea(ClientLevel level, int x0, int z0, int cx0, int cz0, int span, Map2dChunks.Chunk[] chunks) {
      this(level, MapDim.of(level), x0, z0, cx0, cz0, span, chunks, 1);
   }

   /** dim — измерение данных (может быть не текущим: границы по высоте берутся у него). */
   Map2dArea(ClientLevel level, MapDim dim, int x0, int z0, int cx0, int cz0, int span, Map2dChunks.Chunk[] chunks, int step) {
      this.level = level;
      this.x0 = x0;
      this.z0 = z0;
      this.step = step;
      this.cx0 = cx0;
      this.cz0 = cz0;
      this.span = span;
      this.chunks = chunks;
      this.minY = dim.minY();
      this.maxY = dim.maxY();
      this.gx0 = (cx0 << 4) - 1;
      this.gz0 = (cz0 << 4) - 1;
      this.gs = (span << 4) + 2;
      // region-sized areas reuse this thread's arrays (cleared here): ~1 MB each, fresh ones every region made the
      // garbage collector pause the game every 10-20 s
      Scratch scratch = SCRATCH.get();
      int cells = this.gs * this.gs;
      if (scratch.biomes.length < cells) {
         @SuppressWarnings("unchecked")
         Holder<Biome>[] grid = new Holder[cells];
         scratch.biomes = grid;
      } else {
         java.util.Arrays.fill(scratch.biomes, 0, cells, null);
      }
      this.columnBiome = scratch.biomes;
      this.scratch = scratch;
      scratch.tintsUsed = 0;
   }

   private int gridIndex(int x, int z) {
      int gx = x - this.gx0;
      int gz = z - this.gz0;
      return gx >= 0 && gx < this.gs && gz >= 0 && gz < this.gs ? gz * this.gs + gx : -1;
   }

   private Holder<Biome> columnBiome(int x, int y, int z) {
      int i = this.gridIndex(x, z);
      if (i < 0) {
         return this.biome(x, y, z);
      }

      Holder<Biome> holder = this.columnBiome[i];
      if (holder == null) {
         holder = this.blockBiome(x, y, z);
         this.columnBiome[i] = holder;
      }

      return holder;
   }

   private Map2dChunks.Chunk chunk(int blockX, int blockZ) {
      int dx = (blockX >> 4) - this.cx0;
      int dz = (blockZ >> 4) - this.cz0;
      return dx >= 0 && dx < this.span && dz >= 0 && dz < this.span ? this.chunks[dz * this.span + dx] : null;
   }

   private Holder<Biome> blockBiome(int x, int y, int z) {
      Map2dChunks.Chunk c = this.chunk(x, z);
      if (c == null) {
         // за краем данных — ближайший чанк сетки, чтобы окраска не обрывалась на границе
         int bx = Math.max(this.cx0 << 4, Math.min((this.cx0 + this.span << 4) - 1, x));
         int bz = Math.max(this.cz0 << 4, Math.min((this.cz0 + this.span << 4) - 1, z));
         c = this.chunk(bx, bz);
         if (c == null) {
            return this.level.getUncachedBiome(x, y, z);
         }

         return c.biome(bx, y, bz);
      }

      return c.biome(x, y, z);
   }

   private Holder<Biome> biome(int x, int y, int z) {
      long key = BlockPos.asLong(x, y, z);
      Holder<Biome> holder = this.biomeCache.get(key);
      if (holder == null) {
         if (this.biomeCache.size() >= CACHE_LIMIT) {
            this.biomeCache.clear();
         }

         holder = this.blockBiome(x, y, z);
         this.biomeCache.put(key, holder);
      }

      return holder;
   }

   // ------------------------------------------------------------------------------------ ColumnSource

   @Override
   public boolean has(int lx, int lz) {
      return this.chunk(this.x0 + lx * this.step, this.z0 + lz * this.step) != null;
   }

   @Override
   public BlockState state(int lx, int y, int lz) {
      int bx = this.x0 + lx * this.step;
      int bz = this.z0 + lz * this.step;
      Map2dChunks.Chunk c = this.chunk(bx, bz);
      return c == null ? AIR : c.state(bx & 15, y, bz & 15);
   }

   @Override
   public int surface(int lx, int lz) {
      int bx = this.x0 + lx * this.step;
      int bz = this.z0 + lz * this.step;
      Map2dChunks.Chunk c = this.chunk(bx, bz);
      return c == null ? Integer.MIN_VALUE : c.surface(bx & 15, bz & 15);
   }

   /**
    * Сюда TerrainTone приходит, только если поверхность колонки неизвестна (чанка нет): «ниже мира» — разбор не начинается.
    * Иначе каждая пустая колонка проходилась бы целиком сверху донизу (384 блока воздуха), это была треть времени расчёта.
    */
   @Override
   public int sectionHeight() {
      return this.minY - 1;
   }

   @Override
   public int blockLight(int lx, int y, int lz) {
      return 0;
   }

   @Override
   public int skyLight(int lx, int y, int lz) {
      return 15;
   }

   @Override
   public int minY() {
      return this.minY;
   }

   @Override
   public int maxY() {
      return this.maxY;
   }

   @Override
   public int baseX() {
      return this.x0;
   }

   @Override
   public int baseZ() {
      return this.z0;
   }

   @Override
   public int worldX(int lx) {
      return this.x0 + lx * this.step;
   }

   @Override
   public int worldZ(int lz) {
      return this.z0 + lz * this.step;
   }

   @Override
   public BlockAndTintGetter tint(int lx, int lz) {
      return this;
   }

   // ------------------------------------------------------------------------------------ окраска

   @Override
   public BlockEntity getBlockEntity(BlockPos pos) {
      return null;
   }

   @Override
   public BlockState getBlockState(BlockPos pos) {
      Map2dChunks.Chunk c = this.chunk(pos.getX(), pos.getZ());
      return c == null ? AIR : c.state(pos.getX() & 15, pos.getY(), pos.getZ() & 15);
   }

   @Override
   public FluidState getFluidState(BlockPos pos) {
      return this.getBlockState(pos).getFluidState();
   }

   @Override
   public LevelLightEngine getLightEngine() {
      return this.level.getLightEngine();
   }

   @Override
   public int getHeight() {
      return this.maxY - this.minY;
   }

   @Override
   public int getMinY() {
      return this.minY;
   }

   @Override
   public CardinalLighting cardinalLighting() {
      return this.level.cardinalLighting();
   }

   @Override
   public int getBlockTint(BlockPos pos, ColorResolver resolver) {
      int i = this.gridIndex(pos.getX(), pos.getZ());
      if (i < 0) {
         return this.blend(pos, resolver);
      }

      int[] cache = this.tints.computeIfAbsent(resolver, r -> this.scratch.tints(this.gs * this.gs));
      int color = cache[i];
      if (color == 0) {
         color = this.blend(pos, resolver);
         cache[i] = color;
      }

      return color;
   }

   private int blend(BlockPos pos, ColorResolver resolver) {
      int r = VoxyMapSettings.biomeBlending().radius();
      int red = 0;
      int green = 0;
      int blue = 0;
      int count = 0;
      for (int dx = -r; dx <= r; dx++) {
         for (int dz = -r; dz <= r; dz++) {
            int x = pos.getX() + dx;
            int z = pos.getZ() + dz;
            Holder<Biome> holder = this.columnBiome(x, pos.getY(), z);
            if (holder != null) {
               int sample = resolver.getColor(holder.value(), x, z);
               red += sample >> 16 & 0xFF;
               green += sample >> 8 & 0xFF;
               blue += sample & 0xFF;
               count++;
            }
         }
      }

      return count == 0 ? 0xFFFFFFFF : 0xFF000000 | red / count << 16 | green / count << 8 | blue / count;
   }
}
