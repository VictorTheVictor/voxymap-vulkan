package dev.aell.voxymapaddon.client.objects;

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
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;

/** Map objects of every world (config/voxymapaddon-objects.json). Main thread only. */
public final class MapObjectStore {
   private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon-objects.json");
   private static final Path TEMP = FILE.resolveSibling(FILE.getFileName() + ".tmp");
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final List<MapObject> OBJECTS = new ArrayList<>();
   private static boolean loaded;

   private MapObjectStore() {
   }

   private static void ensureLoaded() {
      if (loaded) {
         return;
      }
      loaded = true;
      if (!Files.isRegularFile(FILE)) {
         return;
      }
      try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
         List<MapObject> read = GSON.fromJson(reader, new TypeToken<List<MapObject>>() {
         }.getType());
         if (read != null) {
            for (MapObject object : read) {
               if (object != null && object.id != null && object.worldId != null) {
                  OBJECTS.add(object);
               }
            }
         }
      } catch (IOException | RuntimeException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read map objects", e);
      }
   }

   private static void save() {
      try {
         try (Writer writer = Files.newBufferedWriter(TEMP, StandardCharsets.UTF_8)) {
            GSON.toJson(OBJECTS, writer);
         }
         Files.move(TEMP, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (IOException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not save map objects", e);
      }
   }

   public static List<MapObject> forWorld(String worldId) {
      ensureLoaded();
      List<MapObject> out = new ArrayList<>();
      for (MapObject object : OBJECTS) {
         if (object.worldId.equals(worldId)) {
            out.add(object);
         }
      }
      return out;
   }

   public static MapObject get(String id) {
      ensureLoaded();
      for (MapObject object : OBJECTS) {
         if (object.id.equals(id)) {
            return object;
         }
      }
      return null;
   }

   /** Objects that are directly part of {@code parentId}. */
   public static List<MapObject> children(String parentId) {
      ensureLoaded();
      List<MapObject> out = new ArrayList<>();
      for (MapObject object : OBJECTS) {
         if (parentId.equals(object.parentId)) {
            out.add(object);
         }
      }
      return out;
   }

   /** Stores a new object built by the form (id is assigned here). */
   public static MapObject add(String worldId, MapObject values) {
      ensureLoaded();
      MapObject object = values.copy();
      object.id = UUID.randomUUID().toString();
      object.worldId = worldId;
      OBJECTS.add(object);
      save();
      return object;
   }

   /** Writes edited values back; a parent that would put the object inside itself is refused. */
   public static void update(MapObject object, MapObject values) {
      ensureLoaded();
      String parentId = values.parentId;
      // never inside itself or one of its own parts
      if (parentId != null && (parentId.equals(object.id) || isWithin(parentId, object.id))) {
         parentId = object.parentId;
      }
      object.takeValues(values);
      object.parentId = parentId;
      save();
   }

   /** Whether {@code id} is {@code ancestor} or lies (at any depth) inside it. */
   public static boolean isWithin(String id, String ancestor) {
      MapObject at = get(id);
      for (int guard = 0; at != null && guard < 64; guard++) {
         if (at.id.equals(ancestor)) {
            return true;
         }
         at = at.parentId == null ? null : get(at.parentId);
      }
      return false;
   }

   /** Removes an object; its parts move up to its own parent. */
   public static void remove(MapObject object) {
      ensureLoaded();
      for (MapObject child : children(object.id)) {
         child.parentId = object.parentId;
      }
      OBJECTS.remove(object);
      save();
   }
}
