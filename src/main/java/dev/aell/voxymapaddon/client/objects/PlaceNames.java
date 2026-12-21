package dev.aell.voxymapaddon.client.objects;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Made-up American-sounding place names for new map objects, from name-engine trained on US and Californian town
 * names (7 in 10 from the US set, as its example does). Each name is the best of a few tries, and never a real name
 * of the data or one already on the map.
 */
public final class PlaceNames {
   private static final Random RANDOM = new Random();
   private static NameEngine us;
   private static NameEngine california;
   private static Set<String> real;
   private static boolean failed;

   private PlaceNames() {
   }

   private static synchronized boolean load() {
      if (us != null) {
         return true;
      }
      if (failed) {
         return false;
      }
      try {
         us = NameEngine.fromCsv(read("us.csv"));
         california = NameEngine.fromCsv(read("california.csv"));
         real = new HashSet<>();
         for (NameEngine engine : new NameEngine[]{us, california}) {
            for (NameEngine.Name name : engine.names()) {
               real.add(NameEngine.format(name.content()).toLowerCase(Locale.ROOT));
            }
         }
         return true;
      } catch (IOException | RuntimeException e) {
         failed = true;
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not load the place name data", e);
         return false;
      }
   }

   private static String read(String file) throws IOException {
      try (InputStream in = PlaceNames.class.getResourceAsStream("/assets/voxymapaddon/names/" + file)) {
         if (in == null) {
            throw new IOException("missing " + file);
         }
         return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   /** A new name not in {@code taken} (lower case), or null if the data is missing. */
   public static String generate(Set<String> taken) {
      if (!load()) {
         return null;
      }
      String fallback = null;
      for (int round = 0; round < 40; round++) {
         NameEngine engine = RANDOM.nextDouble() < 0.7 ? us : california;
         String best = null;
         double bestScore = -1.0;
         for (int i = 0; i < 3; i++) {
            NameEngine.Generated generated = engine.generate(RANDOM::nextDouble);
            double score = engine.evaluate(generated);
            if (score > bestScore) {
               bestScore = score;
               best = NameEngine.format(generated.name()).trim();
            }
         }
         if (best == null || best.isEmpty()) {
            continue;
         }
         String key = best.toLowerCase(Locale.ROOT);
         if (real.contains(key)) {
            continue;
         }
         if (!taken.contains(key)) {
            return best;
         }
         fallback = best;
      }
      return fallback;
   }

   private static final java.util.regex.Pattern FEATURE_WORD = java.util.regex.Pattern.compile(
      "(?i)\\b(lake|river|creek|bay|sea|ocean|mount|mountain|hill|forest|woods|desert|plains|marsh|lakes)\\b");

   /**
    * A name dressed for what the object is: "Lake X", "X River", "Mount X", "X Forest". Settlements get the bare
    * name. A base name that already reads as a feature ("Fosno Lake") is rolled again, so it does not double up.
    */
   public static String styled(MapObject values, Set<String> taken) {
      MapObjectType type = values.kind();
      String fallback = null;
      for (int i = 0; i < 12; i++) {
         String base = generate(taken);
         if (base == null) {
            return null;
         }
         if (type != MapObjectType.SETTLEMENT && FEATURE_WORD.matcher(base).find()) {
            fallback = base;
            continue;
         }
         String name = style(type, values.objectSize(), values.source, base);
         if (!taken.contains(name.toLowerCase(Locale.ROOT))) {
            return name;
         }
         fallback = name;
      }
      return fallback == null ? null : style(type, values.objectSize(), values.source, fallback);
   }

   static String style(MapObjectType type, ObjectSize size, String source, String base) {
      return switch (type) {
         case SETTLEMENT -> base;
         case RIVER -> size == ObjectSize.STREAM ? base + " Creek" : base + " River";
         case WATER -> switch (size) {
            case OCEAN -> base + " Ocean";
            case SEA -> base + " Sea";
            default -> "bay".equals(source) ? base + " Bay" : "Lake " + base;
         };
         case PEAK -> size == ObjectSize.MOUNTAIN ? "Mount " + base : base + " Hill";
         case REGION -> {
            String suffix = regionSuffix(source);
            yield suffix == null ? base : base + " " + suffix;
         }
      };
   }

   /** What a land region of this biome is called. */
   private static String regionSuffix(String biome) {
      if (biome == null) {
         return null;
      }
      String b = biome.toLowerCase(Locale.ROOT);
      String[][] table = {
         {"mushroom", "Isle"}, {"badlands", "Badlands"}, {"desert", "Desert"}, {"savanna", "Savanna"}, {"swamp", "Marsh"},
         {"jungle", "Jungle"}, {"cherry", "Grove"}, {"grove", "Grove"}, {"taiga", "Woods"}, {"forest", "Forest"},
         {"meadow", "Meadows"}, {"peaks", "Mountains"}, {"slopes", "Heights"}, {"windswept", "Highlands"},
         {"ice", "Tundra"}, {"snowy_plains", "Tundra"}, {"beach", "Strand"}, {"plains", "Plains"}, {"ocean", "Waters"},
         {"river", "Waters"}
      };
      for (String[] row : table) {
         if (b.contains(row[0])) {
            return row[1];
         }
      }
      return null;
   }
}
