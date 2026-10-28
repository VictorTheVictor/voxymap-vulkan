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
      return worldId != null && ray != null && worldId.getWorldId().equals(world.getWorldId())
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

   private static final class SectionReader implements AutoCloseable {
      private final WorldEngine engine;
      private final int minBlockY;
      private final int maxBlockYExclusive;
      private WorldSection section;
      private long[] data;
      private int sectionX = Integer.MIN_VALUE;
      private int sectionY = Integer.MIN_VALUE;
      private int sectionZ = Integer.MIN_VALUE;

      private SectionReader(WorldEngine engine, int minBlockY, int maxBlockYExclusive) {
         this.engine = engine;
         this.minBlockY = minBlockY;
         this.maxBlockYExclusive = maxBlockYExclusive;
      }

      private boolean occupied(int x, int y, int z) {
         if (y >= this.minBlockY && y < this.maxBlockYExclusive) {
            int sx = Math.floorDiv(x, 32);
            int sy = Math.floorDiv(y, 32);
            int sz = Math.floorDiv(z, 32);
            if (sx != this.sectionX || sy != this.sectionY || sz != this.sectionZ) {
               this.select(sx, sy, sz);
            }

            if (this.data == null) {
               return false;
            } else {
               int index = WorldSection.getIndex(Math.floorMod(x, 32), Math.floorMod(y, 32), Math.floorMod(z, 32));
               return !Mapper.isAir(this.data[index]);
            }
         } else {
            return false;
         }
      }

      private void select(int x, int y, int z) {
         this.closeCurrent();
         this.sectionX = x;
         this.sectionY = y;
         this.sectionZ = z;
         this.section = this.engine.acquireIfExists(0, x, y, z);
         this.data = this.section == null ? null : this.section._unsafeGetRawDataArray();
      }

      private void closeCurrent() {
         if (this.section != null) {
            this.section.release();
            this.section = null;
            this.data = null;
         }
      }

      @Override
      public void close() {
         this.closeCurrent();
      }
   }
}
