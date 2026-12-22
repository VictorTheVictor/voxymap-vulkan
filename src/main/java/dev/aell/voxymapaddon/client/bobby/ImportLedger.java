package dev.aell.voxymapaddon.client.bobby;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import net.minecraft.client.Minecraft;

/**
 * Учёт переданного в Voxy: по файлам (путь + время изменения) в voxymap/bobby-import-&lt;мир&gt;.txt, дописывается
 * после каждой порции. Старый учёт «время последнего импорта» (bobby-import.properties) читается как «всё,
 * что старше этого момента, уже передано».
 */
final class ImportLedger {
   private ImportLedger() {
   }

   /** v2: records written while Voxy dropped every 26.4 chunk (lowercase status) listed regions it never took in. */
   private static Path file(Minecraft mc, WorldId world) {
      return mc.gameDirectory.toPath().resolve("voxymapaddon").resolve("bobby-import-v2-" + world.getWorldId() + ".txt");
   }

   private static String key(BobbySource.RegionFile f) {
      return f.path().toString() + "\t" + f.modified();
   }

   /** Момент завершённого импорта по учёту прежнего формата, 0 — нет записи. */
   private static long legacySince(Minecraft mc, WorldId world) {
      Path legacy = mc.gameDirectory.toPath().resolve("voxymapaddon").resolve("bobby-import.properties");
      if (!Files.isRegularFile(legacy)) {
         return 0L;
      }

      Properties p = new Properties();
      try (var in = Files.newInputStream(legacy)) {
         p.load(in);
         if (p.getProperty(world.getWorldId()) == null) {
            return 0L;
         }

         return Files.getLastModifiedTime(legacy).toMillis();
      } catch (IOException e) {
         return 0L;
      }
   }

   /** Файлы, которые ещё не переданы в Voxy (или изменились после передачи). */
   static List<BobbySource.RegionFile> pending(Minecraft mc, WorldId world, Iterable<BobbySource.RegionFile> all) {
      Set<String> done = new HashSet<>();
      Path f = file(mc, world);
      if (Files.isRegularFile(f)) {
         try (BufferedReader reader = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
               done.add(line);
            }
         } catch (IOException ignored) {
         }
      }

      long legacy = legacySince(mc, world);
      List<BobbySource.RegionFile> result = new ArrayList<>();
      for (BobbySource.RegionFile region : all) {
         if (!done.contains(key(region)) && region.modified() > legacy) {
            result.add(region);
         }
      }

      return result;
   }

   static void record(Minecraft mc, WorldId world, List<BobbySource.RegionFile> files) {
      Path f = file(mc, world);
      try {
         Files.createDirectories(f.getParent());
         List<String> lines = new ArrayList<>(files.size());
         for (BobbySource.RegionFile region : files) {
            lines.add(key(region));
         }

         Files.write(f, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      } catch (IOException ignored) {
      }
   }
}
