package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.api.FabricLoader;

public final class WaypointPrefs {
   public static final int MAX_SYMBOL_LENGTH = 2;
   /** Метки с таким id временные: их настройки на диск не возвращаем. */
   private static final String TEMPORARY_ID_PREFIX = ".temp-";
   private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon-waypoint-prefs.properties");
   private static final Path BACKUP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".bak");
   private static final Path TEMP_PATH = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".tmp");
   private static final String LEGACY_HIDDEN_PREFIX = "hidden.";
   private static final String DISPLAY_PREFIX = "display.";
   private static final String SYMBOL_PREFIX = "symbol.";
   private static final Map<String, WaypointDisplay> DISPLAYS = new ConcurrentHashMap<>();
   private static final Map<String, String> SYMBOLS = new ConcurrentHashMap<>();
   private static volatile boolean loaded;
   private static volatile int version;

   private WaypointPrefs() {
   }

   public static WaypointDisplay display(String id) {
      load();
      return id == null ? WaypointDisplay.EVERYWHERE : DISPLAYS.getOrDefault(id, WaypointDisplay.EVERYWHERE);
   }

   public static boolean shownOn(String id, WaypointDisplay.Surface surface) {
      return display(id).shows(surface);
   }

   public static boolean hidden(String id) {
      return display(id) == WaypointDisplay.HIDDEN;
   }

   public static void setDisplay(String id, WaypointDisplay display) {
      load();
      if (id != null) {
         WaypointDisplay target = display == null ? WaypointDisplay.EVERYWHERE : display;
         WaypointDisplay previous = target == WaypointDisplay.EVERYWHERE ? DISPLAYS.remove(id) : DISPLAYS.put(id, target);
         if ((previous == null ? WaypointDisplay.EVERYWHERE : previous) != target) {
            save();
         }
      }
   }

   public static String customSymbol(String id) {
      load();
      return id == null ? null : SYMBOLS.get(id);
   }

   public static String symbol(String id, String name) {
      String custom = customSymbol(id);
      return custom != null ? custom : WaypointText.initial(name);
   }

   public static void setSymbol(String id, String symbol) {
      load();
      if (id != null) {
         String cleaned = WaypointText.cleanSymbol(symbol);
         String previous = cleaned == null ? SYMBOLS.remove(id) : SYMBOLS.put(id, cleaned);
         if (!Objects.equals(previous, cleaned)) {
            save();
         }
      }
   }

   /** Назначает символы многим меткам за одно сохранение. */
   public static void setSymbols(Map<String, String> symbols) {
      load();
      boolean changed = false;
      for (Map.Entry<String, String> e : symbols.entrySet()) {
         String cleaned = WaypointText.cleanSymbol(e.getValue());
         if (e.getKey() != null && cleaned != null && !cleaned.equals(SYMBOLS.put(e.getKey(), cleaned))) {
            changed = true;
         }
      }

      if (changed) {
         save();
      }
   }

   public static void forgetAll(java.util.Collection<String> ids) {
      load();
      boolean changed = false;
      for (String id : ids) {
         changed |= DISPLAYS.remove(id) != null;
         changed |= SYMBOLS.remove(id) != null;
      }

      if (changed) {
         save();
      }
   }

   public static void forget(String id) {
      load();
      if (id != null) {
         boolean changed = DISPLAYS.remove(id) != null;
         changed |= SYMBOLS.remove(id) != null;
         if (changed) {
            save();
         }
      }
   }

   private static void load() {
      if (!loaded) {
         synchronized (WaypointPrefs.class) {
            if (!loaded) {
               Properties properties = AtomicPropertiesWriter.looksTruncated(CONFIG_PATH) ? null : read(CONFIG_PATH);
               if (properties == null) {
                  properties = read(BACKUP_PATH);
               }

               if (properties != null) {
                  for (String key : properties.stringPropertyNames()) {
                     String value = properties.getProperty(key);
                     if (key.contains(TEMPORARY_ID_PREFIX)) {
                        continue;
                     }

                     if (key.startsWith("hidden.") && "true".equals(value)) {
                        DISPLAYS.putIfAbsent(key.substring("hidden.".length()), WaypointDisplay.HIDDEN);
                     } else if (key.startsWith("display.")) {
                        WaypointDisplay display = WaypointDisplay.parse(value);
                        if (display != null && display != WaypointDisplay.EVERYWHERE) {
                           DISPLAYS.put(key.substring("display.".length()), display);
                        }
                     } else if (key.startsWith("symbol.")) {
                        String symbol = WaypointText.cleanSymbol(value);
                        if (symbol != null) {
                           SYMBOLS.put(key.substring("symbol.".length()), symbol);
                        }
                     }
                  }
               }

               loaded = true;
            }
         }
      }
   }

   public static void preload() {
      load();
   }

   public static int version() {
      return version;
   }

   private static void save() {
      version++;
      Properties properties = new Properties();
      DISPLAYS.forEach((id, display) -> properties.setProperty("display." + id, display.key()));
      SYMBOLS.forEach((id, symbol) -> properties.setProperty("symbol." + id, symbol));
      AtomicPropertiesWriter.save(CONFIG_PATH, BACKUP_PATH, TEMP_PATH, properties, "VoxyMap waypoint display settings");
   }

   private static Properties read(Path path) {
      if (!Files.exists(path)) {
         return null;
      } else {
         Properties properties = new Properties();

         try {
            Properties var3;
            try (Reader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
               properties.load(reader);
               var3 = properties;
            }

            return var3;
         } catch (IllegalArgumentException | IOException var7) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read waypoint display settings from {}", path, var7);
            return null;
         }
      }
   }
}
