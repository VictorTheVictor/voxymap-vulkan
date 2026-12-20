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

   /** How far above the blocks under it the map camera has to stay. */
   public static final double CAMERA_CLEARANCE = 2.5;
   /** Free air a spot needs above the camera's feet to count as open: small caves and gaps in builds do not. */
   private static final int OPEN_AIR = 12;
   private static final java.util.concurrent.atomic.AtomicBoolean CLEARANCE_BUSY = new java.util.concurrent.atomic.AtomicBoolean();

   /**
    * Lowest height the map camera may take at x/z when it would sit at y: the blocks right around the camera decide,
    * not the top of the column, so holes in builds and stray blocks at the height limit do not throw it. Scans up from
    * just below the camera to the first opening with {@link #OPEN_AIR} blocks of air across a 3×3 patch of columns
    * and returns that opening's floor plus {@link #CAMERA_CLEARANCE}. Null when Voxy cannot answer or a query is running.
    */
   public static CompletableFuture<Double> cameraFloorAsync(double x, double y, double z, int minBlockY, int maxBlockYExclusive) {
      net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
      WorldIdentifier worldId = !VoxyPresence.voxy() || mc.level == null ? null : WorldIdentifier.of(mc.level);
      if (worldId == null || !CLEARANCE_BUSY.compareAndSet(false, true)) {
         return null;
      }
      return CompletableFuture.supplyAsync(() -> {
         try {
            return cameraFloor(worldId, x, y, z, minBlockY, maxBlockYExclusive);
         } finally {
            CLEARANCE_BUSY.set(false);
         }
      }, PICKER_EXECUTOR);
   }

   private static Double cameraFloor(WorldIdentifier worldId, double x, double y, double z, int minBlockY, int maxBlockYExclusive) {
      int start = (int)Math.floor(y - CAMERA_CLEARANCE);
      if (start >= maxBlockYExclusive) {
         return Double.NEGATIVE_INFINITY;
      }
      WorldEngine engine = VoxySectionBridge.liveEngine(worldId);
      if (engine == null || !VoxySectionBridge.holdRef(engine)) {
         return null;
      }
      try (VoxyMapPicker.SectionReader reader = new VoxyMapPicker.SectionReader(engine, minBlockY, maxBlockYExclusive)) {
         int bx = (int)Math.floor(x);
         int bz = (int)Math.floor(z);
         int floor = Math.max(start, minBlockY);
         int run = 0;
         boolean blocked = false;
         for (int b = floor; b < maxBlockYExclusive + OPEN_AIR && run < OPEN_AIR; b++) {
            boolean solid = false;
            for (int dz = -1; dz <= 1 && !solid; dz++) {
               for (int dx = -1; dx <= 1 && !solid; dx++) {
                  int cx = bx + dx;
                  int cz = bz + dz;
                  solid = reader.occupied(cx, b, cz) && !NetherRoofController.isHiddenForMapPick(cx, b, cz);
               }
            }
            if (solid) {
               run = 0;
               blocked = true;
               floor = b + 1;
            } else {
               run++;
            }
         }
         // nothing in the way: no floor, so a later, lower camera is not pushed back up to where this one was asked
         return blocked ? floor + CAMERA_CLEARANCE : Double.NEGATIVE_INFINITY;
      } catch (LinkageError | RuntimeException e) {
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
