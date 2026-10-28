package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.bobby.BobbySource;
import dev.aell.voxymapaddon.client.bobby.WorldKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/**
 * Какие карты есть у сервера: измерения текущего мира (обычный мир, Незер, Энд — всегда, даже без кэша) и измерения
 * других миров этого сервера, если у них есть кэш Bobby (второй обычный мир — другой хеш сида рядом в папке сервера).
 * Список пересматривается не чаще раза в 5 секунд.
 */
public final class MapWorlds {
   /** Другие миры сервера — не больше стольких (свежие сверху), иначе список растягивается старыми лобби. */
   private static final int OTHER_LIMIT = 8;
   private static final long RESCAN_NANOS = 5_000_000_000L;

   /** Карта измерения: ключ мира, подпись, есть ли кэш, текущее ли это измерение игрока. */
   public record Entry(WorldKey key, String label, String detail, int regions, boolean current) {
      public boolean hasData() {
         return this.regions > 0;
      }
   }

   private static volatile List<Entry> cached = List.of();
   private static volatile ClientLevel cachedFor;
   private static long scannedAt;
   private static boolean scanning;
   private static final java.util.concurrent.ExecutorService SCANNER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "VoxyMap worlds scan");
      t.setDaemon(true);
      return t;
   });

   private MapWorlds() {
   }

   /**
    * Список карт сервера из памяти; устаревший пересматривается в фоне (папки Bobby бывают на медленном диске — кадр не
    * ждёт). До первого пересмотра в новом мире — пустой список.
    */
   public static List<Entry> list() {
      Minecraft mc = Minecraft.getInstance();
      ClientLevel level = mc.level;
      if (level == null) {
         return List.of();
      }

      long now = System.nanoTime();
      if (!scanning && (cachedFor != level || now - scannedAt > RESCAN_NANOS)) {
         scanning = true;
         scannedAt = now;
         WorldKey here = WorldKey.of(mc, level);
         Path gameDir = mc.gameDirectory.toPath();
         SCANNER.execute(() -> {
            List<Entry> result;
            try {
               result = scan(here, gameDir);
            } catch (RuntimeException e) {
               result = List.of();
            }

            List<Entry> done = result;
            mc.execute(() -> {
               cached = done;
               cachedFor = level;
               scanning = false;
            });
         });
      }

      return cachedFor == level ? cached : List.of();
   }

   /** Пересмотреть папки при следующем обращении (открыли список — показать свежее). */
   public static void refresh() {
      scannedAt = System.nanoTime() - RESCAN_NANOS - 1L;
   }

   /** Запись текущего измерения игрока. */
   public static Entry currentEntry() {
      for (Entry e : list()) {
         if (e.current()) {
            return e;
         }
      }

      return null;
   }

   private record Found(long seed, Identifier dim, int regions, long modified) {
   }

   private static List<Entry> scan(WorldKey here, Path gameDir) {
      List<Found> found = new ArrayList<>();
      // одиночная игра: измерения из самого сохранения — раньше кэша Bobby, по ним и считается «есть карта»
      for (var e : dev.aell.voxymapaddon.client.bobby.SaveRegions.dimensions(here).entrySet()) {
         found.add(new Found(here.seedHash(), e.getKey(), countRegions(e.getValue()), modified(e.getValue())));
      }

      Path server = BobbySource.serverDir(gameDir, here);
      if (server != null) {
         try (Stream<Path> seeds = Files.list(server)) {
            for (Path seedDir : (Iterable<Path>)seeds::iterator) {
               long seed;
               try {
                  seed = Long.parseLong(seedDir.getFileName().toString());
               } catch (NumberFormatException e) {
                  continue;
               }

               collect(seedDir, seed, found);
            }
         } catch (IOException ignored) {
         }
      }

      List<Entry> out = new ArrayList<>();
      // текущий мир: три ванильных измерения всегда, затем свои измерения сервера с кэшем
      Identifier[] vanilla = {Level.OVERWORLD.identifier(), Level.NETHER.identifier(), Level.END.identifier()};
      for (Identifier dim : vanilla) {
         out.add(entry(here, here.seedHash(), dim, regionsOf(found, here.seedHash(), dim), 0));
      }

      boolean currentListed = false;
      for (Identifier dim : vanilla) {
         currentListed |= dim.equals(here.dimension());
      }

      if (!currentListed) {
         out.add(entry(here, here.seedHash(), here.dimension(), regionsOf(found, here.seedHash(), here.dimension()), 0));
      }

      found.stream()
         .filter(f -> f.seed() == here.seedHash() && f.regions() > 0 && out.stream().noneMatch(e -> e.key().dimension().equals(f.dim())))
         .sorted(Comparator.comparing(f -> f.dim().toString()))
         .forEach(f -> out.add(entry(here, f.seed(), f.dim(), f.regions(), 0)));
      // другие миры сервера: по свежести, номер мира — по порядку
      List<Long> otherSeeds = found.stream()
         .filter(f -> f.seed() != here.seedHash() && f.regions() > 0)
         .sorted(Comparator.comparingLong(Found::modified).reversed())
         .map(Found::seed)
         .distinct()
         .limit(OTHER_LIMIT)
         .toList();
      for (int i = 0; i < otherSeeds.size(); i++) {
         long seed = otherSeeds.get(i);
         int world = i + 2;
         found.stream()
            .filter(f -> f.seed() == seed && f.regions() > 0)
            .sorted(Comparator.comparingInt(f -> dimOrder(f.dim())))
            .forEach(f -> out.add(entry(here, seed, f.dim(), f.regions(), world)));
      }

      return List.copyOf(out);
   }

   private static void collect(Path seedDir, long seed, List<Found> found) {
      try (Stream<Path> namespaces = Files.list(seedDir)) {
         for (Path ns : (Iterable<Path>)namespaces::iterator) {
            if (!Files.isDirectory(ns)) {
               continue;
            }

            try (Stream<Path> dims = Files.list(ns)) {
               for (Path dim : (Iterable<Path>)dims::iterator) {
                  Identifier id = Identifier.tryParse(ns.getFileName() + ":" + dim.getFileName());
                  if (id != null && Files.isDirectory(dim)) {
                     found.add(new Found(seed, id, countRegions(dim), modified(dim)));
                  }
               }
            }
         }
      } catch (IOException ignored) {
      }
   }

   private static int countRegions(Path dim) {
      try (Stream<Path> files = Files.list(dim)) {
         return (int)files.filter(f -> f.getFileName().toString().endsWith(".mca")).count();
      } catch (IOException e) {
         return 0;
      }
   }

   private static long modified(Path p) {
      try {
         return Files.getLastModifiedTime(p).toMillis();
      } catch (IOException e) {
         return 0L;
      }
   }

   private static int regionsOf(List<Found> found, long seed, Identifier dim) {
      for (Found f : found) {
         if (f.seed() == seed && f.dim().equals(dim)) {
            return f.regions();
         }
      }

      return 0;
   }

   private static int dimOrder(Identifier dim) {
      if (dim.equals(Level.OVERWORLD.identifier())) {
         return 0;
      }

      if (dim.equals(Level.NETHER.identifier())) {
         return 1;
      }

      return dim.equals(Level.END.identifier()) ? 2 : 3;
   }

   private static Entry entry(WorldKey here, long seed, Identifier dim, int regions, int world) {
      WorldKey key = new WorldKey(here.server(), here.host(), seed, dim);
      boolean current = seed == here.seedHash() && dim.equals(here.dimension());
      String label = dimensionName(dim);
      String detail = world > 0 ? Component.translatable("screen.voxymapaddon.dimension.world", world).getString() : "";
      return new Entry(key, label, detail, regions, current);
   }

   /** Название измерения: ванильные — как в игре, свои — по имени папки. */
   public static String dimensionName(Identifier dim) {
      if (dim.equals(Level.OVERWORLD.identifier())) {
         return Component.translatable("screen.voxymapaddon.dimension.overworld").getString();
      }

      if (dim.equals(Level.NETHER.identifier())) {
         return Component.translatable("screen.voxymapaddon.dimension.nether").getString();
      }

      if (dim.equals(Level.END.identifier())) {
         return Component.translatable("screen.voxymapaddon.dimension.end").getString();
      }

      String path = dim.getPath().replace('_', ' ');
      return path.isEmpty() ? dim.toString() : Character.toUpperCase(path.charAt(0)) + path.substring(1);
   }
}
