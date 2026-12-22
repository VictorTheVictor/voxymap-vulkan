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
   /** Keys of found objects the player deleted: never found again. */
   private static final java.util.Set<String> DISMISSED = new java.util.HashSet<>();

   /** File layout: the objects, and the dismissed keys. (Older files were a bare array of objects.) */
   private static final class Saved {
      List<MapObject> objects = new ArrayList<>();
      List<String> dismissed = new ArrayList<>();
   }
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
         com.google.gson.JsonElement root = com.google.gson.JsonParser.parseReader(reader);
         List<MapObject> read;
         if (root.isJsonArray()) {
            read = GSON.fromJson(root, new TypeToken<List<MapObject>>() {
            }.getType());
         } else {
            Saved saved = GSON.fromJson(root, Saved.class);
            read = saved == null ? null : saved.objects;
            if (saved != null && saved.dismissed != null) {
               DISMISSED.addAll(saved.dismissed);
            }
         }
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
            Saved saved = new Saved();
            saved.objects = OBJECTS;
            saved.dismissed = new ArrayList<>(DISMISSED);
            GSON.toJson(saved, writer);
         }
         Files.move(TEMP, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (IOException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not save map objects", e);
      }
   }

   /** Everything saved under one world id moved to another (see LegacyWorlds); how many places moved. */
   public static synchronized int moveWorld(String from, String to) {
      ensureLoaded();
      int moved = 0;
      for (MapObject object : OBJECTS) {
         if (from.equals(object.worldId)) {
            object.worldId = to;
            moved++;
         }
      }
      boolean dismissed = false;
      for (String entry : new ArrayList<>(DISMISSED)) {
         if (entry.startsWith(from + "|")) {
            DISMISSED.remove(entry);
            DISMISSED.add(to + entry.substring(from.length()));
            dismissed = true;
         }
      }
      if (moved > 0 || dismissed) {
         save();
      }
      return moved;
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

   /** Whether a found object with this key is already on the map or was deleted. */
   public static boolean known(String worldId, String key) {
      ensureLoaded();
      if (DISMISSED.contains(worldId + "|" + key)) {
         return true;
      }
      for (MapObject object : OBJECTS) {
         if (key.equals(object.key) && worldId.equals(object.worldId)) {
            return true;
         }
      }
      return false;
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

   /** Removes an object; its parts move up to its own parent. A found object stays gone. */
   public static void remove(MapObject object) {
      ensureLoaded();
      if (object.auto && object.key != null) {
         DISMISSED.add(object.worldId + "|" + object.key);
      }
      for (MapObject child : children(object.id)) {
         child.parentId = object.parentId;
      }
      OBJECTS.remove(object);
      save();
   }
}
