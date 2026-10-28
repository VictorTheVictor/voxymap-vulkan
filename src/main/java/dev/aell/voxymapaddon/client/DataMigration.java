package dev.aell.voxymapaddon.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Данные прежнего имени (VoxyMap Bobby) под новым именем (VoxyMap Addon): настройки и метки config/voxymap*.{properties,json}
 * копируются в config/voxymapaddon*, если новых ещё нет (старые остаются); папка карты voxymap/ в каталоге игры
 * переименовывается в voxymapaddon/ — мгновенно, без копирования кэша. Если стоит оригинальный VoxyMap, его папку не трогаем.
 */
public final class DataMigration {
   private static final String OLD = "voxymap";
   private static final String NEW = "voxymapaddon";

   private DataMigration() {
   }

   /**
    * Один раз: «Добавить метку» прежде стояла на B по умолчанию, теперь без клавиши. У тех, кто уже запускал прежнюю
    * сборку, B записана в настройки игры как своя привязка — снимаем её, если там именно B. Отметка — файл в config.
    */
   public static void unbindOldWaypointKey(net.minecraft.client.Minecraft mc, net.minecraft.client.KeyMapping addWaypoint) {
      Path marker = FabricLoader.getInstance().getConfigDir().resolve(NEW + "-keys.migrated");
      if (Files.exists(marker)) {
         return;
      }

      if (addWaypoint.saveString().equals("key.keyboard.b")) {
         addWaypoint.setKey(com.mojang.blaze3d.platform.InputConstants.UNKNOWN);
         net.minecraft.client.KeyMapping.resetMapping();
         mc.options.save();
         VoxyMapClient.LOGGER.info("[VoxyMap] Add-waypoint key B from the previous build unbound (now unbound by default)");
      }

      try {
         Files.writeString(marker, "1\n");
      } catch (IOException ignored) {
      }
   }

   public static void run() {
      FabricLoader loader = FabricLoader.getInstance();
      Path config = loader.getConfigDir();
      List<Path> files;
      try (Stream<Path> list = Files.list(config)) {
         files = list.toList();
      } catch (IOException e) {
         files = List.of();
      }

      for (Path p : files) {
         String name = p.getFileName().toString();
         boolean ours = name.startsWith(OLD) && !name.startsWith(NEW) && (name.startsWith(OLD + ".") || name.startsWith(OLD + "-"));
         if (!ours || !Files.isRegularFile(p) || !(name.contains(".properties") || name.endsWith(".json"))) {
            continue;
         }

         Path target = config.resolve(NEW + name.substring(OLD.length()));
         if (!Files.exists(target)) {
            try {
               Files.copy(p, target);
               VoxyMapClient.LOGGER.info("[VoxyMap Addon] Settings carried over: {} -> {}", name, target.getFileName());
            } catch (IOException e) {
               VoxyMapClient.LOGGER.warn("[VoxyMap Addon] Could not carry over {}", name, e);
            }
         }
      }

      Path game = loader.getGameDir();
      Path oldDir = game.resolve(OLD);
      Path newDir = game.resolve(NEW);
      if (Files.isDirectory(oldDir) && !Files.exists(newDir) && !loader.isModLoaded(OLD)) {
         try {
            Files.move(oldDir, newDir);
            VoxyMapClient.LOGGER.info("[VoxyMap Addon] Map data folder renamed: voxymap/ -> voxymapaddon/");
         } catch (IOException e) {
            VoxyMapClient.LOGGER.warn("[VoxyMap Addon] Could not rename the map data folder", e);
         }
      }
   }
}
