package dev.aell.voxymapaddon.client.map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

public final class WaypointImport {
   private static final int MAX_DEPTH = 5;
   private static final long MAX_FILE_BYTES = 4194304L;

   private WaypointImport() {
   }

   public static CompletableFuture<List<WaypointImport.Found>> scan(Path gameDirectory) {
      return CompletableFuture.supplyAsync(() -> {
         List<WaypointImport.Found> found = new ArrayList<>();
         scanXaero(gameDirectory.resolve("xaero").resolve("minimap"), found);
         scanXaero(gameDirectory.resolve("XaeroWaypoints"), found);
         scanJourneyMap(gameDirectory.resolve("journeymap").resolve("data"), found);
         found.removeIf(entry -> entry.waypoints().isEmpty());
         return found;
      });
   }

   public static WaypointImport.Result importInto(String worldId, List<WaypointImport.Candidate> candidates, double defaultY) {
      List<WaypointManager.Waypoint> existing = WaypointManager.forWorld(worldId);
      int imported = 0;
      int skipped = 0;

      for (WaypointImport.Candidate candidate : candidates) {
         double y = candidate.y() == null ? defaultY : candidate.y().intValue();
         if (alreadyThere(existing, candidate)) {
            skipped++;
         } else {
            WaypointManager.Waypoint added = WaypointManager.add(
               worldId, candidate.name(), candidate.x() + 0.5, y, candidate.z() + 0.5, candidate.color(), false
            );
            if (added == null) {
               skipped++;
            } else {
               if (candidate.symbol() != null && !candidate.symbol().equals(WaypointText.initial(candidate.name()))) {
                  WaypointPrefs.setSymbol(added.id(), candidate.symbol());
               }

               if (candidate.disabled()) {
                  WaypointPrefs.setDisplay(added.id(), WaypointDisplay.HIDDEN);
               }

               imported++;
            }
         }
      }

      return new WaypointImport.Result(imported, skipped);
   }

   static boolean alreadyThere(List<WaypointManager.Waypoint> existing, WaypointImport.Candidate candidate) {
      for (WaypointManager.Waypoint waypoint : existing) {
         if (waypoint.name().equals(candidate.name()) && (int)Math.floor(waypoint.x()) == candidate.x() && (int)Math.floor(waypoint.z()) == candidate.z()) {
            return true;
         }
      }

      return false;
   }

   private static void scanXaero(Path root, List<WaypointImport.Found> found) {
      if (Files.isDirectory(root)) {
         try (Stream<Path> files = Files.walk(root, 5)) {
            for (Path file : files.filter(WaypointImport::isXaeroFile).sorted().toList()) {
               Path dimensionFolder = file.getParent();
               Path worldFolder = dimensionFolder == null ? null : dimensionFolder.getParent();
               if (worldFolder != null) {
                  // один битый файл не должен обрывать весь обход
                  try {
                     List<WaypointImport.Candidate> waypoints = parseXaero(readLines(file));
                     found.add(
                        new WaypointImport.Found(
                           WaypointImport.Source.XAERO,
                           worldFolder.getFileName().toString(),
                           xaeroSetName(file),
                           xaeroDimension(dimensionFolder.getFileName().toString()),
                           waypoints
                        )
                     );
                  } catch (RuntimeException | IOException e) {
                     VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read Xaero waypoints from {}", file, e);
                  }
               }
            }
         } catch (RuntimeException | IOException var10) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Could not scan Xaero waypoints in {}", root, var10);
         }
      }
   }

   private static boolean isXaeroFile(Path file) {
      String name = file.getFileName().toString();
      return name.startsWith("mw") && name.endsWith(".txt") && Files.isRegularFile(file) && small(file);
   }

   private static void scanJourneyMap(Path root, List<WaypointImport.Found> found) {
      if (Files.isDirectory(root)) {
         try (Stream<Path> files = Files.walk(root, 5)) {
            Map<String, Map<WaypointText.Dimension, List<WaypointImport.Candidate>>> byWorld = new LinkedHashMap<>();

            for (Path file : files.filter(WaypointImport::isJourneyMapFile).sorted().toList()) {
               Path waypointsFolder = file.getParent();
               Path worldFolder = waypointsFolder == null ? null : waypointsFolder.getParent();
               if (worldFolder != null) {
                  Map<WaypointText.Dimension, List<WaypointImport.Candidate>> byDimension = byWorld.computeIfAbsent(
                     worldFolder.getFileName().toString(), key -> new LinkedHashMap<>()
                  );

                  try {
                     parseJourneyMap(Files.readString(file, StandardCharsets.UTF_8), byDimension);
                  } catch (RuntimeException | IOException var11) {
                     VoxyMapClient.LOGGER.debug("[VoxyMap] Skipped JourneyMap file {}", file, var11);
                  }
               }
            }

            byWorld.forEach(
               (world, byDimensionx) -> byDimensionx.forEach(
                  (dimension, waypoints) -> found.add(new WaypointImport.Found(WaypointImport.Source.JOURNEYMAP, world, "", dimension, List.copyOf(waypoints)))
               )
            );
         } catch (RuntimeException | IOException var13) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Could not scan JourneyMap waypoints in {}", root, var13);
         }
      }
   }

   private static boolean isJourneyMapFile(Path file) {
      Path parent = file.getParent();
      return file.getFileName().toString().endsWith(".json")
         && parent != null
         && parent.getFileName().toString().equalsIgnoreCase("waypoints")
         && Files.isRegularFile(file)
         && small(file);
   }

   private static boolean small(Path file) {
      try {
         return Files.size(file) <= 4194304L;
      } catch (IOException var2) {
         return false;
      }
   }

   private static List<String> readLines(Path file) throws IOException {
      return Files.readAllLines(file, StandardCharsets.UTF_8);
   }

   static String xaeroSetName(Path file) {
      String name = file.getFileName().toString();
      String stem = name.substring(0, name.length() - ".txt".length());
      int dollar = stem.indexOf(36);
      int underscore = stem.lastIndexOf(95);
      if (dollar < 0) {
         return "";
      } else {
         String set = underscore > dollar ? stem.substring(dollar + 1, underscore) : stem.substring(dollar + 1);
         return "default".equals(set) ? "" : set;
      }
   }

   static WaypointText.Dimension xaeroDimension(String folder) {
      String lower = folder.toLowerCase(Locale.ROOT);
      if (lower.contains("nether") || lower.endsWith("%-1")) {
         return WaypointText.Dimension.NETHER;
      } else {
         return !lower.contains("the_end") && !lower.contains("end") && !lower.endsWith("%1") ? WaypointText.Dimension.OVERWORLD : WaypointText.Dimension.END;
      }
   }

   static List<WaypointImport.Candidate> parseXaero(List<String> lines) {
      List<WaypointImport.Candidate> waypoints = new ArrayList<>();

      for (String line : lines) {
         if (line.startsWith("waypoint:")) {
            String[] parts = line.split(":", -1);
            if (parts.length >= 9) {
               try {
                  String name = WaypointText.cleanName(parts[1].replace("^col^", ":").replace("§§", ":"));
                  if (!name.isEmpty() && !"1".equals(parts[8])) {
                     int x = Integer.parseInt(parts[3]);
                     Integer y = "~".equals(parts[4]) ? null : Integer.parseInt(parts[4]);
                     int z = Integer.parseInt(parts[5]);
                     int color = WaypointText.chatColorArgb(Integer.parseInt(parts[6]));
                     boolean disabled = "true".equals(parts[7]);
                     waypoints.add(new WaypointImport.Candidate(name, WaypointText.cleanSymbol(parts[2]), x, y, z, color, disabled));
                  }
               } catch (NumberFormatException var11) {
               }
            }
         }
      }

      return waypoints;
   }

   static void parseJourneyMap(String json, Map<WaypointText.Dimension, List<WaypointImport.Candidate>> into) {
      JsonElement root = JsonParser.parseString(json);
      List<JsonObject> objects = new ArrayList<>();
      collectWaypointObjects(root, objects, 0);

      for (JsonObject object : objects) {
         WaypointImport.Candidate candidate = journeyMapCandidate(object);
         if (candidate != null) {
            for (WaypointText.Dimension dimension : journeyMapDimensions(object)) {
               into.computeIfAbsent(dimension, key -> new ArrayList<>()).add(candidate);
            }
         }
      }
   }

   private static void collectWaypointObjects(JsonElement element, List<JsonObject> into, int depth) {
      if (depth <= 4 && element != null) {
         if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
               collectWaypointObjects(child, into, depth + 1);
            }
         } else if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("x") && object.has("z") && object.has("name")) {
               into.add(object);
               return;
            }

            for (Entry<String, JsonElement> entry : object.entrySet()) {
               collectWaypointObjects(entry.getValue(), into, depth + 1);
            }
         }
      }
   }

   private static WaypointImport.Candidate journeyMapCandidate(JsonObject object) {
      try {
         String name = WaypointText.cleanName(object.get("name").getAsString());
         if (!name.isEmpty() && !"Death".equalsIgnoreCase(stringOrNull(object, "type"))) {
            int x = (int)Math.floor(object.get("x").getAsDouble());
            Integer y = object.has("y") ? (int)Math.floor(object.get("y").getAsDouble()) : null;
            int z = (int)Math.floor(object.get("z").getAsDouble());
            int color;
            if (object.has("color")) {
               color = 0xFF000000 | object.get("color").getAsInt();
            } else if (object.has("r") && object.has("g") && object.has("b")) {
               color = 0xFF000000 | (object.get("r").getAsInt() & 0xFF) << 16 | (object.get("g").getAsInt() & 0xFF) << 8 | object.get("b").getAsInt() & 0xFF;
            } else {
               color = WaypointCodec.PALETTE[0];
            }

            boolean disabled = object.has("enable") && !object.get("enable").getAsBoolean();
            return new WaypointImport.Candidate(name, null, x, y, z, color, disabled);
         } else {
            return null;
         }
      } catch (RuntimeException var7) {
         return null;
      }
   }

   private static List<WaypointText.Dimension> journeyMapDimensions(JsonObject object) {
      List<WaypointText.Dimension> dimensions = new ArrayList<>();
      JsonElement value = object.has("dimensions") ? object.get("dimensions") : (object.has("dimension") ? object.get("dimension") : null);
      if (value == null) {
         dimensions.add(WaypointText.Dimension.OVERWORLD);
         return dimensions;
      } else {
         JsonArray array = new JsonArray();
         if (value.isJsonArray()) {
            array = value.getAsJsonArray();
         } else {
            array.add(value);
         }

         for (JsonElement element : array) {
            WaypointText.Dimension dimension = journeyMapDimension(element);
            if (dimension != null && !dimensions.contains(dimension)) {
               dimensions.add(dimension);
            }
         }

         if (dimensions.isEmpty()) {
            dimensions.add(WaypointText.Dimension.OVERWORLD);
         }

         return dimensions;
      }
   }

   private static WaypointText.Dimension journeyMapDimension(JsonElement element) {
      if (!element.isJsonPrimitive()) {
         return null;
      } else {
         String text = element.getAsString().toLowerCase(Locale.ROOT);

         return switch (text) {
            case "0", "minecraft:overworld", "overworld" -> WaypointText.Dimension.OVERWORLD;
            case "-1", "minecraft:the_nether", "the_nether", "nether" -> WaypointText.Dimension.NETHER;
            case "1", "minecraft:the_end", "the_end", "end" -> WaypointText.Dimension.END;
            default -> null;
         };
      }
   }

   private static String stringOrNull(JsonObject object, String key) {
      JsonElement value = object.get(key);
      return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
   }

   public static List<WaypointImport.Found> rank(List<WaypointImport.Found> found, String serverAddress, WaypointText.Dimension here) {
      String needle = serverAddress == null ? null : serverAddress.toLowerCase(Locale.ROOT).replace(':', '_');
      List<WaypointImport.Found> sorted = new ArrayList<>(found);
      sorted.sort(
         Comparator.<WaypointImport.Found>comparingInt(entry -> entry.dimension() == here ? 0 : 1)
            .thenComparingInt(entry -> needle != null && entry.world().toLowerCase(Locale.ROOT).replace((char)58, (char)95).contains(needle) ? 0 : 1)
            .thenComparing(WaypointImport.Found::world, String.CASE_INSENSITIVE_ORDER)
      );
      return sorted;
   }

   public record Candidate(String name, String symbol, int x, Integer y, int z, int color, boolean disabled) {
   }

   public record Found(WaypointImport.Source source, String world, String set, WaypointText.Dimension dimension, List<WaypointImport.Candidate> waypoints) {
   }

   public record Result(int imported, int skipped) {
   }

   public static enum Source {
      XAERO,
      JOURNEYMAP;
   }
}
