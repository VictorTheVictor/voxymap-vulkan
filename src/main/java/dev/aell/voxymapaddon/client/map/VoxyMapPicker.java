package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.WorldSection;
import me.cortex.voxy.common.world.other.Mapper;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.core.Direction;

public final class VoxyMapPicker {
   private static final ExecutorService PICKER_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
      Thread thread = new Thread(runnable, "VoxyMap surface picker");
      thread.setDaemon(true);
      return thread;
   });

   private VoxyMapPicker() {
   }

   public static CompletableFuture<VoxyMapPicker.Hit> pickAsync(
      dev.aell.voxymapaddon.client.bobby.WorldId world, VoxyMapPicker.Ray ray, double maxDistance, int minBlockY, int maxBlockYExclusive
   ) {
      // свой идентификатор мира → мир Voxy текущего уровня (выбор точки в 3D — только когда Voxy стоит)
      net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
      WorldIdentifier worldId = world == null || !VoxyPresence.voxy() || mc.level == null ? null : WorldIdentifier.of(mc.level);
      // the picked world must be the one the player is in. Compared by VoxyMap's own id: on 26.4 the client no longer
      // gets the seed hash, so VoxyMap uses 0 where Voxy keeps its own value and the two ids never matched (every pick
      // came back empty and the map fell back to a flat plane)
      dev.aell.voxymapaddon.client.bobby.WorldId live = mc.level == null ? null : dev.aell.voxymapaddon.client.bobby.WorldId.of(mc.level);
      return worldId != null && ray != null && live != null && live.getWorldId().equals(world.getWorldId())
         ? CompletableFuture.supplyAsync(() -> pick(worldId, ray, maxDistance, minBlockY, maxBlockYExclusive), PICKER_EXECUTOR)
         : CompletableFuture.completedFuture(null);
   }

   private static VoxyMapPicker.Hit pick(WorldIdentifier worldId, VoxyMapPicker.Ray ray, double maxDistance, int minBlockY, int maxBlockYExclusive) {
      WorldEngine engine = VoxySectionBridge.liveEngine(worldId);
      // ссылка на движок на время выбора: Voxy не освободит мир под лучом
      if (engine == null || !VoxySectionBridge.holdRef(engine)) {
         return null;
      }

      try (VoxyMapPicker.SectionReader reader = new VoxyMapPicker.SectionReader(engine, minBlockY, maxBlockYExclusive)) {
         VoxelRayPicker.Hit hit = VoxelRayPicker.pick(
            ray.originX(),
            ray.originY(),
            ray.originZ(),
            ray.directionX(),
            ray.directionY(),
            ray.directionZ(),
            maxDistance,
            (x, y, z) -> !NetherRoofController.isHiddenForMapPick(x, y, z) && reader.occupied(x, y, z)
         );
         return hit == null ? null : new VoxyMapPicker.Hit(hit.x(), hit.y(), hit.z(), hit.blockX(), hit.blockY(), hit.blockZ(), hit.face());
      } catch (LinkageError | RuntimeException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not pick the Voxy surface under the cursor.", e);
         return null;
      } finally {
         VoxySectionBridge.dropRef(engine);
      }
   }

   public record Hit(double x, double y, double z, int blockX, int blockY, int blockZ, Direction face) {
   }

   public record Ray(double originX, double originY, double originZ, double directionX, double directionY, double directionZ) {
   }

   /**
    * Reads Voxy's sections along the ray at the finest detail stored there. Terrain Voxy SeedGen writes far away exists
    * only at coarse levels (one voxel spans 2^level blocks); reading level 0 alone missed it, so picks over distant
    * terrain fell through to a flat plane and the map turned around the wrong point.
    */
   private static final class SectionReader implements AutoCloseable {
      private static final int LEVELS = 16;
      private final WorldEngine engine;
      private final int minBlockY;
      private final int maxBlockYExclusive;
      private final WorldSection[] section = new WorldSection[LEVELS];
      private final long[][] data = new long[LEVELS][];
      private final int[] sectionX = new int[LEVELS];
      private final int[] sectionY = new int[LEVELS];
      private final int[] sectionZ = new int[LEVELS];
      private final boolean[] selected = new boolean[LEVELS];

      private SectionReader(WorldEngine engine, int minBlockY, int maxBlockYExclusive) {
         this.engine = engine;
         this.minBlockY = minBlockY;
         this.maxBlockYExclusive = maxBlockYExclusive;
      }

      private boolean occupied(int x, int y, int z) {
         if (y < this.minBlockY || y >= this.maxBlockYExclusive) {
            return false;
         }

         for (int level = 0; level < LEVELS; level++) {
            int vx = x >> level;
            int vy = y >> level;
            int vz = z >> level;
            int sx = vx >> 5;
            int sy = vy >> 5;
            int sz = vz >> 5;
            if (!this.selected[level] || sx != this.sectionX[level] || sy != this.sectionY[level] || sz != this.sectionZ[level]) {
               this.select(level, sx, sy, sz);
            }

            long[] d = this.data[level];
            if (d != null) {
               return !Mapper.isAir(d[WorldSection.getIndex(vx & 31, vy & 31, vz & 31)]);
            }
         }

         return false;
      }

      private void select(int level, int x, int y, int z) {
         this.close(level);
         this.selected[level] = true;
         this.sectionX[level] = x;
         this.sectionY[level] = y;
         this.sectionZ[level] = z;
         WorldSection found = this.engine.acquireIfExists(level, x, y, z);
         this.section[level] = found;
         this.data[level] = found == null ? null : found._unsafeGetRawDataArray();
      }

      private void close(int level) {
         if (this.section[level] != null) {
            this.section[level].release();
            this.section[level] = null;
         }

         this.data[level] = null;
      }

      @Override
      public void close() {
         for (int level = 0; level < LEVELS; level++) {
            this.close(level);
         }
      }
   }
}
