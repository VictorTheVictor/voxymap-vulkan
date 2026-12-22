package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;

public final class WaypointSyncSettings {
   private static final Pattern VOXY_WORLD_ID = Pattern.compile("[0-9a-f]{32}");
   private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon-sync.properties");
   private static final Path BACKUP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".bak");
   private static final Path TEMP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".tmp");
   private static boolean loaded = false;
   private static final ConcurrentHashMap<String, WaypointSyncSettings.Config> byWorld = new ConcurrentHashMap<>();

   private WaypointSyncSettings() {
   }

   public static String address(String worldId) {
      load();
      if (!validWorldId(worldId)) {
         return null;
      } else {
         WaypointSyncSettings.Config config = byWorld.get(worldId);
         return config != null && !config.address().isBlank() ? config.address() : null;
      }
   }

   public static String password(String worldId) {
      load();
      if (!validWorldId(worldId)) {
         return null;
      } else {
         WaypointSyncSettings.Config config = byWorld.get(worldId);
         return config != null && !config.password().isBlank() ? config.password() : null;
      }
   }

   public static void setAddress(String worldId, String address) {
      load();
      if (validWorldId(worldId)) {
         String trimmed = address == null ? "" : address.trim();
         WaypointSyncSettings.Config current = byWorld.getOrDefault(worldId, new WaypointSyncSettings.Config("", ""));
         if (trimmed.isEmpty()) {
            byWorld.remove(worldId);
         } else {
            byWorld.put(worldId, new WaypointSyncSettings.Config(trimmed, current.password()));
         }

         save();
      }
   }

   public static void setPassword(String worldId, String password) {
      load();
      if (validWorldId(worldId)) {
         WaypointSyncSettings.Config current = byWorld.get(worldId);
         if (current != null && !current.address().isBlank()) {
            byWorld.put(worldId, new WaypointSyncSettings.Config(current.address(), password == null ? "" : password.trim()));
            save();
         }
      }
   }

   private static boolean validWorldId(String worldId) {
      return worldId != null && VOXY_WORLD_ID.matcher(worldId).matches();
   }

   public static void load() {
      if (!loaded) {
         loaded = true;
         Properties properties = AtomicPropertiesWriter.looksTruncated(CONFIG_PATH) ? null : readProperties(CONFIG_PATH);
         if (properties == null) {
            properties = readProperties(BACKUP_PATH);
            if (properties != null) {
               VoxyMapClient.LOGGER.warn("[VoxyMap] Loaded sync settings from backup after the primary file failed.");
            }
         }

         if (properties == null) {
            properties = new Properties();
         }

         byWorld.clear();

         for (String key : properties.stringPropertyNames()) {
            if (key.startsWith("sync.") && key.endsWith(".address")) {
               String worldId = key.substring("sync.".length(), key.length() - ".address".length());
               if (validWorldId(worldId)) {
                  String address = properties.getProperty(key, "");
                  if (!address.isBlank()) {
                     String password = properties.getProperty("sync." + worldId + ".password", "");
                     byWorld.put(worldId, new WaypointSyncSettings.Config(address, password));
                  }
               }
            }
         }
      }
   }

   /** Sync settings of one world id moved to another (see bobby.LegacyWorlds). */
   public static void moveWorld(String from, String to) {
      load();
      WaypointSyncSettings.Config config = byWorld.remove(from);
      if (config != null) {
         byWorld.putIfAbsent(to, config);
         save();
      }
   }

   public static void save() {
      Properties properties = new Properties();
      byWorld.forEach((worldId, config) -> {
         properties.setProperty("sync." + worldId + ".address", config.address());
         if (!config.password().isBlank()) {
            properties.setProperty("sync." + worldId + ".password", config.password());
         }
      });
      AtomicPropertiesWriter.save(CONFIG_PATH, BACKUP_PATH, TEMP_PATH, properties, "VoxyMap remote waypoint sync settings");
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
               VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read sync settings from {}", path, var8);
            }

            return null;
         }
      }
   }

   private record Config(String address, String password) {
   }
}
