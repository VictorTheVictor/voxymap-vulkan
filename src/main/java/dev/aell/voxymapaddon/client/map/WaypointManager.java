package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.loader.api.FabricLoader;

public final class WaypointManager {
   private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon-waypoints.properties");
   private static final Path BACKUP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".bak");
   private static final Path TEMP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".tmp");
   private static boolean loaded = false;
   private static final Map<String, List<WaypointManager.Waypoint>> byWorld = new ConcurrentHashMap<>();
   private static final Map<String, List<WaypointManager.Waypoint>> temporaryByWorld = new ConcurrentHashMap<>();
   private static final String TEMPORARY_PREFIX = "temp-";
   private static final double ARRIVAL_RADIUS_BLOCKS = 6.0;
   /** Настройки показа удалённых меток — чтобы отмена удаления вернула их (последние 32). */
   private static final Map<String, RemovedPrefs> REMOVED_PREFS = new java.util.LinkedHashMap<>();
   private static final Set<String> armedTemporaryIds = ConcurrentHashMap.newKeySet();
   private static volatile int localVersion = 0;
   private static final Map<String, WaypointManager.MergedCacheEntry> mergedCache = new ConcurrentHashMap<>();

   private WaypointManager() {
   }

   public static List<WaypointManager.Waypoint> forWorld(String worldId) {
      load();
      if (!WaypointCodec.validWorldId(worldId)) {
         return List.of();
      } else {
         String address = WaypointSyncSettings.address(worldId);
         List<WaypointManager.Waypoint> remote = address != null ? WaypointSyncClient.cached(worldId, address) : List.of();
         int version = localVersion;
         WaypointManager.MergedCacheEntry cached = mergedCache.get(worldId);
         if (cached != null && cached.localVersion() == version && cached.remoteSnapshot() == remote) {
            return cached.merged();
         } else {
            List<WaypointManager.Waypoint> local = byWorld.getOrDefault(worldId, List.of());
            List<WaypointManager.Waypoint> temporary = temporaryByWorld.getOrDefault(worldId, List.of());
            List<WaypointManager.Waypoint> result = new ArrayList<>(local.size() + temporary.size() + remote.size());
            result.addAll(local);
            result.addAll(temporary);

            for (WaypointManager.Waypoint entry : remote) {
               result.add(entry.shared() ? entry : new WaypointManager.Waypoint(entry.id(), entry.name(), entry.x(), entry.y(), entry.z(), entry.color(), true));
            }

            List<WaypointManager.Waypoint> merged = List.copyOf(result);
            mergedCache.put(worldId, new WaypointManager.MergedCacheEntry(version, remote, merged));
            return merged;
         }
      }
   }

   public static List<WaypointManager.Waypoint> visibleForWorld(String worldId, WaypointDisplay.Surface surface) {
      List<WaypointManager.Waypoint> all = forWorld(worldId);
      List<WaypointManager.Waypoint> visible = new ArrayList<>(all.size());

      for (WaypointManager.Waypoint waypoint : all) {
         if (WaypointPrefs.shownOn(waypoint.id(), surface)) {
            visible.add(waypoint);
         }
      }

      return visible;
   }

   public static boolean canShare(String worldId) {
      load();
      return WaypointSyncSettings.address(worldId) != null && WaypointSyncSettings.password(worldId) != null;
   }

   public static WaypointManager.SyncStatus syncStatus(String worldId) {
      load();
      String address = WaypointSyncSettings.address(worldId);
      if (address == null) {
         return WaypointManager.SyncStatus.DISABLED;
      } else {
         WaypointSyncClient.cached(worldId, address);
         boolean writable = WaypointSyncSettings.password(worldId) != null;

         return switch (WaypointSyncClient.status(worldId, address)) {
            case SYNCING -> WaypointManager.SyncStatus.SYNCING;
            case ERROR -> WaypointManager.SyncStatus.ERROR;
            case OK -> writable ? WaypointManager.SyncStatus.OK : WaypointManager.SyncStatus.READ_ONLY;
         };
      }
   }

   public static String syncErrorDetail(String worldId) {
      load();
      String address = WaypointSyncSettings.address(worldId);
      return address == null ? null : WaypointSyncClient.lastError(worldId, address);
   }

   public static WaypointManager.Waypoint add(String worldId, String name, double x, double y, double z, int color, boolean shared) {
      load();
      if (!WaypointCodec.validWorldId(worldId) || name == null || name.isBlank()) {
         return null;
      } else if (shared) {
         String address = WaypointSyncSettings.address(worldId);
         String password = address != null ? WaypointSyncSettings.password(worldId) : null;
         if (password == null) {
            return null;
         } else {
            WaypointManager.Waypoint waypoint = new WaypointManager.Waypoint(UUID.randomUUID().toString(), name.trim(), x, y, z, color, true);
            WaypointSyncClient.add(worldId, address, password, waypoint);
            return waypoint;
         }
      } else {
         List<WaypointManager.Waypoint> list = byWorld.computeIfAbsent(worldId, key -> new CopyOnWriteArrayList<>());
         WaypointManager.Waypoint waypoint = new WaypointManager.Waypoint(UUID.randomUUID().toString(), name.trim(), x, y, z, color, false);
         list.add(waypoint);
         localVersion++;
         save();
         return waypoint;
      }
   }

   /** Описание метки для пакетного добавления. */
   public record Spec(String name, double x, double y, double z, int color) {
   }

   /** Добавляет много локальных меток за одно сохранение файла (фигуры из меток). */
   public static List<WaypointManager.Waypoint> addAll(String worldId, List<WaypointManager.Spec> specs) {
      load();
      if (!WaypointCodec.validWorldId(worldId) || specs == null || specs.isEmpty()) {
         return List.of();
      }

      List<WaypointManager.Waypoint> list = byWorld.computeIfAbsent(worldId, key -> new CopyOnWriteArrayList<>());
      List<WaypointManager.Waypoint> created = new ArrayList<>(specs.size());
      for (WaypointManager.Spec spec : specs) {
         if (spec.name() != null && !spec.name().isBlank()) {
            created.add(new WaypointManager.Waypoint(UUID.randomUUID().toString(), spec.name().trim(), spec.x(), spec.y(), spec.z(), spec.color(), false));
         }
      }

      list.addAll(created);
      localVersion++;
      save();
      return created;
   }

   /** Убирает метки по id за одно сохранение; возвращает, сколько реально убрано. */
   public static int removeAll(String worldId, java.util.Collection<String> ids) {
      load();
      if (!WaypointCodec.validWorldId(worldId) || ids == null || ids.isEmpty()) {
         return 0;
      }

      Set<String> set = new java.util.HashSet<>(ids);
      WaypointPrefs.forgetAll(set);
      List<WaypointManager.Waypoint> list = byWorld.get(worldId);
      int before = list == null ? 0 : list.size();
      if (list != null && list.removeIf(w -> set.contains(w.id()))) {
         localVersion++;
         save();
      }

      return list == null ? 0 : before - list.size();
   }

   public static WaypointManager.Waypoint addTemporary(String worldId, String name, double x, double y, double z, int color) {
      load();
      if (WaypointCodec.validWorldId(worldId) && name != null && !name.isBlank()) {
         WaypointManager.Waypoint waypoint = new WaypointManager.Waypoint("temp-" + UUID.randomUUID(), name.trim(), x, y, z, color, false);
         temporaryByWorld.computeIfAbsent(worldId, key -> new CopyOnWriteArrayList<>()).add(waypoint);
         localVersion++;
         return waypoint;
      } else {
         return null;
      }
   }

   public static List<WaypointManager.Waypoint> removeArrived(String worldId, double x, double z) {
      List<WaypointManager.Waypoint> temporary = temporaryByWorld.get(worldId);
      if (temporary != null && !temporary.isEmpty()) {
         List<WaypointManager.Waypoint> arrived = new ArrayList<>();

         for (WaypointManager.Waypoint waypoint : temporary) {
            double distance = Math.hypot(waypoint.x() - x, waypoint.z() - z);
            if (distance > 12.0) {
               armedTemporaryIds.add(waypoint.id());
            } else if (distance <= 6.0 && armedTemporaryIds.contains(waypoint.id())) {
               arrived.add(waypoint);
            }
         }

         if (!arrived.isEmpty()) {
            temporary.removeAll(arrived);
            arrived.forEach(waypointx -> {
               armedTemporaryIds.remove(waypointx.id());
               WaypointPrefs.forget(waypointx.id());
            });
            localVersion++;
         }

         return arrived;
      } else {
         return List.of();
      }
   }

   public static boolean editable(String worldId, WaypointManager.Waypoint waypoint) {
      return waypoint != null && (!waypoint.shared() || canShare(worldId));
   }

   /** false — метку не нашли или нет права менять (форма тогда не закрывается). */
   public static boolean update(String worldId, String id, String name, double x, double y, double z, int color) {
      load();
      if (WaypointCodec.validWorldId(worldId) && id != null && name != null && !name.isBlank()) {
         for (Map<String, List<WaypointManager.Waypoint>> store : List.of(byWorld, temporaryByWorld)) {
            List<WaypointManager.Waypoint> list = store.get(worldId);
            if (list != null) {
               for (int i = 0; i < list.size(); i++) {
                  WaypointManager.Waypoint current = list.get(i);
                  if (current.id().equals(id)) {
                     list.set(i, new WaypointManager.Waypoint(current.id(), name.trim(), x, y, z, color, false));
                     localVersion++;
                     if (store == byWorld) {
                        save();
                     }

                     return true;
                  }
               }
            }
         }

         String address = WaypointSyncSettings.address(worldId);
         if (address != null) {
            String password = WaypointSyncSettings.password(worldId);
            if (password != null) {
               for (WaypointManager.Waypoint current : WaypointSyncClient.cached(worldId, address)) {
                  if (current.id().equals(id)) {
                     WaypointSyncClient.add(worldId, address, password, new WaypointManager.Waypoint(current.id(), name.trim(), x, y, z, color, true));
                     return true;
                  }
               }
            }
         }
      }

      return false;
   }

   public static int suggestedColor(String worldId) {
      load();
      int count = forWorld(worldId).size();
      return WaypointCodec.PALETTE[count % WaypointCodec.PALETTE.length];
   }

   public static int[] palette() {
      return (int[])WaypointCodec.PALETTE.clone();
   }

   public static void remove(String worldId, String id) {
      load();
      if (WaypointCodec.validWorldId(worldId) && id != null) {
         synchronized (REMOVED_PREFS) {
            REMOVED_PREFS.put(id, new RemovedPrefs(WaypointPrefs.display(id), WaypointPrefs.customSymbol(id)));
            while (REMOVED_PREFS.size() > 32) {
               REMOVED_PREFS.remove(REMOVED_PREFS.keySet().iterator().next());
            }
         }

         WaypointPrefs.forget(id);
         List<WaypointManager.Waypoint> temporary = temporaryByWorld.get(worldId);
         if (temporary != null && temporary.removeIf(w -> w.id().equals(id))) {
            armedTemporaryIds.remove(id);
            localVersion++;
         } else {
            List<WaypointManager.Waypoint> list = byWorld.get(worldId);
            if (list != null && list.removeIf(w -> w.id().equals(id))) {
               localVersion++;
               save();
            } else {
               String address = WaypointSyncSettings.address(worldId);
               if (address != null) {
                  String password = WaypointSyncSettings.password(worldId);
                  if (password != null) {
                     WaypointSyncClient.remove(worldId, address, password, id);
                  }
               }
            }
         }
      }
   }

   public static boolean restore(String worldId, WaypointManager.Waypoint waypoint) {
      load();
      if (WaypointCodec.validWorldId(worldId) && waypoint != null) {
         if (forWorld(worldId).stream().anyMatch(existing -> existing.id().equals(waypoint.id()))) {
            return true;
         }

         restorePrefs(waypoint.id());
         if (waypoint.shared()) {
            String address = WaypointSyncSettings.address(worldId);
            String password = address != null ? WaypointSyncSettings.password(worldId) : null;
            if (password == null) {
               return false;
            } else {
               WaypointSyncClient.add(worldId, address, password, waypoint);
               return true;
            }
         } else if (waypoint.temporary()) {
            temporaryByWorld.computeIfAbsent(worldId, key -> new CopyOnWriteArrayList<>()).add(waypoint);
            localVersion++;
            return true;
         } else {
            byWorld.computeIfAbsent(worldId, key -> new CopyOnWriteArrayList<>()).add(waypoint);
            localVersion++;
            save();
            return true;
         }
      } else {
         return false;
      }
   }

   /** Возвращает запомненные при удалении настройки показа и символ. */
   private static void restorePrefs(String id) {
      RemovedPrefs prefs;
      synchronized (REMOVED_PREFS) {
         prefs = REMOVED_PREFS.remove(id);
      }

      if (prefs != null) {
         WaypointPrefs.setDisplay(id, prefs.display());
         WaypointPrefs.setSymbol(id, prefs.symbol());
      }
   }

   public static void load() {
      if (!loaded) {
         loaded = true;
         Properties properties = AtomicPropertiesWriter.looksTruncated(CONFIG_PATH) ? null : readProperties(CONFIG_PATH);
         if (properties == null) {
            properties = readProperties(BACKUP_PATH);
            if (properties != null) {
               VoxyMapClient.LOGGER.warn("[VoxyMap] Loaded waypoints from backup after the primary file failed.");
            }
         }

         if (properties == null) {
            properties = new Properties();
         }

         byWorld.clear();
         WaypointCodec.parse(properties).forEach((worldId, list) -> byWorld.put(worldId, new CopyOnWriteArrayList<>(list)));
         localVersion++;
      }
   }

   /** Waypoints saved under one world id moved to another (see LegacyWorlds); how many moved. */
   public static synchronized int moveWorld(String from, String to) {
      load();
      List<WaypointManager.Waypoint> old = byWorld.remove(from);
      if (old == null || old.isEmpty()) {
         return 0;
      }
      byWorld.computeIfAbsent(to, key -> new CopyOnWriteArrayList<>()).addAll(old);
      localVersion++;
      save();
      return old.size();
   }

   public static void save() {
      Properties properties = WaypointCodec.serialize(byWorld);
      AtomicPropertiesWriter.save(CONFIG_PATH, BACKUP_PATH, TEMP_PATH, properties, "VoxyMap waypoints");
   }

   private static Properties readProperties(Path path) {
      return readProperties(path, true);
   }

   private static Properties readProperties(Path path, boolean logFailure) {
      if (!Files.exists(path)) {
         return null;
      } else {
         Properties properties = new Properties();

         try {
            Properties var4;
            try (Reader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
               properties.load(reader);
               var4 = properties;
            }

            return var4;
         } catch (IllegalArgumentException | IOException var8) {
            if (logFailure) {
               VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read waypoints from {}", path, var8);
            }

            return null;
         }
      }
   }

   private record RemovedPrefs(WaypointDisplay display, String symbol) {
   }

   private record MergedCacheEntry(int localVersion, List<WaypointManager.Waypoint> remoteSnapshot, List<WaypointManager.Waypoint> merged) {
   }

   public static enum SyncStatus {
      DISABLED,
      READ_ONLY,
      SYNCING,
      OK,
      ERROR;
   }

   public record Waypoint(String id, String name, double x, double y, double z, int color, boolean shared) {
      public boolean temporary() {
         return this.id.startsWith("temp-");
      }

      public String initial() {
         return WaypointPrefs.symbol(this.id, this.name);
      }
   }
}
