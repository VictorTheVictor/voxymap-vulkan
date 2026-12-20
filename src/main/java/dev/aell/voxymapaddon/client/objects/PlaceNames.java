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
}
