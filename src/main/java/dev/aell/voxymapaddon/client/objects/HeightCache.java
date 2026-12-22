package dev.aell.voxymapaddon.client.objects;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ground heights for drawing outlines on the terrain rather than on a flat sheet at sea level: looked up in the
 * background, a few blocks apart, and kept. Unknown heights read as {@link Integer#MIN_VALUE} until they come in.
 */
public final class HeightCache {
   /** Blocks per cached column: outlines are drawn from a few points per screen, so this is plenty. */
   private static final int CELL = 4;
   private static final int MAX = 1 << 18;
   private static final int QUEUE_MAX = 4096;
   private static final Map<Long, Integer> CACHE = new LinkedHashMap<>(4096, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<Long, Integer> eldest) {
         return this.size() > MAX;
      }
   };
   private static final Set<Long> PENDING = ConcurrentHashMap.newKeySet();
   private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
      Thread thread = new Thread(r, "VoxyMap heights");
      thread.setDaemon(true);
      thread.setPriority(Thread.MIN_PRIORITY);
      return thread;
   });
   private static FeatureTracer.Heights source;
   private static Object sourceLevel;
   private static long sourceNanos;

   private HeightCache() {
   }

   /** Picks up the current dimension's height source. Call on the client thread, once a frame. */
   public static void frame() {
      net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
      Object level = minecraft.level;
      long now = System.nanoTime();
      if (level != sourceLevel) {
         // another world or dimension: what was known is not this one's
         synchronized (CACHE) {
            CACHE.clear();
         }
         PENDING.clear();
         sourceLevel = level;
         source = null;
      }
      if (source == null || now - sourceNanos > 2_000_000_000L) {
         source = level == null ? null : FeatureTracer.heights();
         sourceNanos = now;
      }
   }

   /** Ground height near (x, z), or Integer.MIN_VALUE while it is being looked up (or cannot be). */
   public static int height(double x, double z) {
      int cx = (int)Math.floor(x / CELL);
      int cz = (int)Math.floor(z / CELL);
      long key = (long)cx << 32 | (cz & 0xFFFFFFFFL);
      Integer known;
      synchronized (CACHE) {
         known = CACHE.get(key);
      }
      if (known != null) {
         return known;
      }
      FeatureTracer.Heights heights = source;
      if (heights != null && PENDING.size() < QUEUE_MAX && PENDING.add(key)) {
         EXEC.execute(() -> {
            int h;
            try {
               h = heights.height(cx * CELL + CELL / 2, cz * CELL + CELL / 2);
            } catch (RuntimeException e) {
               h = Integer.MIN_VALUE;
            }
            // not known (unloaded on a server): asked again later, the flat height stands in meanwhile
            if (h != Integer.MIN_VALUE) {
               synchronized (CACHE) {
                  CACHE.put(key, h);
               }
            }
            PENDING.remove(key);
         });
      }
      return Integer.MIN_VALUE;
   }
}
