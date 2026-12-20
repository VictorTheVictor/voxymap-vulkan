package dev.aell.voxymapaddon.client.debug;

import dev.aell.voxymapaddon.client.VoxyMapClient;

/**
 * Off unless the game runs with {@code -Dvoxymap.profile=true}: logs frames that take well over the recent average,
 * and timed sections (route planning, 3D minimap) so periodic hitches can be matched to their cause.
 */
public final class FrameProbe {
   public static final boolean ON = Boolean.getBoolean("voxymap.profile");
   private static long last;
   private static double average = -1.0;
   private static long minimapNanos;
   private static int minimapFrames;
   private static long reportAt;

   private FrameProbe() {
   }

   /** Call once per frame (the HUD pass). */
   public static void frame() {
      if (!ON) {
         return;
      }
      long now = System.nanoTime();
      if (last != 0L) {
         double ms = (now - last) / 1.0E6;
         if (average < 0.0) {
            average = ms;
         } else if (ms > average * 2.0 && ms > average + 8.0) {
            VoxyMapClient.LOGGER.info("[VoxyMap profile] frame spike {} ms (average {} ms)", String.format("%.1f", ms), String.format("%.1f", average));
         }
         average += (Math.min(ms, average * 3.0) - average) * 0.05;
      }
      last = now;
      if (now >= reportAt) {
         if (minimapFrames > 0) {
            VoxyMapClient.LOGGER.info("[VoxyMap profile] 3D minimap {} ms per frame over {} frames, frame average {} ms",
               String.format("%.2f", minimapNanos / 1.0E6 / minimapFrames), minimapFrames, String.format("%.1f", average));
         }
         minimapNanos = 0L;
         minimapFrames = 0;
         reportAt = now + 10_000_000_000L;
      }
   }

   public static void minimap(long nanos) {
      if (ON) {
         minimapNanos += nanos;
         minimapFrames++;
      }
   }

   public static void log(String what, long startNanos) {
      if (ON) {
         VoxyMapClient.LOGGER.info("[VoxyMap profile] {} {} ms on {}", what, String.format("%.1f", (System.nanoTime() - startNanos) / 1.0E6), Thread.currentThread().getName());
      }
   }
}
