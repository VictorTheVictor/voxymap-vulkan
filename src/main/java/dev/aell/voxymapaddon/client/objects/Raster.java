package dev.aell.voxymapaddon.client.objects;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;

/**
 * Grid tools for turning a biome mask into map shapes: flood fill, distance to the edge, a one-cell-wide centre line
 * (skeleton), and the outline of a mask as polygon rings. A grid is {@code size} cells square, cell i at
 * (i % size, i / size).
 */
final class Raster {
   private static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1};
   private static final int[] DZ = {0, 1, 1, 1, 0, -1, -1, -1};

   private Raster() {
   }

   /** Cells reachable from {@code seed} (8-connected) that pass {@code test}, at most {@code cap} of them. */
   static BitSet flood(int size, int seed, IntPredicate test, int cap) {
      BitSet out = new BitSet(size * size);
      if (!test.test(seed)) {
         return out;
      }
      int[] queue = new int[1024];
      int head = 0;
      int tail = 0;
      queue[tail++] = seed;
      out.set(seed);
      int count = 1;
      while (head < tail && count < cap) {
         int i = queue[head++];
         int x = i % size;
         int z = i / size;
         for (int d = 0; d < 8; d++) {
            int nx = x + DX[d];
            int nz = z + DZ[d];
            if (nx < 0 || nz < 0 || nx >= size || nz >= size) {
               continue;
            }
            int n = nz * size + nx;
            if (out.get(n) || !test.test(n)) {
               continue;
            }
            out.set(n);
            count++;
            if (tail == queue.length) {
               if (head > queue.length / 2) {
                  System.arraycopy(queue, head, queue, 0, tail - head);
                  tail -= head;
                  head = 0;
               } else {
                  queue = java.util.Arrays.copyOf(queue, queue.length * 2);
               }
            }
            queue[tail++] = n;
         }
      }
      return out;
   }

   /**
    * Distance in cells from each mask cell to the nearest cell outside the mask (chamfer 3-4, so about Euclidean).
    * The grid's border does not count as outside: a sea cut off by the edge of the search is not narrow there.
    */
   static float[] distance(int size, BitSet mask) {
      int inf = Integer.MAX_VALUE / 4;
      int[] d = new int[size * size];
      for (int i = 0; i < d.length; i++) {
         d[i] = mask.get(i) ? inf : 0;
      }
      for (int z = 0; z < size; z++) {
         for (int x = 0; x < size; x++) {
            int i = z * size + x;
            if (d[i] == 0) {
               continue;
            }
            int v = d[i];
            if (x > 0) {
               v = Math.min(v, d[i - 1] + 3);
            }
            if (z > 0) {
               v = Math.min(v, d[i - size] + 3);
               if (x > 0) {
                  v = Math.min(v, d[i - size - 1] + 4);
               }
               if (x < size - 1) {
                  v = Math.min(v, d[i - size + 1] + 4);
               }
            }
            d[i] = v;
         }
      }
      for (int z = size - 1; z >= 0; z--) {
         for (int x = size - 1; x >= 0; x--) {
            int i = z * size + x;
            if (d[i] == 0) {
               continue;
            }
            int v = d[i];
            if (x < size - 1) {
               v = Math.min(v, d[i + 1] + 3);
            }
            if (z < size - 1) {
               v = Math.min(v, d[i + size] + 3);
               if (x < size - 1) {
                  v = Math.min(v, d[i + size + 1] + 4);
               }
               if (x > 0) {
                  v = Math.min(v, d[i + size - 1] + 4);
               }
            }
            d[i] = v;
         }
      }
      float[] out = new float[d.length];
      for (int i = 0; i < d.length; i++) {
         out[i] = d[i] >= inf ? 1.0E6F : d[i] / 3.0F;
      }
      return out;
   }

   /** Zhang–Suen thinning of the mask to a one-cell-wide, 8-connected centre line. */
   static BitSet skeleton(int size, BitSet mask) {
      BitSet skel = (BitSet)mask.clone();
      int[] cells = mask.stream().toArray();
      List<Integer> remove = new ArrayList<>();
      boolean changed = true;
      while (changed) {
         changed = false;
         for (int pass = 0; pass < 2; pass++) {
            remove.clear();
            for (int i : cells) {
               if (!skel.get(i)) {
                  continue;
               }
               int x = i % size;
               int z = i / size;
               // P2..P9 clockwise from north
               boolean p2 = on(skel, size, x, z - 1);
               boolean p3 = on(skel, size, x + 1, z - 1);
               boolean p4 = on(skel, size, x + 1, z);
               boolean p5 = on(skel, size, x + 1, z + 1);
               boolean p6 = on(skel, size, x, z + 1);
               boolean p7 = on(skel, size, x - 1, z + 1);
               boolean p8 = on(skel, size, x - 1, z);
               boolean p9 = on(skel, size, x - 1, z - 1);
               boolean[] ring = {p2, p3, p4, p5, p6, p7, p8, p9};
               int b = 0;
               int a = 0;
               for (int k = 0; k < 8; k++) {
                  if (ring[k]) {
                     b++;
                  }
                  if (!ring[k] && ring[(k + 1) % 8]) {
                     a++;
                  }
               }
               if (b < 2 || b > 6 || a != 1) {
                  continue;
               }
               if (pass == 0 ? (p2 && p4 && p6) || (p4 && p6 && p8) : (p2 && p4 && p8) || (p2 && p6 && p8)) {
                  continue;
               }
               remove.add(i);
            }
            for (int i : remove) {
               skel.clear(i);
            }
            changed |= !remove.isEmpty();
         }
      }
      return skel;
   }

   static boolean on(BitSet set, int size, int x, int z) {
      return x >= 0 && z >= 0 && x < size && z < size && set.get(z * size + x);
   }

   /** Number of separate runs of set cells around a cell: 1 at a line's end, 2 along it, 3+ at a fork. */
   static int crossings(BitSet set, int size, int i) {
      int x = i % size;
      int z = i / size;
      // clockwise ring starting east
      int[] rx = {1, 1, 0, -1, -1, -1, 0, 1};
      int[] rz = {0, 1, 1, 1, 0, -1, -1, -1};
      int runs = 0;
      int count = 0;
      for (int k = 0; k < 8; k++) {
         boolean a = on(set, size, x + rx[k], z + rz[k]);
         boolean b = on(set, size, x + rx[(k + 1) % 8], z + rz[(k + 1) % 8]);
         if (a) {
            count++;
         }
         if (!a && b) {
            runs++;
         }
      }
      return count == 8 ? 0 : runs;
   }

   static int[] neighbours(BitSet set, int size, int i) {
      int x = i % size;
      int z = i / size;
      int[] out = new int[8];
      int n = 0;
      // straight neighbours first, so a walk prefers them over a diagonal shortcut
      int[] order = {0, 2, 4, 6, 1, 3, 5, 7};
      for (int d : order) {
         if (on(set, size, x + DX[d], z + DZ[d])) {
            out[n++] = (z + DZ[d]) * size + x + DX[d];
         }
      }
      return java.util.Arrays.copyOf(out, n);
   }

   /**
    * Outline of the mask as closed rings of cell-corner points {gx, gz}, inside on the left. Rings around holes run the
    * other way, so an even-odd fill leaves islands out.
    */
   static List<int[]> outline(int size, BitSet mask) {
      // directed edges along cell sides that have the mask on their left, keyed by start corner
      Map<Long, List<long[]>> from = new HashMap<>();
      int edges = 0;
      for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
         int x = i % size;
         int z = i / size;
         // corners: (x,z) top-left, (x+1,z), (x+1,z+1), (x,z+1); walking with the cell on the left (z grows down)
         if (!on(mask, size, x, z - 1)) {
            edges += addEdge(from, x + 1, z, x, z);
         }
         if (!on(mask, size, x - 1, z)) {
            edges += addEdge(from, x, z, x, z + 1);
         }
         if (!on(mask, size, x, z + 1)) {
            edges += addEdge(from, x, z + 1, x + 1, z + 1);
         }
         if (!on(mask, size, x + 1, z)) {
            edges += addEdge(from, x + 1, z + 1, x + 1, z);
         }
      }
      List<int[]> rings = new ArrayList<>();
      while (edges > 0) {
         long start = -1;
         for (Map.Entry<Long, List<long[]>> entry : from.entrySet()) {
            if (!entry.getValue().isEmpty()) {
               start = entry.getKey();
               break;
            }
         }
         if (start < 0) {
            break;
         }
         int[] ring = new int[64];
         int n = 0;
         long at = start;
         int guard = edges + 4;
         while (guard-- > 0) {
            List<long[]> out = from.get(at);
            if (out == null || out.isEmpty()) {
               break;
            }
            long[] edge = out.remove(out.size() - 1);
            edges--;
            if (n + 2 > ring.length) {
               ring = java.util.Arrays.copyOf(ring, ring.length * 2);
            }
            ring[n++] = (int)(edge[0] >> 32);
            ring[n++] = (int)edge[0];
            at = edge[1];
            if (at == start) {
               break;
            }
         }
         if (n >= 6) {
            rings.add(java.util.Arrays.copyOf(ring, n));
         }
      }
      return rings;
   }

   private static int addEdge(Map<Long, List<long[]>> from, int x0, int z0, int x1, int z1) {
      long a = key(x0, z0);
      from.computeIfAbsent(a, k -> new ArrayList<>(2)).add(new long[]{a, key(x1, z1)});
      return 1;
   }

   private static long key(int x, int z) {
      return ((long)x << 32) | (z & 0xFFFFFFFFL);
   }

   /** Douglas–Peucker on {x, z} points; closed rings keep their first point. */
   static List<double[]> simplify(List<double[]> points, double epsilon) {
      if (points.size() < 3) {
         return new ArrayList<>(points);
      }
      boolean[] keep = new boolean[points.size()];
      keep[0] = true;
      keep[points.size() - 1] = true;
      simplify(points, 0, points.size() - 1, epsilon, keep);
      List<double[]> out = new ArrayList<>();
      for (int i = 0; i < points.size(); i++) {
         if (keep[i]) {
            out.add(points.get(i));
         }
      }
      return out;
   }

   private static void simplify(List<double[]> points, int a, int b, double epsilon, boolean[] keep) {
      if (b <= a + 1) {
         return;
      }
      double[] pa = points.get(a);
      double[] pb = points.get(b);
      double dx = pb[0] - pa[0];
      double dz = pb[1] - pa[1];
      double len = Math.hypot(dx, dz);
      int best = -1;
      double worst = epsilon;
      for (int i = a + 1; i < b; i++) {
         double[] p = points.get(i);
         // to the segment, not the line through it: a drawn loop ends next to where it began, and its far side must
         // still count as far
         double d = ShapeOps.segmentDistance(p[0], p[1], pa[0], pa[1], pb[0], pb[1]);
         if (d > worst) {
            worst = d;
            best = i;
         }
      }
      if (best >= 0) {
         keep[best] = true;
         simplify(points, a, best, epsilon, keep);
         simplify(points, best, b, epsilon, keep);
      }
   }

   /** Chaikin corner cutting, which rounds the staircase a grid leaves. Ends stay put. */
   static List<double[]> chaikin(List<double[]> points, int rounds) {
      List<double[]> cur = points;
      for (int r = 0; r < rounds && cur.size() >= 3; r++) {
         List<double[]> next = new ArrayList<>(cur.size() * 2);
         next.add(cur.get(0));
         for (int i = 0; i + 1 < cur.size(); i++) {
            double[] a = cur.get(i);
            double[] b = cur.get(i + 1);
            next.add(new double[]{a[0] * 0.75 + b[0] * 0.25, a[1] * 0.75 + b[1] * 0.25});
            next.add(new double[]{a[0] * 0.25 + b[0] * 0.75, a[1] * 0.25 + b[1] * 0.75});
         }
         next.add(cur.get(cur.size() - 1));
         cur = next;
      }
      return cur;
   }

   /** Cells whose centres fall inside the rings (even-odd), on a grid starting at (ox, oz) with this step. */
   static BitSet fill(List<List<double[]>> rings, int ox, int oz, int step, int size) {
      BitSet out = new BitSet(size * size);
      double[] xs = new double[64];
      for (int gz = 0; gz < size; gz++) {
         double z = oz + gz * (double)step + step / 2.0;
         int count = 0;
         for (List<double[]> ring : rings) {
            int n = ring.size();
            for (int i = 0, j = n - 1; i < n; j = i++) {
               double[] a = ring.get(i);
               double[] b = ring.get(j);
               if ((a[1] > z) != (b[1] > z)) {
                  if (count == xs.length) {
                     xs = java.util.Arrays.copyOf(xs, count * 2);
                  }
                  xs[count++] = a[0] + (z - a[1]) * (b[0] - a[0]) / (b[1] - a[1]);
               }
            }
         }
         java.util.Arrays.sort(xs, 0, count);
         for (int k = 0; k + 1 < count; k += 2) {
            int from = Math.max(0, (int)Math.ceil((xs[k] - ox) / step - 0.5));
            int to = Math.min(size - 1, (int)Math.floor((xs[k + 1] - ox) / step - 0.5));
            if (to >= from) {
               out.set(gz * size + from, gz * size + to + 1);
            }
         }
      }
      return out;
   }
}
