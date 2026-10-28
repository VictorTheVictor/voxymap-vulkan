package dev.aell.voxymapaddon.client.map;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

/**
 * Мир с «мягкой» окраской биомов: цвет травы, листвы и воды усредняется по квадрату 3×3 колонок вокруг блока.
 *
 * Биом в точке берётся у игры (BiomeManager с размытием границ), но один раз на точку за плитку — соседние
 * пиксели делят 6 из 9 проб. Если плитке переданы чанки 3×3 вокруг неё, биомы и блоки читаются прямо из них:
 * без поиска чанка в мире на каждую пробу (в сборке с Bobby этот поиск идёт через его миксин и стоит дорого),
 * и расчёт можно вести вне основного потока.
 */
final class BiomeBlend implements BlockAndTintGetter {
   private static final int CACHE_LIMIT = 1 << 16;
   private ClientLevel level;
   private ChunkAccess[] around;
   private int centerX;
   private int centerZ;
   private BiomeManager biomes;
   private final Long2ObjectOpenHashMap<Holder<Biome>> biomeCache = new Long2ObjectOpenHashMap<>();
   private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

   void bind(ClientLevel level) {
      this.bind(level, null, 0, 0);
   }

   /** around — чанки 3×3 вокруг (centerX, centerZ), индекс (dz+1)*3+(dx+1); null — читать из мира. */
   void bind(ClientLevel level, ChunkAccess[] around, int centerX, int centerZ) {
      this.level = level;
      this.around = around;
      this.centerX = centerX;
      this.centerZ = centerZ;
      this.biomes = around == null ? level.getBiomeManager() : level.getBiomeManager().withDifferentSource(this::noiseBiome);
      this.biomeCache.clear();
   }

   private ChunkAccess chunkAt(int blockX, int blockZ) {
      if (this.around == null) {
         return null;
      }

      int dx = (blockX >> 4) - this.centerX + 1;
      int dz = (blockZ >> 4) - this.centerZ + 1;
      return dx >= 0 && dx < 3 && dz >= 0 && dz < 3 ? this.around[dz * 3 + dx] : null;
   }

   private Holder<Biome> noiseBiome(int qx, int qy, int qz) {
      ChunkAccess chunk = this.chunkAt(QuartPos.toBlock(qx), QuartPos.toBlock(qz));
      // как в игре: нет чанка — биом «без данных» самого мира
      return chunk != null ? chunk.getNoiseBiome(qx, qy, qz) : this.level.getUncachedNoiseBiome(qx, qy, qz);
   }

   private Holder<Biome> biome(int x, int y, int z) {
      long key = BlockPos.asLong(x, y, z);
      Holder<Biome> holder = this.biomeCache.get(key);
      if (holder == null) {
         if (this.biomeCache.size() >= CACHE_LIMIT) {
            this.biomeCache.clear();
         }

         holder = this.biomes.getBiome(this.probe.set(x, y, z));
         this.biomeCache.put(key, holder);
      }

      return holder;
   }

   @Override
   public BlockEntity getBlockEntity(BlockPos pos) {
      return this.around != null ? null : this.level.getBlockEntity(pos);
   }

   @Override
   public BlockState getBlockState(BlockPos pos) {
      if (this.around == null) {
         return this.level.getBlockState(pos);
      }

      ChunkAccess chunk = this.chunkAt(pos.getX(), pos.getZ());
      return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
   }

   @Override
   public FluidState getFluidState(BlockPos pos) {
      return this.around == null ? this.level.getFluidState(pos) : this.getBlockState(pos).getFluidState();
   }

   @Override
   public LevelLightEngine getLightEngine() {
      return this.level.getLightEngine();
   }

   @Override
   public int getHeight() {
      return this.level.getHeight();
   }

   @Override
   public int getMinY() {
      return this.level.getMinY();
   }

   @Override
   public CardinalLighting cardinalLighting() {
      return this.level.cardinalLighting();
   }

   @Override
   public int getBlockTint(BlockPos pos, ColorResolver resolver) {
      int r = VoxyMapSettings.biomeBlending().radius();
      int red = 0;
      int green = 0;
      int blue = 0;
      int count = 0;
      for (int dx = -r; dx <= r; dx++) {
         for (int dz = -r; dz <= r; dz++) {
            int x = pos.getX() + dx;
            int z = pos.getZ() + dz;
            Holder<Biome> holder = this.biome(x, pos.getY(), z);
            if (holder != null) {
               int sample = resolver.getColor(holder.value(), x, z);
               red += sample >> 16 & 0xFF;
               green += sample >> 8 & 0xFF;
               blue += sample & 0xFF;
               count++;
            }
         }
      }

      if (count == 0) {
         return 0xFFFFFFFF;
      }

      return 0xFF000000 | red / count << 16 | green / count << 8 | blue / count;
   }
}
