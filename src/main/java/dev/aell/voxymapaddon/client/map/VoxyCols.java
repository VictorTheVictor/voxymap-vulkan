package dev.aell.voxymapaddon.client.map;

import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.WorldSection;
import me.cortex.voxy.common.world.other.Mapper;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

/**
 * Окно колонок из мира Voxy для расчёта цвета 2D-карты: плитка w×w колонок на уровне детализации lvl
 * (одна строка = 2^lvl блоков) плюс рамка в одну колонку с севера и запада для теней склонов.
 * Секции держатся занятыми, пока объект жив; закрывать через {@link #close()}.
 */
final class VoxyCols implements ColumnSource, AutoCloseable {
   private static final int SECTION = 32;

   private final WorldEngine engine;
   /** Держим ссылку на движок Voxy, пока живёт объект (освобождается в close). */
   private final boolean engineHeld;
   private final Mapper mapper;
   private final ClientLevel level;
   private final int lvl;
   private final int w;
   private final int x0;
   private final int z0;
   private final int minY;
   private final int maxY;
   private final int secX0;
   private final int secZ0;
   private final int secW;
   private final int secY0;
   private final int secYCount;
   private final WorldSection[] sections;
   private final long[][] data;
   private final BlockState[] stateById;
   private final Biome[] biomeById;
   private int lastBiome;
   private final Tint tint = new Tint();

   VoxyCols(WorldEngine engine, ClientLevel level, int lvl, int tileX, int tileZ, int w) {
      this.engine = engine;
      this.mapper = engine.getMapper();
      this.level = level;
      this.lvl = lvl;
      this.w = w;
      this.x0 = tileX * w;
      this.z0 = tileZ * w;
      int unit = 1 << lvl;
      this.minY = Math.floorDiv(level.getMinY(), unit);
      this.maxY = Math.floorDiv(level.getMaxY(), unit) + 1;
      this.secX0 = Math.floorDiv(this.x0 - 1, SECTION);
      this.secZ0 = Math.floorDiv(this.z0 - 1, SECTION);
      this.secW = Math.floorDiv(this.x0 + w, SECTION) - this.secX0 + 1;
      this.secY0 = Math.floorDiv(this.minY, SECTION);
      this.secYCount = Math.floorDiv(this.maxY, SECTION) - this.secY0 + 1;
      int total = this.secW * this.secW * this.secYCount;
      this.sections = new WorldSection[total];
      this.data = new long[total][];
      this.stateById = new BlockState[1 << 12];
      this.biomeById = new Biome[512];
      this.engineHeld = VoxySectionBridge.holdRef(engine);
      if (!this.engineHeld) {
         // мир Voxy уже закрыт: колонки остаются пустыми
         return;
      }

      for (int sz = 0; sz < this.secW; sz++) {
         for (int sx = 0; sx < this.secW; sx++) {
            for (int sy = 0; sy < this.secYCount; sy++) {
               WorldSection section = engine.acquireIfExists(lvl, this.secX0 + sx, this.secY0 + sy, this.secZ0 + sz);
               int index = this.sectionIndex(sx, sy, sz);
               this.sections[index] = section;
               this.data[index] = section == null ? null : section._unsafeGetRawDataArray();
            }
         }
      }
   }

   private int sectionIndex(int sx, int sy, int sz) {
      return (sz * this.secW + sx) * this.secYCount + sy;
   }

   private long voxel(int lx, int y, int lz) {
      int gx = this.x0 + lx;
      int gz = this.z0 + lz;
      int sx = Math.floorDiv(gx, SECTION) - this.secX0;
      int sz = Math.floorDiv(gz, SECTION) - this.secZ0;
      int sy = Math.floorDiv(y, SECTION) - this.secY0;
      if (sx < 0 || sx >= this.secW || sz < 0 || sz >= this.secW || sy < 0 || sy >= this.secYCount) {
         return 0L;
      }

      long[] arr = this.data[this.sectionIndex(sx, sy, sz)];
      if (arr == null) {
         return 0L;
      }

      return arr[WorldSection.getIndex(Math.floorMod(gx, SECTION), Math.floorMod(y, SECTION), Math.floorMod(gz, SECTION))];
   }

   @Override
   public boolean has(int lx, int lz) {
      return true;
   }

   @Override
   public BlockState state(int lx, int y, int lz) {
      long v = this.voxel(lx, y, lz);
      if (Mapper.isAir(v)) {
         return Blocks.AIR.defaultBlockState();
      }

      this.lastBiome = Mapper.getBiomeId(v);
      int id = Mapper.getBlockId(v);
      if (id >= this.stateById.length) {
         BlockState s = this.mapper.getBlockStateFromBlockId(id);
         return s == null ? Blocks.AIR.defaultBlockState() : s;
      }

      BlockState cached = this.stateById[id];
      if (cached == null) {
         BlockState s = this.mapper.getBlockStateFromBlockId(id);
         cached = s == null ? Blocks.AIR.defaultBlockState() : s;
         this.stateById[id] = cached;
      }

      return cached;
   }

   @Override
   public int surface(int lx, int lz) {
      int gx = this.x0 + lx;
      int gz = this.z0 + lz;
      int sx = Math.floorDiv(gx, SECTION) - this.secX0;
      int sz = Math.floorDiv(gz, SECTION) - this.secZ0;
      if (sx < 0 || sx >= this.secW || sz < 0 || sz >= this.secW) {
         return Integer.MIN_VALUE;
      }

      for (int sy = this.secYCount - 1; sy >= 0; sy--) {
         long[] arr = this.data[this.sectionIndex(sx, sy, sz)];
         if (arr == null) {
            continue;
         }

         int base = (this.secY0 + sy) * SECTION;
         for (int yy = SECTION - 1; yy >= 0; yy--) {
            if (!Mapper.isAir(arr[WorldSection.getIndex(Math.floorMod(gx, SECTION), yy, Math.floorMod(gz, SECTION))])) {
               return base + yy + 1;
            }
         }
      }

      return this.minY - 1;
   }

   @Override
   public int sectionHeight() {
      return this.maxY - 1;
   }

   @Override
   public int blockLight(int lx, int y, int lz) {
      return Mapper.getLightId(this.voxel(lx, y, lz)) >> 4 & 15;
   }

   @Override
   public int skyLight(int lx, int y, int lz) {
      return Mapper.getLightId(this.voxel(lx, y, lz)) & 15;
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
      return this.x0 << this.lvl;
   }

   @Override
   public int baseZ() {
      return this.z0 << this.lvl;
   }

   @Override
   public BlockAndTintGetter tint(int lx, int lz) {
      this.tint.biome = this.biome(this.lastBiome);
      return this.tint;
   }

   private Biome biome(int id) {
      Biome cached = id >= 0 && id < this.biomeById.length ? this.biomeById[id] : null;
      if (cached != null) {
         return cached;
      }

      var registry = this.level.registryAccess().lookupOrThrow(Registries.BIOME);
      Mapper.BiomeEntry[] entries = this.mapper.getBiomeEntries();
      Biome result = null;
      if (entries != null && id >= 0 && id < entries.length && entries[id] != null) {
         Identifier name = Identifier.tryParse(entries[id].biome);
         if (name != null) {
            result = registry.get(name).map(Holder::value).orElse(null);
         }
      }

      if (result == null) {
         result = registry.getValue(Identifier.withDefaultNamespace("plains"));
      }

      if (id >= 0 && id < this.biomeById.length) {
         this.biomeById[id] = result;
      }

      return result;
   }

   /** Окраска биомом по выбранному биому колонки (без смешивания соседей — у дальних уровней соседи грубее клетки). */
   private final class Tint implements BlockAndTintGetter {
      Biome biome;

      @Override
      public BlockEntity getBlockEntity(BlockPos pos) {
         return null;
      }

      @Override
      public BlockState getBlockState(BlockPos pos) {
         return Blocks.AIR.defaultBlockState();
      }

      @Override
      public FluidState getFluidState(BlockPos pos) {
         return Blocks.AIR.defaultBlockState().getFluidState();
      }

      @Override
      public LevelLightEngine getLightEngine() {
         return VoxyCols.this.level.getLightEngine();
      }

      @Override
      public int getHeight() {
         return VoxyCols.this.level.getHeight();
      }

      @Override
      public int getMinY() {
         return VoxyCols.this.level.getMinY();
      }

      @Override
      public CardinalLighting cardinalLighting() {
         return VoxyCols.this.level.cardinalLighting();
      }

      @Override
      public int getBlockTint(BlockPos pos, ColorResolver resolver) {
         return this.biome == null ? 0xFFFFFFFF : 0xFF000000 | resolver.getColor(this.biome, pos.getX(), pos.getZ());
      }
   }

   @Override
   public void close() {
      for (WorldSection section : this.sections) {
         if (section != null) {
            section.release();
         }
      }

      if (this.engineHeld) {
         VoxySectionBridge.dropRef(this.engine);
      }
   }
}
