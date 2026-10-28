package dev.aell.voxymapaddon.client.bobby;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Файлы регионов самого сохранения в одиночной игре. Bobby там ничего не пишет, а чанки, созданные заранее (Chunky и
 * подобными) или пройденные давно, лежат только в сохранении — 2D-карта и список измерений читают их отсюда.
 */
public final class SaveRegions {
   private SaveRegions() {
   }

   /** Папка region измерения key в открытом одиночном мире или null (сервер, другой мир, нет папки). */
   public static Path regionDir(WorldKey key) {
      Path root = root(key);
      if (root == null) {
         return null;
      }

      Path dir = DimensionType.getStorageFolder(ResourceKey.create(Registries.DIMENSION, key.dimension()), root).resolve("region");
      return Files.isDirectory(dir) ? dir : null;
   }

   /** Все измерения открытого одиночного мира с папкой region (для мира here); пусто, если это не одиночная игра. */
   public static Map<Identifier, Path> dimensions(WorldKey here) {
      Map<Identifier, Path> out = new LinkedHashMap<>();
      Path root = root(here);
      if (root == null) {
         return out;
      }

      Path dims = root.resolve("dimensions");
      if (!Files.isDirectory(dims)) {
         return out;
      }

      try (Stream<Path> namespaces = Files.list(dims)) {
         for (Path ns : (Iterable<Path>)namespaces::iterator) {
            if (!Files.isDirectory(ns)) {
               continue;
            }

            try (Stream<Path> paths = Files.list(ns)) {
               for (Path dim : (Iterable<Path>)paths::iterator) {
                  Identifier id = Identifier.tryParse(ns.getFileName() + ":" + dim.getFileName());
                  if (id == null) {
                     continue;
                  }

                  Path region = regionDir(new WorldKey(here.server(), here.host(), here.seedHash(), id));
                  if (region != null) {
                     out.put(id, region);
                  }
               }
            }
         }
      } catch (IOException ignored) {
      }

      return out;
   }

   /** Корень сохранения, если key — этот одиночный мир (то же имя и тот же сид). */
   private static Path root(WorldKey key) {
      Minecraft mc = Minecraft.getInstance();
      MinecraftServer server = mc.getSingleplayerServer();
      var level = mc.level;
      if (server == null || level == null) {
         return null;
      }

      if (!key.server().equals(server.getWorldData().getLevelName()) || key.seedHash() != WorldKey.seedHash(level)) {
         return null;
      }

      return server.getWorldPath(LevelResource.ROOT);
   }
}
