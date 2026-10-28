package dev.aell.voxymapaddon.client.shapes;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Журнал нарисованных фигур: id меток по фигурам, чтобы убрать ровно их одной кнопкой
 * и не тронуть чужие метки (config/voxymap-shapes.json).
 */
public final class ShapeStore {
   private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon-shapes.json");
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final ShapeStore INSTANCE = new ShapeStore();
   private final List<ShapeRecord> records = new ArrayList<>();
   private boolean loaded;

   private ShapeStore() {
   }

   public static ShapeStore get() {
      if (!INSTANCE.loaded) {
         INSTANCE.load();
      }

      return INSTANCE;
   }

   private void load() {
      this.loaded = true;
      if (!Files.isRegularFile(FILE)) {
         return;
      }

      try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
         List<ShapeRecord> read = GSON.fromJson(reader, new TypeToken<List<ShapeRecord>>() {
         }.getType());
         if (read != null) {
            this.records.addAll(read);
         }
      } catch (IOException | RuntimeException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read shapes journal", e);
      }
   }

   private void save() {
      try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
         GSON.toJson(this.records, writer);
      } catch (IOException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not save shapes journal", e);
      }
   }

   public void add(ShapeRecord record) {
      this.records.add(record);
      this.save();
   }

   public List<ShapeRecord> forWorld(String worldId) {
      List<ShapeRecord> out = new ArrayList<>();
      for (ShapeRecord r : this.records) {
         if (worldId != null && worldId.equals(r.worldId)) {
            out.add(r);
         }
      }

      return out;
   }

   /** Убирает фигуру и её метки; возвращает число убранных меток. */
   public int remove(ShapeRecord record) {
      int removed = WaypointManager.removeAll(record.worldId, record.waypointIds);
      this.records.remove(record);
      this.save();
      return removed;
   }

   public int removeAll(String worldId) {
      int total = 0;
      for (ShapeRecord r : this.forWorld(worldId)) {
         total += WaypointManager.removeAll(r.worldId, r.waypointIds);
         this.records.remove(r);
      }

      this.save();
      return total;
   }
}
