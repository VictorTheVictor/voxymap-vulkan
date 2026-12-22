package dev.aell.voxymapaddon.client.objects;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Shape edits in world blocks: outlines ({x, z} rings, even-odd) are drawn onto a grid, combined there, and traced
 * back. The grid is as fine as the shape's size allows (at most {@link #MAX_CELLS} cells across), so a drawn country
 * comes out roughly as drawn and a small pond keeps its detail.
 */
public final class ShapeOps {
   private static final int MAX_CELLS = 900;

   private ShapeOps() {
   }

   /** A square grid: cell (gx, gz) covers ox + gx * step .. + step. */
   record Grid(int ox, int oz, int step, int size) {
      static Grid around(double[] bounds, double margin, double finest) {
         double minX = bounds[0] - margin;
         double minZ = bounds[1] - margin;
         double extent = Math.max(bounds[2] - bounds[0], bounds[3] - bounds[1]) + 2.0 * margin;
         int step = Math.max(1, (int)Math.ceil(Math.max(finest, extent / MAX_CELLS)));
         int size = (int)Math.ceil(extent / step) + 3;
         int ox = (int)Math.floor(minX / step) * step - step;
         int oz = (int)Math.floor(minZ / step) * step - step;
         return new Grid(ox, oz, step, size);
      }

      BitSet fill(List<List<double[]>> rings) {
         return rings == null || rings.isEmpty() ? new BitSet(this.size * this.size) : Raster.fill(rings, this.ox, this.oz, this.step, this.size);
      }

      List<List<double[]>> rings(BitSet mask) {
         List<List<double[]>> out = new ArrayList<>();
         for (int[] ring : Raster.outline(this.size, mask)) {
            List<double[]> points = new ArrayList<>(ring.length / 2 + 1);
            for (int k = 0; k + 1 < ring.length; k += 2) {
               points.add(new double[]{this.ox + ring[k] * (double)this.step, this.oz + ring[k + 1] * (double)this.step});
            }
            points.add(points.get(0));
            // a little over half a cell drops most of the stair steps; corner cutting rounds the rest
            List<double[]> simple = Raster.simplify(points, 0.8 * this.step);
            if (simple.size() >= 4) {
               simple = Raster.simplify(smoothClosed(simple, 2), 0.25 * this.step);
            }
            simple.remove(simple.size() - 1);
            if (simple.size() >= 3) {
               out.add(simple);
            }
         }
         return out;
      }
   }

   /** Chaikin corner cutting round a closed ring (first point repeated last); the result is closed the same way. */
   static List<double[]> smoothClosed(List<double[]> ring, int rounds) {
      List<double[]> points = new ArrayList<>(ring.subList(0, ring.size() - 1));
      for (int round = 0; round < rounds; round++) {
         List<double[]> next = new ArrayList<>(points.size() * 2);
         for (int i = 0; i < points.size(); i++) {
            double[] a = points.get(i);
            double[] b = points.get((i + 1) % points.size());
            next.add(new double[]{a[0] * 0.75 + b[0] * 0.25, a[1] * 0.75 + b[1] * 0.25});
            next.add(new double[]{a[0] * 0.25 + b[0] * 0.75, a[1] * 0.25 + b[1] * 0.75});
         }
         points = next;
      }
      points.add(points.get(0));
      return points;
   }

   /** {minX, minZ, maxX, maxZ} of all points, or null when there are none. */
   public static double[] bounds(List<List<double[]>> rings) {
      double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
      boolean any = false;
      if (rings != null) {
         for (List<double[]> ring : rings) {
            for (double[] p : ring) {
               b[0] = Math.min(b[0], p[0]);
               b[1] = Math.min(b[1], p[1]);
               b[2] = Math.max(b[2], p[0]);
               b[3] = Math.max(b[3], p[1]);
               any = true;
            }
         }
      }
      return any ? b : null;
   }

   private static double[] union(double[] a, double[] b) {
      if (a == null) {
         return b;
      }
      if (b == null) {
         return a;
      }
      return new double[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.max(a[3], b[3])};
   }

   /**
    * The shape with a drawn loop added (or, with {@code removes}, cut out).
    *
    * @param finest smallest cell in blocks: about a screen pixel where it was drawn, so the result is as sharp as the
    *               drawing and no sharper
    */
   public static List<List<double[]>> combine(List<List<double[]>> rings, List<double[]> loop, boolean removes, double finest) {
      List<List<double[]>> drawn = List.of(loop);
      if (rings == null || rings.isEmpty()) {
         if (removes) {
            return new ArrayList<>();
         }
         // nothing yet: the loop itself, smoothed a little, is the shape
         List<double[]> closed = new ArrayList<>(loop);
         closed.add(loop.get(0));
         List<double[]> simple = Raster.simplify(closed, Math.max(1.0, finest));
         simple.remove(simple.size() - 1);
         List<List<double[]>> out = new ArrayList<>();
         if (simple.size() >= 3) {
            out.add(simple);
         }
         return out;
      }
      double[] box = removes ? bounds(rings) : union(bounds(rings), bounds(drawn));
      Grid grid = Grid.around(box, 2.0, Math.max(1.0, finest));
      BitSet mask = grid.fill(rings);
      BitSet add = grid.fill(drawn);
      if (removes) {
         mask.andNot(add);
      } else {
         mask.or(add);
      }
      return grid.rings(mask);
   }

   /** Grown outwards (positive) or trimmed inwards (negative) by about this many blocks. */
   public static List<List<double[]>> offset(List<List<double[]>> rings, double blocks) {
      double[] box = bounds(rings);
      if (box == null || blocks == 0.0) {
         return rings;
      }
      double margin = Math.max(0.0, blocks) + 2.0;
      Grid grid = Grid.around(box, margin, Math.max(1.0, Math.abs(blocks) / 4.0));
      BitSet mask = grid.fill(rings);
      int total = grid.size * grid.size;
      // chamfer distances count 3 per straight cell
      float cells = (float)(Math.abs(blocks) / grid.step * 3.0);
      if (blocks > 0.0) {
         BitSet outside = new BitSet(total);
         outside.set(0, total);
         outside.andNot(mask);
         float[] d = Raster.distance(grid.size, outside);
         for (int i = outside.nextSetBit(0); i >= 0; i = outside.nextSetBit(i + 1)) {
            if (d[i] <= cells) {
               mask.set(i);
            }
         }
      } else {
         float[] d = Raster.distance(grid.size, mask);
         BitSet keep = new BitSet(total);
         for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
            if (d[i] > cells) {
               keep.set(i);
            }
         }
         mask = keep;
      }
      return grid.rings(mask);
   }

   /** The band of a line this wide, as rings: a river's water drawn from its centre line. */
   public static List<List<double[]>> buffer(List<double[]> line, double width) {
      if (line == null || line.size() < 2) {
         return new ArrayList<>();
      }
      double half = Math.max(1.0, width / 2.0);
      double[] box = bounds(List.of(line));
      Grid grid = Grid.around(box, half + 2.0, Math.max(1.0, half / 3.0));
      BitSet mask = new BitSet(grid.size * grid.size);
      double reach = half / grid.step;
      for (int k = 0; k + 1 < line.size(); k++) {
         double ax = (line.get(k)[0] - grid.ox) / grid.step;
         double az = (line.get(k)[1] - grid.oz) / grid.step;
         double bx = (line.get(k + 1)[0] - grid.ox) / grid.step;
         double bz = (line.get(k + 1)[1] - grid.oz) / grid.step;
         int x0 = Math.max(0, (int)Math.floor(Math.min(ax, bx) - reach));
         int x1 = Math.min(grid.size - 1, (int)Math.ceil(Math.max(ax, bx) + reach));
         int z0 = Math.max(0, (int)Math.floor(Math.min(az, bz) - reach));
         int z1 = Math.min(grid.size - 1, (int)Math.ceil(Math.max(az, bz) + reach));
         for (int gz = z0; gz <= z1; gz++) {
            for (int gx = x0; gx <= x1; gx++) {
               if (segmentDistance(gx + 0.5, gz + 0.5, ax, az, bx, bz) <= reach) {
                  mask.set(gz * grid.size + gx);
               }
            }
         }
      }
      return grid.rings(mask);
   }

   /** The inside point furthest from the edge: where an area's name goes. Null for an empty shape. */
   public static double[] pole(List<List<double[]>> rings) {
      double[] box = bounds(rings);
      if (box == null) {
         return null;
      }
      Grid grid = Grid.around(box, 2.0, 1.0);
      BitSet mask = grid.fill(rings);
      if (mask.isEmpty()) {
         return new double[]{(box[0] + box[2]) / 2.0, (box[1] + box[3]) / 2.0};
      }
      float[] d = Raster.distance(grid.size, mask);
      int best = mask.nextSetBit(0);
      for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
         if (d[i] > d[best]) {
            best = i;
         }
      }
      return new double[]{grid.ox + (best % grid.size + 0.5) * grid.step, grid.oz + (best / grid.size + 0.5) * grid.step};
   }

   /** Square blocks inside (even-odd). */
   public static double area(List<List<double[]>> rings) {
      double total = 0.0;
      if (rings != null) {
         for (List<double[]> ring : rings) {
            double sum = 0.0;
            for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
               sum += ring.get(j)[0] * ring.get(i)[1] - ring.get(i)[0] * ring.get(j)[1];
            }
            total += sum / 2.0;
         }
      }
      return Math.abs(total);
   }

   /** A drawn stroke with the jitter taken out. */
   public static List<double[]> simplify(List<double[]> points, double epsilon) {
      return points.size() < 3 ? new ArrayList<>(points) : Raster.simplify(points, epsilon);
   }

   public static double segmentDistance(double px, double pz, double ax, double az, double bx, double bz) {
      double dx = bx - ax;
      double dz = bz - az;
      double len = dx * dx + dz * dz;
      double t = len <= 0.0 ? 0.0 : Math.clamp(((px - ax) * dx + (pz - az) * dz) / len, 0.0, 1.0);
      return Math.hypot(px - (ax + dx * t), pz - (az + dz * t));
   }
}
