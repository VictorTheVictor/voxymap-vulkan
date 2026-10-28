package dev.aell.voxymapaddon.client.bobby;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.compat.MinecraftCompat;
import dev.aell.voxymapaddon.client.gui.MapScreen;
import dev.aell.voxymapaddon.client.map.MapWorlds;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;

/**
 * Кэш Bobby других измерений этого сервера (Незер, Энд, второй мир) — в хранилища Voxy заранее, в фоне: открыл на карте
 * другое измерение — его 3D уже собран, а не доливается минутами. Что залито, записывается в учёт ({@link ImportLedger}),
 * поэтому долив продолжается с того же места после закрытия карты, выхода и перезапуска.
 *
 * <p>Порции и паузы зависят от того, что делает игрок:
 * <ul>
 * <li>измерение открыто на 3D-карте — без пауз, крупные порции, от места, куда смотрит карта, с полоской прогресса Voxy;</li>
 * <li>карта открыта на другом — короткие паузы;</li>
 * <li>карта закрыта (игрок играет) — маленькие порции с долгими паузами и только после того, как в Voxy залит свой мир.</li>
 * </ul>
 * Всегда идёт одна порция. Вызывается только когда Voxy стоит.
 */
public final class ForeignImports {
   private static final int BATCH_SHOWN = 80;
   private static final int BATCH_BACKGROUND = 16;
   private static final long PAUSE_MAP_NANOS = 1_000_000_000L;
   private static final long PAUSE_PLAY_NANOS = 6_000_000_000L;
   private static final String STAGING = "import-staging-other";

   private static final class Job {
      final WorldKey key;
      final WorldId id;
      List<BobbySource.RegionFile> pending;
      boolean complete;

      Job(WorldKey key) {
         this.key = key;
         this.id = new WorldId(ResourceKey.create(Registries.DIMENSION, key.dimension()), key.seedHash());
      }
   }

   private static final Map<WorldKey, Job> JOBS = new HashMap<>();
   private static Object level;
   private static Job running;
   private static List<BobbySource.RegionFile> runningFiles = List.of();
   private static WorldEngine runningEngine;
   private static Object runningInstance;
   private static String runningFolder;
   private static boolean stagingCleaned;
   private static int batchSeq;
   private static long nextAt;
   private static WorldKey priority;
   private static int priorityRx;
   private static int priorityRz;

   private ForeignImports() {
   }

   /** Показанное на 3D-карте измерение (null — своё): его порции идут первыми, от точки (x, z). */
   public static void prioritize(WorldKey key, double x, double z) {
      priority = key;
      priorityRx = (int)Math.floor(x) >> 9;
      priorityRz = (int)Math.floor(z) >> 9;
      nextAt = 0L;
   }

   /** Хранилище Voxy мира key (создаётся при надобности). */
   static WorldIdentifier identifier(WorldKey key) {
      return new WorldIdentifier(
         ResourceKey.create(Registries.DIMENSION, key.dimension()), key.seedHash(), ResourceKey.create(Registries.DIMENSION_TYPE, key.dimension())
      );
   }

   /** Размах кэша Bobby мира key в регионах (по большей стороне). */
   static int extent(Minecraft mc, WorldKey key) {
      BobbySource source = BobbySource.locate(mc.gameDirectory.toPath(), key);
      if (!source.present()) {
         return 0;
      }

      source.rescan(0L);
      int minX = Integer.MAX_VALUE;
      int maxX = Integer.MIN_VALUE;
      int minZ = Integer.MAX_VALUE;
      int maxZ = Integer.MIN_VALUE;
      for (long k : source.regions().keySet()) {
         minX = Math.min(minX, BobbySource.keyX(k));
         maxX = Math.max(maxX, BobbySource.keyX(k));
         minZ = Math.min(minZ, BobbySource.keyZ(k));
         maxZ = Math.max(maxZ, BobbySource.keyZ(k));
      }

      return minX > maxX ? 0 : Math.max(maxX - minX, maxZ - minZ) + 1;
   }

   /** Каждый тик клиента. */
   public static void tick(Minecraft mc) {
      if (mc.level != level) {
         // сменился мир (в том числе своё измерение): начинаем заново по свежему учёту
         stop(mc);
         level = mc.level;
         JOBS.clear();
         nextAt = System.nanoTime() + PAUSE_PLAY_NANOS;
      }

      if (mc.level == null || VoxyImports.cancelling()) {
         return;
      }

      try {
         long now = System.nanoTime();
         if (!stagingCleaned) {
            // папки порций прошлого сеанса
            stagingCleaned = true;
            BobbyToVoxy.cleanStaging(mc.gameDirectory.toPath(), STAGING);
         }

         if (running != null) {
            VoxyImports.Status status = VoxyImports.status(runningEngine, runningInstance);
            if (status == VoxyImports.Status.BUSY) {
               return;
            }

            if (status == VoxyImports.Status.DONE) {
               ImportLedger.record(mc, running.id, runningFiles);
               running.pending.removeAll(runningFiles);
               if (running.pending.isEmpty()) {
                  running.complete = true;
                  VoxyMapClient.LOGGER.info("[VoxyMap] Bobby cache of {} is fully in Voxy", running.key.dimension());
               }
            }

            // оборванную порцию (Voxy выключили или перезапустили) в учёт не пишем — регионы остаются в очереди
            BobbyToVoxy.cleanStaging(mc.gameDirectory.toPath(), runningFolder);
            running = null;
            runningFiles = List.of();
            runningEngine = null;
            runningFolder = null;
         }

         boolean onMap = MinecraftCompat.currentScreen(mc) instanceof MapScreen;
         Job job = pick(mc, onMap);
         if (job == null) {
            return;
         }

         boolean shown = job.key.equals(priority) && onMap;
         if (!shown && now < nextAt) {
            return;
         }

         int rx;
         int rz;
         if (job.key.equals(priority)) {
            rx = priorityRx;
            rz = priorityRz;
         } else {
            int[] anchor = anchor(mc, job.key);
            rx = anchor[0];
            rz = anchor[1];
         }

         int fromRx = rx;
         int fromRz = rz;
         List<BobbySource.RegionFile> order = new ArrayList<>(job.pending);
         order.sort(Comparator.comparingInt(f -> BobbyToVoxy.distance(f, fromRx, fromRz)));
         List<BobbySource.RegionFile> part = new ArrayList<>(order.subList(0, Math.min(order.size(), shown ? BATCH_SHOWN : BATCH_BACKGROUND)));
         // своя папка на каждую порцию: отмена в фоне удаляет только свою
         String folder = STAGING + "/" + ++batchSeq;
         List<BobbyToVoxy.Batch> staged = BobbyToVoxy.stage(mc.gameDirectory.toPath(), part, folder);
         if (staged.isEmpty()) {
            // не удалось выложить файлы (диск, права) — попробуем позже, измерение не бросаем
            BobbyToVoxy.cleanStaging(mc.gameDirectory.toPath(), folder);
            nextAt = now + PAUSE_PLAY_NANOS * 5L;
            return;
         }

         WorldEngine engine = identifier(job.key).getOrCreateEngine();
         BobbyToVoxy.Batch batch = staged.get(0);
         Object instanceNow = VoxyImports.instance();
         if (VoxyImports.start(engine, mc.level, batch.dir().toFile(), !shown)) {
            running = job;
            runningFiles = batch.files();
            runningEngine = engine;
            runningInstance = instanceNow;
            runningFolder = folder;
            nextAt = now + (onMap ? PAUSE_MAP_NANOS : PAUSE_PLAY_NANOS);
         } else {
            BobbyToVoxy.cleanStaging(mc.gameDirectory.toPath(), folder);
            nextAt = now + PAUSE_MAP_NANOS;
         }
      } catch (LinkageError | RuntimeException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Background import of another dimension into Voxy failed", e);
         stop(mc);
         nextAt = System.nanoTime() + 60_000_000_000L;
      }
   }

   /** Какой мир доливать: показанный, иначе (только пока свой мир залит) — первый недолитый из списка сервера. */
   private static Job pick(Minecraft mc, boolean onMap) {
      if (priority != null) {
         Job job = job(mc, priority);
         if (job != null && !job.complete) {
            return job;
         }
      }

      if (!BobbyToVoxy.idle()) {
         return null;
      }

      WorldKey here = WorldKey.of(mc, mc.level);
      for (MapWorlds.Entry entry : MapWorlds.list()) {
         if (entry.current() || entry.key().equals(here) || entry.regions() <= 0) {
            continue;
         }

         Job job = job(mc, entry.key());
         if (job != null && !job.complete) {
            return job;
         }
      }

      return null;
   }

   private static Job job(Minecraft mc, WorldKey key) {
      Job job = JOBS.get(key);
      if (job != null) {
         return job;
      }

      job = new Job(key);
      BobbySource source = BobbySource.locate(mc.gameDirectory.toPath(), key);
      if (!source.present()) {
         job.pending = new ArrayList<>();
         job.complete = true;
      } else {
         source.rescan(0L);
         job.pending = new ArrayList<>(ImportLedger.pending(mc, job.id, source.regions().values()));
         job.complete = job.pending.isEmpty();
         if (!job.complete) {
            VoxyMapClient.LOGGER.info("[VoxyMap] {} Bobby regions of {} are not in Voxy yet", job.pending.size(), key.dimension());
         }
      }

      JOBS.put(key, job);
      return job;
   }

   /** С какого региона доливать мир, который не показан: Незер — под игроком (1:8), Энд — от главного острова. */
   private static int[] anchor(Minecraft mc, WorldKey key) {
      double x = mc.player == null ? 0.0 : mc.player.getX();
      double z = mc.player == null ? 0.0 : mc.player.getZ();
      String path = key.dimension().getPath();
      String here = mc.level.dimension().identifier().getPath();
      if ("the_end".equals(path)) {
         x = 0.0;
         z = 0.0;
      } else if ("the_nether".equals(path) && !"the_nether".equals(here)) {
         x /= 8.0;
         z /= 8.0;
      } else if (!"the_nether".equals(path) && "the_nether".equals(here)) {
         x *= 8.0;
         z *= 8.0;
      }

      return new int[]{(int)Math.floor(x) >> 9, (int)Math.floor(z) >> 9};
   }

   private static void stop(Minecraft mc) {
      Path gameDir = mc.gameDirectory.toPath();
      if (running != null && runningEngine != null) {
         // отмена в фоне (Voxy ждёт свой поток); папку порции — после отмены
         String folder = runningFolder;
         VoxyImports.cancelAsync(runningEngine, () -> BobbyToVoxy.cleanStaging(gameDir, folder));
      }

      running = null;
      runningFiles = List.of();
      runningEngine = null;
      runningFolder = null;
   }
}
