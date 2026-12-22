package dev.aell.voxymapaddon.client.bobby;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import me.cortex.voxy.client.config.VoxyConfig;
import me.cortex.voxy.client.core.IVoxyRenderSystemHolder;
import me.cortex.voxy.client.core.VoxyRenderSystem;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.commonImpl.VoxyCommon;
import me.cortex.voxy.commonImpl.VoxyInstance;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import me.cortex.voxy.commonImpl.importers.WorldImporter;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Кормит мир Voxy чанками из кэша Bobby: регионы Bobby (формат Anvil) прогоняются через штатный импортёр Voxy,
 * после чего рендер Voxy видит всё, что игрок когда-либо видел на сервере.
 *
 * Импорт идёт порциями по {@link #BATCH} регионов, ближние к игроку первыми. Каждая завершённая порция
 * записывается в учёт по файлам (путь + время изменения), поэтому после обрыва (выход из игры, смена сервера)
 * импорт продолжается с того же места, а в следующий раз берутся только изменившиеся регионы.
 *
 * Пока открыта карта, дальность Voxy расширяется на всю область кэша Bobby и затем возвращается.
 */
public final class BobbyToVoxy {
   private static final int BATCH = 80;
   private static final int MAX_DISTANCE = 64;

   record Batch(Path dir, List<BobbySource.RegionFile> files) {
   }

   private static ClientLevel level;
   private static Object runningInstance;
   private static boolean sourceMissing;
   private static List<Batch> queue = List.of();
   private static int next;
   private static Batch running;
   private static long scanAt;
   private static boolean done;
   private static int total;
   private static int extentRegions;
   private static int minRx;
   private static int maxRx;
   private static int minRz;
   private static int maxRz;
   private static float configDistance = -1.0F;
   private static float appliedDistance = -1.0F;
   private static final long HOLD_NANOS = 5L * 60L * 1000000000L;
   private static long holdUntil = System.nanoTime();
   /** Сколько дальности Voxy понадобилось за этот сеанс карты (растёт с отдалением камеры, не убывает). */
   private static float sessionNeed;
   private static VoxyRenderSystem appliedTo;

   private BobbyToVoxy() {
   }

   /** Свой мир весь в Voxy: фоновый долив других измерений может идти. */
   public static boolean idle() {
      return (done || sourceMissing) && running == null;
   }

   /** Размах кэша показанного чужого мира в регионах (0 — показан свой): дальность Voxy на карте считается и от него. */
   static volatile int foreignExtent;

   public static void init() {
      ClientTickEvents.END_CLIENT_TICK.register(BobbyToVoxy::tick);
   }

   private static void reset(ClientLevel newLevel) {
      if (running != null && level != null) {
         // выход из мира посреди импорта: останавливаем его (в фоне — отмена ждёт поток Voxy), иначе Voxy ругается при закрытии
         try {
            WorldEngine engine = WorldIdentifier.ofEngineNullable(level);
            if (engine != null) {
               VoxyImports.cancelAsync(engine, null);
            }
         } catch (LinkageError | RuntimeException ignored) {
         }
      }

      sourceMissing = false;

      level = newLevel;
      queue = List.of();
      next = 0;
      running = null;
      total = 0;
      extentRegions = 0;
      holdUntil = System.nanoTime();
      done = newLevel == null;
      scanAt = 0L;
   }

   private static void tick(Minecraft mc) {
      if (mc.level != level) {
         reset(mc.level);
      }

      if (level == null) {
         appliedTo = null;
         return;
      }

      try {
         VoxyInstance instance = VoxyCommon.getInstance();
         if (instance == null) {
            return;
         }

         applyMapDistance();
         if (queue.isEmpty() && !done) {
            scan(mc);
            return;
         }

         if (queue.isEmpty()) {
            return;
         }

         WorldEngine engine = WorldIdentifier.ofEngine(level);
         if (engine == null) {
            return;
         }

         if (running != null) {
            // порция ещё идёт — Voxy держит запись об импорте этого хранилища
            VoxyImports.Status status = VoxyImports.status(engine, runningInstance);
            if (status == VoxyImports.Status.BUSY) {
               return;
            }

            if (status == VoxyImports.Status.DONE) {
               ImportLedger.record(mc, WorldId.of(level), running.files());
            } else {
               // оборвана (Voxy выключили или перезапустили): в учёт не пишем, повторим её
               next = Math.max(0, next - 1);
            }

            running = null;
         }

         if (next >= queue.size()) {
            VoxyMapClient.LOGGER.info("[VoxyMap] Saved regions imported into Voxy.");
            cleanStaging(mc.gameDirectory.toPath());
            queue = List.of();
            done = true;
            return;
         }

         Batch batch = queue.get(next);
         Object instanceNow = VoxyImports.instance();
         boolean started = VoxyImports.start(engine, level, batch.dir().toFile(), false);
         if (started) {
            runningInstance = instanceNow;
            running = batch;
            next++;
         }
      } catch (LinkageError | RuntimeException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Bobby cache import into Voxy failed", e);
         queue = List.of();
         done = true;
      }
   }

   private static void scan(Minecraft mc) {
      long now = System.currentTimeMillis();
      if (now < scanAt) {
         return;
      }

      scanAt = now + 5000L;
      if (VoxyImports.cancelling()) {
         // прежняя порция ещё отменяется и читает папку — не перекладываем её
         return;
      }

      WorldKey key = WorldKey.of(mc, level);
      BobbySource source = BobbySource.locate(mc.gameDirectory.toPath(), key);
      // Single player: the save's own regions too. Voxy only takes in chunks as the client loads them, so chunks
      // saved earlier (explored long ago, or generated ahead by Chunky and the like) would stay missing until visited,
      // and Voxy SeedGen would fill those places from the seed meanwhile. SeedGen skips chunks Voxy already has.
      Path save = SaveRegions.regionDir(key);
      BobbySource saved = save == null ? BobbySource.empty() : BobbySource.ofSave(save);
      if (!source.present() && !saved.present()) {
         // своего кэша Bobby нет (новое измерение): фоновому доливу других измерений это не мешает
         sourceMissing = true;
         return;
      }

      sourceMissing = false;

      source.rescan(0L);
      saved.rescan(0L);
      // one file per region: the save holds the whole chunk, Bobby only what the client was sent
      java.util.Map<Long, BobbySource.RegionFile> all = new java.util.HashMap<>(source.regions());
      all.putAll(saved.regions());
      extentRegions = extent(all.keySet());
      List<BobbySource.RegionFile> pending = ImportLedger.pending(mc, WorldId.of(level), all.values());
      int playerRx = mc.player == null ? 0 : (int)Math.floor(mc.player.getX()) >> 9;
      int playerRz = mc.player == null ? 0 : (int)Math.floor(mc.player.getZ()) >> 9;
      pending.sort(Comparator.comparingInt(f -> distance(f, playerRx, playerRz)));
      queue = stage(mc.gameDirectory.toPath(), pending);
      next = 0;
      total = pending.size();
      if (queue.isEmpty()) {
         done = true;
         return;
      }

      VoxyMapClient.LOGGER.info("[VoxyMap] Importing saved regions into Voxy: {} regions in {} batches{}", total, queue.size(),
         saved.present() ? " (from the save)" : " (from Bobby)");
   }

   static int distance(BobbySource.RegionFile file, int rx, int rz) {
      String name = file.path().getFileName().toString();
      String[] parts = name.split("\\.");
      if (parts.length < 4) {
         return Integer.MAX_VALUE;
      }

      try {
         int dx = Integer.parseInt(parts[1]) - rx;
         int dz = Integer.parseInt(parts[2]) - rz;
         return dx * dx + dz * dz;
      } catch (NumberFormatException e) {
         return Integer.MAX_VALUE;
      }
   }

   /** Размах области кэша в регионах (по большей из сторон охватывающего прямоугольника). */
   private static int extent(BobbySource source) {
      return extent(source.regions().keySet());
   }

   /** Размах набора регионов (ключи BobbySource) в регионах; запоминает его границы. */
   private static int extent(java.util.Collection<Long> keys) {
      int minX = Integer.MAX_VALUE;
      int maxX = Integer.MIN_VALUE;
      int minZ = Integer.MAX_VALUE;
      int maxZ = Integer.MIN_VALUE;
      if (keys.isEmpty()) {
         return 0;
      }
      for (long key : keys) {
         int rx = BobbySource.keyX(key);
         int rz = BobbySource.keyZ(key);
         minX = Math.min(minX, rx);
         maxX = Math.max(maxX, rx);
         minZ = Math.min(minZ, rz);
         maxZ = Math.max(maxZ, rz);
      }

      minRx = minX;
      maxRx = maxX;
      minRz = minZ;
      maxRz = maxZ;
      return Math.max(maxX - minX, maxZ - minZ) + 1;
   }

   /** Порции по BATCH регионов: нужные файлы выкладываются во временную папку (жёсткие ссылки, иначе копии). */
   private static List<Batch> stage(Path gameDir, List<BobbySource.RegionFile> files) {
      return stage(gameDir, files, "import-staging");
   }

   /** То же в своей временной папке folder (импорт другого измерения не мешает импорту текущего). */
   static List<Batch> stage(Path gameDir, List<BobbySource.RegionFile> files, String folder) {
      cleanStaging(gameDir, folder);
      Path root = gameDir.resolve("voxymapaddon").resolve(folder);
      List<Batch> result = new ArrayList<>();
      for (int from = 0, n = 0; from < files.size(); from += BATCH, n++) {
         List<BobbySource.RegionFile> part = new ArrayList<>(files.subList(from, Math.min(files.size(), from + BATCH)));
         Path dir = root.resolve(Integer.toString(n));
         try {
            Files.createDirectories(dir);
            for (BobbySource.RegionFile f : part) {
               Path target = dir.resolve(f.path().getFileName().toString());
               try {
                  Files.createLink(target, f.path());
               } catch (IOException | UnsupportedOperationException | SecurityException e) {
                  Files.copy(f.path(), target, StandardCopyOption.REPLACE_EXISTING);
               }
            }

            result.add(new Batch(dir, part));
         } catch (IOException e) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Could not stage Bobby regions", e);
         }
      }

      return result;
   }

   private static void cleanStaging(Path gameDir) {
      cleanStaging(gameDir, "import-staging");
   }

   static void cleanStaging(Path gameDir, String folder) {
      Path root = gameDir.resolve("voxymapaddon").resolve(folder);
      if (!Files.isDirectory(root)) {
         return;
      }

      try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
         walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
      } catch (IOException ignored) {
      }
   }

   /**
    * Пока открыта карта, Voxy рисует на всю область кэша Bobby (а не на дальность из своих настроек).
    * Значение берётся из конфига Voxy и подставляется и в рендер, и в сам конфиг: от него считается дальняя плоскость.
    */
   private static void applyMapDistance() {
      VoxyRenderSystem system = IVoxyRenderSystemHolder.getNullable();
      VoxyConfig config = VoxyConfig.CONFIG;
      if (system == null || config == null) {
         appliedTo = null;
         return;
      }

      if (system != appliedTo) {
         appliedTo = system;
         appliedDistance = -1.0F;
         configDistance = config.sectionRenderDistance;
      }

      long now = System.nanoTime();
      if (VoxyMapCameraController.isActive() && Math.max(extentRegions, foreignExtent) > 0) {
         holdUntil = now + HOLD_NANOS;
         // Раньше дальность сразу растягивалась на весь кэш Bobby (до 64 регионов, ~32 тыс. блоков): Voxy грузил и строил
         // в сотни раз больше, чем видно, отсюда долгая загрузка и тяжесть. Теперь — только видимая область камеры.
         double dx = VoxyMapCameraController.cameraX() - VoxyMapCameraController.centerX();
         double dy = VoxyMapCameraController.cameraY() - VoxyMapCameraController.centerY();
         double dz = VoxyMapCameraController.cameraZ() - VoxyMapCameraController.centerZ();
         double reach = Math.sqrt(dx * dx + dy * dy + dz * dz) * 2.2 + 512.0;
         float need = (float)Math.ceil(reach / 512.0) + 1.0F;
         sessionNeed = Math.max(sessionNeed, need);
      }

      // Сужение дальности заставляет Voxy выгрузить, а при следующем входе заново строить всю даль (кусками и долго),
      // поэтому за сеанс дальность только растёт, а после закрытия карты держится ещё несколько минут.
      boolean map = extentRegions > 0 && now - holdUntil < 0L;
      if (!map) {
         sessionNeed = 0.0F;
      }

      int extentNow = Math.max(extentRegions, foreignExtent);
      map = extentNow > 0 && now - holdUntil < 0L;
      if (!map) {
         sessionNeed = 0.0F;
      }

      float cap = Math.min(MAX_DISTANCE, Math.max(configDistance, extentNow));
      float wanted = map ? Math.min(cap, Math.max(configDistance, sessionNeed)) : configDistance;
      if (wanted != appliedDistance) {
         appliedDistance = wanted;
         config.sectionRenderDistance = wanted;
         system.setRenderDistance(wanted);
      }
   }
}
