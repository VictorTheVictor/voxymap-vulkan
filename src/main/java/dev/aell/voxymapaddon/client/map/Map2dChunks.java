package dev.aell.voxymapaddon.client.map;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Чанки для 2D-карты: из NBT кэша Bobby (палитра и упакованные индексы держатся как в файле) или живой чанк
 * клиента. Свет не читается: карта считается днём без освещения, как дневной уровень освещения карты.
 */
final class Map2dChunks {
   private static final BlockState AIR = Blocks.AIR.defaultBlockState();
   private static final Map<Tag, BlockState> STATES = new ConcurrentHashMap<>();

   private Map2dChunks() {
   }

   /** Блоки и биомы одного чанка; x, z — локальные 0..15, y — мировая высота. */
   interface Chunk {
      BlockState state(int x, int y, int z);

      /** Первая свободная высота над верхним непустым блоком столбца; ниже мира — minY - 1. */
      int surface(int x, int z);

      /** Биом блока, мировые координаты (26.4: чанки хранят биом по блокам). */
      Holder<Biome> biome(int x, int y, int z);

      /** Сколько байт держит в памяти (для кэша разобранных регионов). */
      int bytes();
   }

   // ------------------------------------------------------------------------------------- из NBT

   private static final class Section {
      BlockState[] palette;
      long[] data;
      int bits;
      Holder<Biome>[] biomes;
      long[] biomeData;
      int biomeBits;
      /** 26.4 (Bobby 5.2.18+): 16×16×16 биомов на секцию; старые кэши — 4×4×4. */
      boolean biomePerBlock;
      boolean empty = true;

      BlockState block(int x, int y, int z) {
         BlockState[] p = this.palette;
         if (p == null) {
            return AIR;
         }

         if (p.length == 1) {
            return p[0];
         }

         int v = unpack(this.data, this.bits, y << 8 | z << 4 | x);
         return v < p.length ? p[v] : AIR;
      }

      /** x, y, z — локальные 0..15. */
      Holder<Biome> biome(int x, int y, int z) {
         Holder<Biome>[] b = this.biomes;
         if (b == null || b.length == 0) {
            return null;
         }

         if (b.length == 1 || this.biomeData == null) {
            return b[0];
         }

         int idx = this.biomePerBlock ? y << 8 | z << 4 | x : (y >> 2) << 4 | (z >> 2) << 2 | x >> 2;
         int v = unpack(this.biomeData, this.biomeBits, idx);
         return v < b.length ? b[v] : b[0];
      }
   }

   static final class NbtChunk implements Chunk {
      private final int cx;
      private final int cz;
      private final int minSy;
      private final Section[] sections;
      private final int minY;
      private final Holder<Biome> fallback;
      private short[] surface;
      private final int bytes;

      private NbtChunk(int cx, int cz, int minSy, Section[] sections, int minY, Holder<Biome> fallback, int bytes) {
         this.cx = cx;
         this.cz = cz;
         this.minSy = minSy;
         this.sections = sections;
         this.minY = minY;
         this.fallback = fallback;
         this.bytes = bytes;
      }

      @Override
      public BlockState state(int x, int y, int z) {
         int i = (y >> 4) - this.minSy;
         if (i < 0 || i >= this.sections.length) {
            return AIR;
         }

         Section s = this.sections[i];
         return s == null ? AIR : s.block(x, y & 15, z);
      }

      @Override
      public int surface(int x, int z) {
         short[] cached = this.surface;
         if (cached == null) {
            cached = this.computeSurface();
            this.surface = cached;
         }

         return cached[z << 4 | x];
      }

      private short[] computeSurface() {
         short[] result = new short[256];
         for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
               int found = this.minY - 1;
               search:
               for (int i = this.sections.length - 1; i >= 0; i--) {
                  Section s = this.sections[i];
                  if (s == null || s.empty) {
                     continue;
                  }

                  for (int y = 15; y >= 0; y--) {
                     if (!s.block(x, y, z).isAir()) {
                        found = (this.minSy + i << 4) + y + 1;
                        break search;
                     }
                  }
               }

               result[z << 4 | x] = (short)found;
            }
         }

         return result;
      }

      @Override
      public Holder<Biome> biome(int x, int y, int z) {
         int i = (y >> 4) - this.minSy;
         if (i < 0) {
            i = 0;
         } else if (i >= this.sections.length) {
            i = this.sections.length - 1;
         }

         Section s = i >= 0 && i < this.sections.length ? this.sections[i] : null;
         Holder<Biome> b = s == null ? null : s.biome(x & 15, y & 15, z & 15);
         return b != null ? b : this.fallback;
      }

      @Override
      public int bytes() {
         return this.bytes;
      }
   }

   /** Разбор NBT чанка из кэша Bobby; null — пустой или чужого формата. */
   @SuppressWarnings("unchecked")
   static NbtChunk fromNbt(CompoundTag chunk, int cx, int cz, Level level, int minY, Map<String, Holder<Biome>> biomeCache, Holder<Biome> fallback) {
      if (chunk == null) {
         return null;
      }

      ListTag list = chunk.getListOrEmpty("sections");
      if (list.isEmpty()) {
         return null;
      }

      int minSy = Integer.MAX_VALUE;
      int maxSy = Integer.MIN_VALUE;
      for (int i = 0; i < list.size(); i++) {
         int y = list.getCompoundOrEmpty(i).getByteOr("Y", (byte)0);
         minSy = Math.min(minSy, y);
         maxSy = Math.max(maxSy, y);
      }

      Registry<Biome> registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
      Section[] secs = new Section[maxSy - minSy + 1];
      int bytes = 64;
      for (int i = 0; i < list.size(); i++) {
         CompoundTag t = list.getCompoundOrEmpty(i);
         Section s = new Section();
         CompoundTag bs = t.getCompoundOrEmpty("block_states");
         ListTag pal = bs.getListOrEmpty("palette");
         if (!pal.isEmpty()) {
            s.palette = new BlockState[pal.size()];
            for (int k = 0; k < pal.size(); k++) {
               BlockState state = STATES.computeIfAbsent(pal.get(k), Map2dChunks::parseState);
               s.palette[k] = state;
               if (!state.isAir()) {
                  s.empty = false;
               }
            }

            if (s.palette.length > 1) {
               s.data = bs.getLongArray("data").orElse(null);
               s.bits = Math.max(4, ceilLog2(s.palette.length));
               bytes += s.data == null ? 0 : s.data.length * 8;
            }

            bytes += s.palette.length * 8;
         }

         CompoundTag bio = t.getCompoundOrEmpty("biomes");
         ListTag bp = bio.getListOrEmpty("palette");
         s.biomes = new Holder[bp.size()];
         for (int k = 0; k < bp.size(); k++) {
            String name = bp.getStringOr(k, "minecraft:plains");
            s.biomes[k] = biomeCache.computeIfAbsent(name, n -> {
               Identifier id = Identifier.tryParse(n);
               return id == null ? fallback : registry.get(ResourceKey.create(Registries.BIOME, id)).<Holder<Biome>>map(h -> h).orElse(fallback);
            });
         }

         if (s.biomes.length > 1) {
            s.biomeData = bio.getLongArray("data").orElse(null);
            s.biomeBits = ceilLog2(s.biomes.length);
            // сколько записей уместилось в data: 4096 — по блокам (26.4), 64 — по четвертям (до 26.4)
            s.biomePerBlock = s.biomeData != null && (long)s.biomeData.length * (64 / s.biomeBits) >= 4096;
            bytes += s.biomeData == null ? 0 : s.biomeData.length * 8;
         }

         secs[t.getByteOr("Y", (byte)0) - minSy] = s;
      }

      return new NbtChunk(cx, cz, minSy, secs, minY, fallback, bytes);
   }

   static BlockState parseState(Tag tag) {
      CompoundTag c = tag.asCompound().orElse(null);
      // 26.x: в смешанном списке строка лежит обёрнутой как {"": "minecraft:stone"}, со свойствами — {id, properties}
      String name = c != null ? c.getStringOr("Name", c.getStringOr("id", c.getStringOr("", ""))) : tag.asString().orElse("");
      Identifier id = Identifier.tryParse(name);
      if (id == null) {
         return AIR;
      }

      Block block = BuiltInRegistries.BLOCK.getValue(id);
      BlockState state = block.defaultBlockState();
      if (c == null) {
         return state;
      }

      CompoundTag props = c.getCompound("Properties").orElseGet(() -> c.getCompoundOrEmpty("properties"));
      for (String key : props.keySet()) {
         Property<?> p = block.getStateDefinition().getProperty(key);
         if (p != null) {
            state = with(state, p, props.getStringOr(key, ""));
         }
      }

      return state;
   }

   private static <T extends Comparable<T>> BlockState with(BlockState s, Property<T> p, String value) {
      return p.getValue(value).map(v -> s.setValue(p, v)).orElse(s);
   }

   private static int ceilLog2(int n) {
      return n <= 1 ? 0 : 32 - Integer.numberOfLeadingZeros(n - 1);
   }

   /** Индекс из массива, где значения не переходят через границу long (формат с 1.16). */
   private static int unpack(long[] data, int bits, int idx) {
      if (data == null || bits == 0) {
         return 0;
      }

      int per = 64 / bits;
      int word = idx / per;
      if (word >= data.length) {
         return 0;
      }

      return (int)(data[word] >>> (idx - word * per) * bits & (1L << bits) - 1L);
   }

   // ------------------------------------------------------------------------------------- живой чанк

   /** Чанк клиента. Читается из рабочего потока, как и плитки миникарты: только чтение, без поиска в мире. */
   static final class LiveChunk implements Chunk {
      private final LevelChunk chunk;
      private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
      private short[] surface;

      LiveChunk(LevelChunk chunk) {
         this.chunk = chunk;
      }

      @Override
      public BlockState state(int x, int y, int z) {
         return this.chunk.getBlockState(this.pos.set(x, y, z));
      }

      @Override
      public int surface(int x, int z) {
         short[] cached = this.surface;
         if (cached == null) {
            cached = new short[256];
            LevelChunkSection[] sections = this.chunk.getSections();
            int minSy = this.chunk.getMinSectionY();
            for (int zz = 0; zz < 16; zz++) {
               for (int xx = 0; xx < 16; xx++) {
                  int found = this.chunk.getMinY() - 1;
                  search:
                  for (int i = sections.length - 1; i >= 0; i--) {
                     LevelChunkSection s = sections[i];
                     if (s == null || s.hasOnlyAir()) {
                        continue;
                     }

                     for (int y = 15; y >= 0; y--) {
                        if (!s.getBlockState(xx, y, zz).isAir()) {
                           found = (minSy + i << 4) + y + 1;
                           break search;
                        }
                     }
                  }

                  cached[zz << 4 | xx] = (short)found;
               }
            }

            this.surface = cached;
         }

         return cached[z << 4 | x];
      }

      @Override
      public Holder<Biome> biome(int x, int y, int z) {
         return this.chunk.getBiome(x, y, z);
      }

      @Override
      public int bytes() {
         return 0;
      }
   }
}
