package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongPredicate;
import me.cortex.voxy.common.voxelization.VoxelizedSection;
import me.cortex.voxy.common.voxelization.WorldVoxilizedSectionMipper;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.WorldSection;
import me.cortex.voxy.common.world.WorldUpdater;
import me.cortex.voxy.common.world.other.Mapper;
import me.cortex.voxy.common.world.other.Mapper.BiomeEntry;
import me.cortex.voxy.common.world.other.Mapper.StateEntry;
import me.cortex.voxy.commonImpl.VoxyCommon;
import me.cortex.voxy.commonImpl.VoxyInstance;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;

/** Мост к секциям мира Voxy: отдача и приём карты; все обращения к движку — под holdRef/dropRef. */
public final class VoxySectionBridge {
   private static final int BLOCK_STATE_TYPE = 1;
   private static final int BIOME_TYPE = 2;
   private static final int TYPE_SHIFT = 30;
   private static final int TYPE_MASK = 1073741823;
   static final long EXPORT_BYTES_PER_SECTION = 262144L;

   private VoxySectionBridge() {
   }

   static WorldIdentifier currentWorldIdentifier(Minecraft minecraft) {
      return minecraft.level == null ? null : WorldIdentifier.of(minecraft.level);
   }

   /** Берёт ссылку на движок мира Voxy: пока она у нас, Voxy его не освободит. false — мир уже закрыт. */
   public static boolean holdRef(WorldEngine engine) {
      try {
         engine.acquireRef();
         return true;
      } catch (IllegalStateException var2) {
         return false;
      }
   }

   /** Отдаёт ссылку, взятую через holdRef. */
   public static void dropRef(WorldEngine engine) {
      try {
         engine.releaseRef();
      } catch (IllegalStateException var2) {
         VoxyMapClient.LOGGER.debug("Voxy world was freed while VoxyMap still held a reference");
      }
   }

   static WorldEngine liveEngine(WorldIdentifier worldId) {
      if (worldId == null) {
         return null;
      } else {
         VoxyInstance instance = VoxyCommon.getInstance();
         return instance == null ? null : instance.getNullable(worldId);
      }
   }

   static List<VoxySectionBridge.MappingRow> exportMappings(WorldIdentifier worldId) {
      WorldEngine engine = liveEngine(worldId);
      if (engine != null && holdRef(engine)) {
         Object var3;
         try {
            List<VoxySectionBridge.MappingRow> rows = new ArrayList<>();
            engine.storage.getIdMappingsData().forEach((key, bytes) -> rows.add(new VoxySectionBridge.MappingRow(key, bytes)));
            var3 = rows;
         } finally {
            dropRef(engine);
         }

         return (List<VoxySectionBridge.MappingRow>)var3;
      } else {
         return List.of();
      }
   }

   static long exportedSectionCount(WorldIdentifier worldId, MapShareBounds bounds) {
      WorldEngine engine = liveEngine(worldId);
      if (engine != null && holdRef(engine)) {
         try {
            long[] count = new long[]{0L};
            engine.storage.iteratePositions(0, key -> {
               if (bounds == null || bounds.containsSection(WorldEngine.getX(key), WorldEngine.getZ(key))) {
                  count[0]++;
               }
            });
            return count[0];
         } finally {
            dropRef(engine);
         }
      } else {
         return 0L;
      }
   }

   /** Ключи секций для отдачи, не больше limit (список снимается под ссылкой на движок). */
   static long[] exportedSectionKeys(WorldIdentifier worldId, MapShareBounds bounds, int limit) {
      WorldEngine engine = liveEngine(worldId);
      if (engine != null && holdRef(engine)) {
         long[] var5;
         try {
            LongArrayList keys = new LongArrayList();
            engine.storage.iteratePositions(0, key -> {
               if (keys.size() < limit && (bounds == null || bounds.containsSection(WorldEngine.getX(key), WorldEngine.getZ(key)))) {
                  keys.add(key);
               }
            });
            var5 = keys.toLongArray();
         } finally {
            dropRef(engine);
         }

         return var5;
      } else {
         return new long[0];
      }
   }

   static long[] exportSectionData(WorldIdentifier worldId, long sectionKey) {
      WorldEngine engine = liveEngine(worldId);
      if (engine != null && holdRef(engine)) {
         Object var5;
         try {
            WorldSection section = engine.acquireIfExists(sectionKey);
            if (section != null) {
               try {
                  return section.copyData();
               } finally {
                  section.release();
               }
            }

            var5 = null;
         } finally {
            dropRef(engine);
         }

         return (long[])var5;
      } else {
         return null;
      }
   }

   static long[][] splitIntoChunkSections(long[] worldSectionData) {
      long[][] result = new long[8][4096];

      for (int y = 0; y < 32; y++) {
         for (int z = 0; z < 32; z++) {
            int rowBase = y << 10 | z << 5;

            for (int x = 0; x < 32; x++) {
               long voxel = worldSectionData[rowBase | x];
               int sub = x >> 4 | z >> 4 << 1 | y >> 4 << 2;
               int dstIdx = (y & 15) << 8 | (z & 15) << 4 | x & 15;
               result[sub][dstIdx] = voxel;
            }
         }
      }

      return result;
   }

   static int occupiedChunkSectionMask(WorldIdentifier worldId, int x, int y, int z) {
      WorldEngine engine = liveEngine(worldId);
      if (engine != null && holdRef(engine)) {
         byte var7;
         try {
            WorldSection existing = engine.acquireIfExists(0, x, y, z);
            if (existing != null) {
               try {
                  long[] data = existing.copyData();
                  return occupiedChunkSectionMask(data, Mapper::isAir);
               } finally {
                  existing.release();
               }
            }

            var7 = 0;
         } finally {
            dropRef(engine);
         }

         return var7;
      } else {
         return 255;
      }
   }

   static int occupiedChunkSectionMask(long[] worldSectionData, LongPredicate isAir) {
      int mask = 0;

      for (int index = 0; index < worldSectionData.length; index++) {
         if (!isAir.test(worldSectionData[index])) {
            int x = index & 31;
            int z = index >> 5 & 31;
            int y = index >> 10 & 31;
            mask |= 1 << chunkSectionIndex(x >> 4, y >> 4, z >> 4);
         }
      }

      return mask;
   }

   static int chunkSectionIndex(int halfX, int halfY, int halfZ) {
      return halfX & 1 | (halfZ & 1) << 1 | (halfY & 1) << 2;
   }

   static VoxySectionBridge.IdTranslation buildTranslation(Minecraft minecraft, WorldIdentifier worldId, List<VoxySectionBridge.MappingRow> senderMappings) {
      WorldEngine engine = liveEngine(worldId);
      if (engine != null && minecraft.level != null) {
         Mapper mapper = engine.getMapper();
         Registry<Biome> biomeRegistry = minecraft.level.registryAccess().lookupOrThrow(Registries.BIOME);
         Map<Integer, Integer> blockIds = new HashMap<>();
         Map<Integer, Integer> biomeIds = new HashMap<>();

         for (VoxySectionBridge.MappingRow row : senderMappings) {
            int type = row.packedKey() >>> 30;
            int senderId = row.packedKey() & 1073741823;

            try {
               if (type == 1) {
                  StateEntry entry = StateEntry.deserialize(senderId, row.data(), new boolean[1]);
                  blockIds.put(senderId, mapper.getIdForBlockState(entry.state));
               } else if (type == 2) {
                  BiomeEntry entry = BiomeEntry.deserialize(senderId, row.data());
                  Identifier biomeName = Identifier.tryParse(entry.biome);
                  if (biomeName != null) {
                     Holder<Biome> holder = (Holder<Biome>)biomeRegistry.get(biomeName).orElse(null);
                     if (holder != null) {
                        biomeIds.put(senderId, mapper.getIdForBiome(holder));
                     }
                  }
               }
            } catch (RuntimeException var15) {
            }
         }

         return new VoxySectionBridge.IdTranslation(blockIds, biomeIds);
      } else {
         return new VoxySectionBridge.IdTranslation(Map.of(), Map.of());
      }
   }

   static boolean importChunkSection(
      WorldIdentifier worldId,
      int chunkX,
      int chunkY,
      int chunkZ,
      long[] senderLocalVoxels,
      VoxySectionBridge.IdTranslation translation,
      Map<VoxySectionBridge.WorldSectionKey, Integer> occupiedMaskCache
   ) {
      WorldEngine engine = liveEngine(worldId);
      if (engine == null) {
         return false;
      } else {
         int wx = chunkX >> 1;
         int wy = chunkY >> 1;
         int wz = chunkZ >> 1;
         int occupied = occupiedMaskCache.computeIfAbsent(
            new VoxySectionBridge.WorldSectionKey(wx, wy, wz), key -> occupiedChunkSectionMask(worldId, key.x(), key.y(), key.z())
         );
         if ((occupied & 1 << chunkSectionIndex(chunkX, chunkY, chunkZ)) != 0) {
            return false;
         } else {
            VoxelizedSection section = VoxelizedSection.createEmpty().zero();
            section.setPosition(chunkX, chunkY, chunkZ);
            int nonAir = 0;

            for (int i = 0; i < senderLocalVoxels.length; i++) {
               long voxel = senderLocalVoxels[i];
               if (Mapper.isAir(voxel)) {
                  Integer airBiomeId = translation.biomeIds().get(Mapper.getBiomeId(voxel));
                  section.section[i] = Mapper.withBlockBiome(voxel, 0, airBiomeId == null ? 0 : airBiomeId);
               } else {
                  Integer blockId = translation.blockIds().get(Mapper.getBlockId(voxel));
                  Integer biomeId = translation.biomeIds().get(Mapper.getBiomeId(voxel));
                  if (blockId == null || biomeId == null) {
                     return false;
                  }

                  section.section[i] = Mapper.withBlockBiome(voxel, blockId, biomeId);
                  nonAir++;
               }
            }

            section.lvl0NonAirCount = nonAir;
            if (!holdRef(engine)) {
               return false;
            } else {
               try {
                  WorldVoxilizedSectionMipper.mipSection(section, engine.getMapper());
                  WorldUpdater.insertUpdate(engine, section);
               } finally {
                  dropRef(engine);
               }

               return true;
            }
         }
      }
   }

   record IdTranslation(Map<Integer, Integer> blockIds, Map<Integer, Integer> biomeIds) {
   }

   record MappingRow(int packedKey, byte[] data) {
   }

   record WorldSectionKey(int x, int y, int z) {
   }
}
