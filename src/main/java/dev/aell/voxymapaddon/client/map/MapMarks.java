package dev.aell.voxymapaddon.client.map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleBinaryOperator;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

/**
 * Разметка карт для мап-артов: группа из 4 меток по углам зоны (одна клетка ванильной карты или прямоугольник клеток).
 * Метки — обычные метки мира (видны на карте и миникарте), но в мире вместо луча и подписи рисуется голограмма блока,
 * на котором метка стоит (MapMarkRenderer). Журнал групп — config/voxymapaddon-mapmarks.json, чтобы группа убиралась
 * целиком и не трогала чужие метки.
 */
public final class MapMarks {
   private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon-mapmarks.json");
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final String[] CORNERS = {"nw", "ne", "se", "sw"};
   public static final int COLOR = 0xFFE0B341;
   private static final List<Group> GROUPS = new ArrayList<>();
   /** id метки → группа (пересобирается при любом изменении). */
   private static final Map<String, Group> BY_MARK = new HashMap<>();
   private static boolean loaded;

   private MapMarks() {
   }

   /** Группа разметки: зона в блоках [x0, x1) × [z0, z1) и id её меток. */
   public static final class Group {
      public String id;
      public String worldId;
      public String name;
      public int x0;
      public int z0;
      public int x1;
      public int z1;
      public long createdAt;
      public List<String> waypointIds = new ArrayList<>();

      public double centerX() {
         return (this.x0 + this.x1) / 2.0;
      }

      public double centerZ() {
         return (this.z0 + this.z1) / 2.0;
      }
   }

   // ------------------------------------------------------------------ цвет: золото с пастельным мерцанием

   private static final int PASTEL = 0xFFF7E6B0;
   private static final double PULSE_SECONDS = 2.4;

   /** 0…1 по синусу (период 2.4 с); без мерцания — середина. */
   public static float pulse() {
      if (!VoxyMapSettings.mapSelectShimmer()) {
         return 0.5F;
      }

      double t = (System.nanoTime() / 1.0E9) % PULSE_SECONDS / PULSE_SECONDS;
      return (float)(0.5 + 0.5 * Math.sin(t * Math.PI * 2.0));
   }

   /** Акцент разметки: золото, едва заметно уходящее в пастельный кремовый, с альфой alpha (0…1). */
   public static int tint(float alpha) {
      float k = pulse() * 0.55F;
      int r = Math.round(((COLOR >> 16) & 0xFF) * (1 - k) + ((PASTEL >> 16) & 0xFF) * k);
      int gg = Math.round(((COLOR >> 8) & 0xFF) * (1 - k) + ((PASTEL >> 8) & 0xFF) * k);
      int b = Math.round((COLOR & 0xFF) * (1 - k) + (PASTEL & 0xFF) * k);
      int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
      return a << 24 | r << 16 | gg << 8 | b;
   }

   // ------------------------------------------------------------------ клетки ванильных карт

   /** Сторона карты текущего масштаба сетки. */
   public static int side() {
      return VoxyMapSettings.mapGridScale().blocks();
   }

   /** Номер клетки карты по координате: край клетки i — i·side − 64 (как центр карты при создании в игре). */
   public static int cellIndex(double coord, int side) {
      return Math.floorDiv((int)Math.floor(coord) + 64, side);
   }

   public static int cellMin(int index, int side) {
      return index * side - 64;
   }

   // ------------------------------------------------------------------ журнал

   public static synchronized List<Group> forWorld(String worldId) {
      load();
      List<Group> out = new ArrayList<>();
      for (Group group : GROUPS) {
         if (worldId != null && worldId.equals(group.worldId)) {
            out.add(group);
         }
      }

      return out;
   }

   public static synchronized Group find(String worldId, int x0, int z0, int x1, int z1) {
      for (Group group : forWorld(worldId)) {
         if (group.x0 == x0 && group.z0 == z0 && group.x1 == x1 && group.z1 == z1) {
            return group;
         }
      }

      return null;
   }

   public static synchronized Group byId(String id) {
      load();
      for (Group group : GROUPS) {
         if (group.id.equals(id)) {
            return group;
         }
      }

      return null;
   }

   /** Метка из группы разметки (у неё вместо луча — голограмма блока). */
   public static synchronized boolean isMark(String waypointId) {
      load();
      return BY_MARK.containsKey(waypointId);
   }

   /**
    * Ставит 4 метки по углам зоны [x0, x1) × [z0, z1) — на угловые блоки, высота по 2D-карте (top), иначе fallbackY.
    * Возвращает группу или null, если мира нет.
    */
   public static synchronized Group create(String worldId, int x0, int z0, int x1, int z1, DoubleBinaryOperator top, double fallbackY) {
      load();
      if (worldId == null || x1 <= x0 || z1 <= z0) {
         return null;
      }

      int number = 1;
      for (Group group : forWorld(worldId)) {
         number = Math.max(number, numberOf(group) + 1);
      }

      int side = side();
      int cellsX = Math.max(1, (x1 - x0) / side);
      int cellsZ = Math.max(1, (z1 - z0) / side);
      String name = cellsX * cellsZ == 1
         ? Component.translatable("screen.voxymapaddon.mapmark.name", number).getString()
         : Component.translatable("screen.voxymapaddon.mapmark.name_many", number, cellsX, cellsZ).getString();
      int[][] at = {{x0, z0}, {x1 - 1, z0}, {x1 - 1, z1 - 1}, {x0, z1 - 1}};
      List<WaypointManager.Spec> specs = new ArrayList<>(4);
      for (int i = 0; i < 4; i++) {
         double y = top.applyAsDouble(at[i][0] + 0.5, at[i][1] + 0.5);
         String corner = Component.translatable("screen.voxymapaddon.mapmark.corner." + CORNERS[i]).getString();
         specs.add(new WaypointManager.Spec(name + " " + corner, at[i][0] + 0.5, Double.isNaN(y) ? fallbackY : y, at[i][1] + 0.5, COLOR));
      }

      Group group = new Group();
      group.id = UUID.randomUUID().toString();
      group.worldId = worldId;
      group.name = name;
      group.x0 = x0;
      group.z0 = z0;
      group.x1 = x1;
      group.z1 = z1;
      group.createdAt = System.currentTimeMillis();
      for (WaypointManager.Waypoint w : WaypointManager.addAll(worldId, specs)) {
         group.waypointIds.add(w.id());
      }

      GROUPS.add(group);
      reindex();
      save();
      return group;
   }

   /** Убирает группу и её метки; возвращает число убранных меток. */
   public static synchronized int remove(Group group) {
      load();
      int removed = WaypointManager.removeAll(group.worldId, group.waypointIds);
      GROUPS.remove(group);
      reindex();
      save();
      return removed;
   }

   public static synchronized int removeAll(String worldId) {
      int total = 0;
      for (Group group : forWorld(worldId)) {
         total += WaypointManager.removeAll(group.worldId, group.waypointIds);
         GROUPS.remove(group);
      }

      reindex();
      save();
      return total;
   }

   private static int numberOf(Group group) {
      // номер — первое число в имени («Карта 3», «Карты 3 (2×2)»)
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(group.name == null ? "" : group.name);
      return m.find() ? Integer.parseInt(m.group()) : 0;
   }

   private static void load() {
      if (loaded) {
         return;
      }

      loaded = true;
      if (Files.isRegularFile(FILE)) {
         try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
            List<Group> read = GSON.fromJson(reader, new TypeToken<List<Group>>() {
            }.getType());
            if (read != null) {
               GROUPS.addAll(read);
            }
         } catch (IOException | RuntimeException e) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read map marks", e);
         }
      }

      reindex();
   }

   private static void reindex() {
      BY_MARK.clear();
      for (Group group : GROUPS) {
         for (String id : group.waypointIds) {
            BY_MARK.put(id, group);
         }
      }
   }

   private static void save() {
      try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
         GSON.toJson(GROUPS, writer);
      } catch (IOException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not save map marks", e);
      }
   }
}
