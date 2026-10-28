package dev.aell.voxymapaddon.client.bobby;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import me.cortex.voxy.client.ICheekyClientChunkCache;
import me.cortex.voxy.common.world.service.VoxelIngestService;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * С установленным Bobby Voxy забирает чанк в свой мир только при его выгрузке (чтобы не принять за настоящие
 * фальшивые чанки Bobby). Из-за этого свежие чанки рядом с игроком появляются на карте лишь после того, как от них
 * улетишь. Здесь настоящие загруженные чанки отдаются Voxy сами: через пару секунд после загрузки (пока доедет свет)
 * и заново при открытии карты.
 */
public final class LiveIngest {
   private static final int SETTLE_TICKS = 40;
   private static final int RETRY_TICKS = 60;
   private static final int PER_TICK = 2;
   private static final int MAX_ATTEMPTS = 4;

   private record Pending(int x, int z, long due, int attempts) {
   }

   private static final ArrayDeque<Pending> QUEUE = new ArrayDeque<>();
   private static final Map<Long, Long> KNOWN = new HashMap<>();
   private static ClientLevel level;
   private static boolean mapWasOpen;
   private static long tick;

   private LiveIngest() {
   }

   public static void init() {
      if (!FabricLoader.getInstance().isModLoaded("bobby")) {
         return;
      }

      ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
         if (world == Minecraft.getInstance().level && isReal(world, chunk)) {
            QUEUE.add(new Pending(chunk.getPos().x(), chunk.getPos().z(), tick + SETTLE_TICKS, 0));
         }
      });
      ClientTickEvents.END_CLIENT_TICK.register(LiveIngest::tick);
   }

   private static boolean isReal(ClientLevel world, LevelChunk chunk) {
      return world.getChunkSource() instanceof ICheekyClientChunkCache cache && cache.voxy$cheekyGetChunk(chunk.getPos().x(), chunk.getPos().z()) == chunk;
   }

   private static void tick(Minecraft mc) {
      tick++;
      if (mc.level != level) {
         level = mc.level;
         QUEUE.clear();
         KNOWN.clear();
         mapWasOpen = false;
      }

      if (level == null || !(level.getChunkSource() instanceof ICheekyClientChunkCache cache)) {
         return;
      }

      boolean mapOpen = VoxyMapCameraController.isActive();
      if (mapOpen && !mapWasOpen && mc.player != null) {
         // при открытии карты заново отдаём все загруженные настоящие чанки: после загрузки в них могли меняться блоки
         int px = mc.player.chunkPosition().x();
         int pz = mc.player.chunkPosition().z();
         int radius = Math.max(2, mc.options.getEffectiveRenderDistance());
         for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
               if (cache.voxy$cheekyGetChunk(px + dx, pz + dz) != null) {
                  QUEUE.add(new Pending(px + dx, pz + dz, tick, 0));
               }
            }
         }
      }

      mapWasOpen = mapOpen;
      int budget = PER_TICK;
      int guard = QUEUE.size();
      while (budget > 0 && guard-- > 0) {
         Pending job = QUEUE.poll();
         if (job == null) {
            break;
         }

         if (job.due() > tick) {
            QUEUE.add(job);
            continue;
         }

         LevelChunk chunk = cache.voxy$cheekyGetChunk(job.x(), job.z());
         if (chunk == null) {
            continue;
         }

         budget--;
         boolean accepted;
         try {
            accepted = VoxelIngestService.tryAutoIngestChunk(chunk);
         } catch (LinkageError | RuntimeException e) {
            VoxyMapClient.LOGGER.debug("[VoxyMap] live ingest failed for {}", new ChunkPos(job.x(), job.z()), e);
            accepted = true;
         }

         if (!accepted && job.attempts() + 1 < MAX_ATTEMPTS) {
            // света ещё нет — пробуем позже
            QUEUE.add(new Pending(job.x(), job.z(), tick + RETRY_TICKS, job.attempts() + 1));
         }
      }
   }
}
