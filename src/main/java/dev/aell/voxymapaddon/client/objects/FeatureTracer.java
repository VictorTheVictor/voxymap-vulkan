package dev.aell.voxymapaddon.client.objects;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Finds the natural feature under a map click and turns it into a named-object shape, from the biomes Minecraft
 * already has:
 * <ul>
 *    <li>a river: its centre line and the water around it, running on through forks the way the main stream goes,
 *    and stopping where it flows into a bigger river or one that already has a name;</li>
 *    <li>a sea: the ocean biomes around the click, cut off at straits narrower than {@link #STRAIT} blocks so a
 *    gulf or an inland sea is its own body of water;</li>
 *    <li>a peak: the highest point uphill from the click;</li>
 *    <li>a region made with the magic wand: same-biome areas added and taken away by clicks.</li>
 * </ul>
 * In single player the biomes come straight from the world generator, so unexplored land works too; on a server only
 * loaded chunks are known. Work runs on a background thread.
 */
public final class FeatureTracer {
   /** Narrower than this (blocks), a channel between two seas splits them. */
   public static final int STRAIT = 192;
   private static final int SEA_LEVEL = 63;
   /**
    * Height biomes are read at. Well above the ground the climate's depth is "surface", so this gives the biome you
    * see from above (not the cave under a mountain), for land, rivers and seas alike.
    */
   private static final int SAMPLE_Y = 160;

   private static final int RIVER_STEP = 4;
   private static final int RIVER_RADIUS = 1024;
   private static final int RIVER_CAP = 400_000;
   private static final int OCEAN_STEP = 16;
   private static final int OCEAN_RADIUS = 320;
   private static final int OCEAN_CAP = 300_000;
   private static final int WAND_STEP = 8;
   private static final int WAND_RADIUS = 256;
   private static final int WAND_CAP = 250_000;

   private static final int NONE = 0;
   private static final int LAND = 1;
   private static final int RIVER = 2;
   private static final int OCEAN = 3;

   private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
      Thread thread = new Thread(r, "VoxyMap feature tracer");
      thread.setDaemon(true);
      return thread;
   });

   private FeatureTracer() {
   }

   /** What a trace found: a ready object to name, or the translation key of why not (and its argument). */
   public record Result(MapObject template, String error, String argument) {
      static Result fail(String key) {
         return new Result(null, key, null);
      }

      static Result fail(String key, String argument) {
         return new Result(null, key, argument);
      }
   }

   /** Biome at a block column, or null where it is not known. */
   public interface Sampler {
      Holder<Biome> biome(int x, int z);
   }

   /** Ground height at a block column, or Integer.MIN_VALUE where it is not known. */
   public interface Heights {
      int height(int x, int z);
   }

   /** Reads biomes for the current dimension. Call on the client thread. */
   public static Sampler sampler() {
      Minecraft minecraft = Minecraft.getInstance();
      ClientLevel client = minecraft.level;
      if (client == null) {
         return null;
      }
      IntegratedServer server = minecraft.getSingleplayerServer();
      ServerLevel level = server == null ? null : server.getLevel(client.dimension());
      if (level != null) {
         ServerChunkCache cache = level.getChunkSource();
         NoiseBiomeResolver resolver = cache.getGenerator().getBiomeSource().createUncachedResolver(cache.randomState());
         int qy = QuartPos.fromBlock(SAMPLE_Y);
         return (x, z) -> resolver.getNoiseBiome(QuartPos.fromBlock(x), qy, QuartPos.fromBlock(z));
      }
      return (x, z) -> client.hasChunk(x >> 4, z >> 4) ? client.getBiome(x, SAMPLE_Y, z) : null;
   }

   /** Reads terrain height (without trees) for the current dimension. Call on the client thread. */
   public static Heights heights() {
      Minecraft minecraft = Minecraft.getInstance();
      ClientLevel client = minecraft.level;
      if (client == null) {
         return null;
      }
      IntegratedServer server = minecraft.getSingleplayerServer();
      ServerLevel level = server == null ? null : server.getLevel(client.dimension());
      if (level != null) {
         ServerChunkCache cache = level.getChunkSource();
         return (x, z) -> cache.getGenerator().getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, cache.randomState());
      }
      return (x, z) -> client.hasChunk(x >> 4, z >> 4) ? client.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : Integer.MIN_VALUE;
   }

   private static int category(Holder<Biome> biome) {
      if (biome == null) {
         return NONE;
      }
      if (biome.is(BiomeTags.IS_RIVER)) {
         return RIVER;
      }
      if (biome.is(BiomeTags.IS_OCEAN)) {
         return OCEAN;
      }
      return LAND;
   }

   private static String biomeId(Holder<Biome> biome) {
      return biome == null ? null : biome.unwrapKey().map(key -> key.identifier().toString()).orElse(null);
   }

   /** What kind of feature a click names: a river, a sea, or (on land) a peak. Runs the sampler once. */
   public static CompletableFuture<String> kindAt(Sampler sampler, double x, double z, double reach) {
      return CompletableFuture.supplyAsync(() -> {
         // a click near the water still means the water: the nearest river or sea within reach, else the land
         int radius = Math.clamp((int)Math.ceil(reach / RIVER_STEP), 2, 40);
         Field field = new Field(sampler, x, z, RIVER_STEP, radius);
         int centre = field.cell(x, z);
         int water = field.near(centre, radius, i -> {
            int c = field.category(i);
            return c == RIVER || c == OCEAN;
         });
         if (water < 0) {
            return "peak";
         }
         return field.category(water) == RIVER ? "river" : "ocean";
      }, EXEC);
   }

   // ------------------------------------------------------------------ grid of sampled biomes

   /** A square of cells around a point, each sampled once, when first asked for. */
   static final class Field {
      final Sampler sampler;
      final int step;
      final int size;
      final int ox;
      final int oz;
      private final short[] ids;
      private final List<Holder<Biome>> kinds = new ArrayList<>();
      private final Map<Holder<Biome>, Short> index = new HashMap<>();

      Field(Sampler sampler, double centreX, double centreZ, int step, int radius) {
         this.sampler = sampler;
         this.step = step;
         this.size = radius * 2 + 1;
         this.ox = Math.floorDiv((int)Math.floor(centreX), step) * step - radius * step;
         this.oz = Math.floorDiv((int)Math.floor(centreZ), step) * step - radius * step;
         this.ids = new short[this.size * this.size];
      }

      int cell(double x, double z) {
         int gx = (int)Math.floor((x - this.ox) / this.step);
         int gz = (int)Math.floor((z - this.oz) / this.step);
         return gx < 0 || gz < 0 || gx >= this.size || gz >= this.size ? -1 : gz * this.size + gx;
      }

      double worldX(int i) {
         return this.ox + (i % this.size) * this.step + this.step / 2.0;
      }

      double worldZ(int i) {
         return this.oz + (i / this.size) * this.step + this.step / 2.0;
      }

      Holder<Biome> biome(int i) {
         short v = this.ids[i];
         if (v == 0) {
            Holder<Biome> biome;
            try {
               biome = this.sampler.biome((int)this.worldX(i), (int)this.worldZ(i));
            } catch (RuntimeException e) {
               biome = null;
            }
            if (biome == null) {
               v = -1;
            } else {
               Short known = this.index.get(biome);
               if (known == null) {
                  this.kinds.add(biome);
                  known = (short)this.kinds.size();
                  this.index.put(biome, known);
               }
               v = known;
            }
            this.ids[i] = v;
         }
         return v < 0 ? null : this.kinds.get(v - 1);
      }

      int category(int i) {
         return FeatureTracer.category(this.biome(i));
      }

      /** The nearest cell to {@code seed} (within {@code reach} cells) that passes the test, or -1. */
      int near(int seed, int reach, IntPredicate test) {
         int sx = seed % this.size;
         int sz = seed / this.size;
         int best = -1;
         int bestD = Integer.MAX_VALUE;
         for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
               int x = sx + dx;
               int z = sz + dz;
               int d = dx * dx + dz * dz;
               if (x < 0 || z < 0 || x >= this.size || z >= this.size || d >= bestD) {
                  continue;
               }
               int i = z * this.size + x;
               if (test.test(i)) {
                  best = i;
                  bestD = d;
               }
            }
         }
         return best;
      }

      /** World rings (blocks) of a mask's outline, simplified. */
      List<List<double[]>> rings(BitSet mask, double epsilonCells) {
         List<List<double[]>> out = new ArrayList<>();
         for (int[] ring : Raster.outline(this.size, mask)) {
            List<double[]> points = new ArrayList<>(ring.length / 2 + 1);
            for (int k = 0; k + 1 < ring.length; k += 2) {
               points.add(new double[]{this.ox + ring[k] * (double)this.step, this.oz + ring[k + 1] * (double)this.step});
            }
            points.add(points.get(0));
            List<double[]> simple = Raster.simplify(points, epsilonCells * this.step);
            simple.remove(simple.size() - 1);
            if (simple.size() >= 3) {
               out.add(simple);
            }
         }
         return out;
      }

      /** Inside point furthest from the mask's edge: where an area's name goes. */
      int pole(BitSet mask) {
         float[] d = Raster.distance(this.size, mask);
         // the grid border counts as edge here, so the name stays inside what was searched
         int best = mask.nextSetBit(0);
         float bestD = -1.0F;
         for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
            int x = i % this.size;
            int z = i / this.size;
            float v = Math.min(d[i], Math.min(Math.min(x + 1, z + 1), Math.min(this.size - x, this.size - z)));
            if (v > bestD) {
               bestD = v;
               best = i;
            }
         }
         return best;
      }
   }

   // ------------------------------------------------------------------ rivers

   /** One stretch of river centre line between two forks (or a fork and an end). */
   private static final class Edge {
      int a;
      int b;
      int[] cells;
      float width;
      boolean claimed;
      /** Widest point (cells from the bank to the centre), which is where a spur leaves the main stream. */
      float widest;
   }

   /**
    * The river under the click, followed both ways. At a fork it carries on along the branch that continues most
    * straight, but stops when it is the side branch itself (the other two line up better), when the next stretch is
    * much wider (it has reached a bigger river), or when the next stretch already belongs to a named river.
    */
   public static CompletableFuture<Result> river(Sampler sampler, double x, double z, double reach, List<MapObject> named) {
      return CompletableFuture.supplyAsync(() -> traceRiver(sampler, x, z, reach, named), EXEC);
   }

   /** The river's stretches from the one under {@code seed}, in order along the river. */
   record Chain(float[] dist, List<Edge> edges, Set<Edge> used, Edge start, Deque<int[]> cells, BitSet skel) {
   }

   static Chain followRiver(int size, BitSet mask, int seed, IntPredicate claimedAt) {
      float[] dist = Raster.distance(size, mask);
      BitSet skel = Raster.skeleton(size, mask);
      if (skel.isEmpty()) {
         skel.set(seed);
      }

      // forks and ends: skeleton cells that are not plain middle-of-line cells, grouped into nodes
      int[] node = new int[size * size];
      Arrays.fill(node, -1);
      int nodes = 0;
      List<float[]> nodeAt = new ArrayList<>();
      for (int i = skel.nextSetBit(0); i >= 0; i = skel.nextSetBit(i + 1)) {
         if (node[i] >= 0 || Raster.crossings(skel, size, i) == 2) {
            continue;
         }
         // group touching fork cells into one node
         Deque<Integer> stack = new ArrayDeque<>();
         stack.push(i);
         node[i] = nodes;
         float sx = 0;
         float sz = 0;
         int count = 0;
         while (!stack.isEmpty()) {
            int c = stack.pop();
            sx += c % size;
            sz += c / size;
            count++;
            for (int n : Raster.neighbours(skel, size, c)) {
               if (node[n] < 0 && Raster.crossings(skel, size, n) != 2) {
                  node[n] = nodes;
                  stack.push(n);
               }
            }
         }
         nodeAt.add(new float[]{sx / count, sz / count});
         nodes++;
      }

      // stretches between nodes
      List<Edge> edges = new ArrayList<>();
      BitSet walked = new BitSet(size * size);
      for (int i = skel.nextSetBit(0); i >= 0; i = skel.nextSetBit(i + 1)) {
         if (node[i] < 0) {
            continue;
         }
         for (int first : Raster.neighbours(skel, size, i)) {
            if (node[first] >= 0 || walked.get(first)) {
               continue;
            }
            edges.add(walk(skel, size, node, nodeAt, walked, i, first, dist));
         }
      }
      // a loop with no fork at all (a ring of river), or a lone stretch
      for (int i = skel.nextSetBit(0); i >= 0; i = skel.nextSetBit(i + 1)) {
         if (node[i] < 0 && !walked.get(i)) {
            node[i] = nodeAt.size();
            nodeAt.add(new float[]{i % size, i / size});
            for (int first : Raster.neighbours(skel, size, i)) {
               if (node[first] < 0 && !walked.get(first)) {
                  edges.add(walk(skel, size, node, nodeAt, walked, i, first, dist));
                  break;
               }
            }
         }
      }
      if (edges.isEmpty()) {
         return null;
      }

      nodes = nodeAt.size();
      int before = edges.size();
      edges = prune(edges, nodes);
      debug("river mask " + mask.cardinality() + " skeleton " + skel.cardinality() + " nodes " + nodes + " edges " + before + " -> " + edges.size());
      List<List<Edge>> at = new ArrayList<>();
      for (int n = 0; n < nodes; n++) {
         at.add(new ArrayList<>());
      }
      for (Edge edge : edges) {
         at.get(edge.a).add(edge);
         if (edge.b != edge.a) {
            at.get(edge.b).add(edge);
         }
      }

      // stretches that already belong to a named river
      for (Edge edge : edges) {
         edge.claimed = claimedAt.test(edge.cells[edge.cells.length / 2]);
      }

      // the stretch under the click
      Edge start = null;
      double bestD = Double.MAX_VALUE;
      // measured from the river cell nearest the click
      double cx = seed % size + 0.5;
      double cz = seed / size + 0.5;
      for (Edge edge : edges) {
         for (int c : edge.cells) {
            double d = Math.hypot(c % size + 0.5 - cx, c / size + 0.5 - cz);
            if (d < bestD) {
               bestD = d;
               start = edge;
            }
         }
      }
      // follow it both ways
      Deque<int[]> chain = new ArrayDeque<>();
      chain.add(start.cells);
      Set<Edge> used = new HashSet<>();
      used.add(start);
      for (int side = 0; side < 2; side++) {
         Edge incoming = start;
         int end = side == 0 ? start.b : start.a;
         int length = 0;
         while (length < 6000) {
            Edge next = continuation(incoming, end, at.get(end), used, nodeAt, size);
            if (next == null) {
               break;
            }
            used.add(next);
            int[] cells = next.a == end ? next.cells : reversed(next.cells);
            if (side == 0) {
               chain.addLast(cells);
            } else {
               chain.addFirst(reversed(cells));
            }
            length += cells.length;
            end = next.a == end ? next.b : next.a;
            incoming = next;
         }
      }

      return new Chain(dist, edges, used, start, chain, skel);
   }

   private static Result traceRiver(Sampler sampler, double x, double z, double reach, List<MapObject> named) {
      Field field = new Field(sampler, x, z, RIVER_STEP, RIVER_RADIUS);
      int size = field.size;
      int click = field.cell(x, z);
      int seed = field.near(click, Math.clamp((int)Math.ceil(reach / RIVER_STEP), 2, 48), i -> field.category(i) == RIVER);
      if (seed < 0) {
         return Result.fail("screen.voxymapaddon.feature.no_river");
      }
      BitSet mask = Raster.flood(size, seed, i -> field.category(i) == RIVER, RIVER_CAP);
      Chain followed = followRiver(size, mask, seed, cell -> {
         double wx = field.worldX(cell);
         double wz = field.worldZ(cell);
         for (MapObject river : named) {
            if (river.line != null && distanceTo(river.line, wx, wz) <= river.width / 2.0 + RIVER_STEP * 2) {
               return true;
            }
         }
         return false;
      });
      if (followed == null) {
         return Result.fail("screen.voxymapaddon.feature.no_river");
      }
      if (followed.start().claimed) {
         int mid = followed.start().cells[followed.start().cells.length / 2];
         for (MapObject river : named) {
            if (river.line != null && distanceTo(river.line, field.worldX(mid), field.worldZ(mid)) <= river.width / 2.0 + RIVER_STEP * 2) {
               return Result.fail("screen.voxymapaddon.feature.river_named", river.name);
            }
         }
      }
      if (Boolean.getBoolean("voxymap.tracerDebug")) {
         dumpRiver(size, mask, followed.skel(), followed.edges(), followed.used(), seed, "tracer-river.png");
      }
      List<Edge> edges = followed.edges();
      Set<Edge> used = followed.used();
      Deque<int[]> chain = followed.cells();

      // centre line in blocks
      List<double[]> points = new ArrayList<>();
      for (int[] cells : chain) {
         for (int c : cells) {
            double[] p = {field.worldX(c), field.worldZ(c)};
            if (points.isEmpty() || points.get(points.size() - 1)[0] != p[0] || points.get(points.size() - 1)[1] != p[1]) {
               points.add(p);
            }
         }
      }
      if (points.size() < 2) {
         return Result.fail("screen.voxymapaddon.feature.no_river");
      }
      List<double[]> line = Raster.simplify(Raster.chaikin(Raster.simplify(points, RIVER_STEP * 0.75), 2), RIVER_STEP * 0.5);

      // the water that belongs to the chosen stretches: each river cell goes to its nearest centre line cell
      BitSet region = nearestTo(size, mask, edges, used);
      double width = 0.0;
      int widthCount = 0;
      double length = 0.0;
      for (Edge edge : used) {
         width += edge.width * edge.cells.length;
         widthCount += edge.cells.length;
      }
      for (int i = 1; i < line.size(); i++) {
         length += Math.hypot(line.get(i)[0] - line.get(i - 1)[0], line.get(i)[1] - line.get(i - 1)[1]);
      }
      width = Math.max(RIVER_STEP, 2.0 * width / Math.max(1, widthCount) * RIVER_STEP);

      MapObject values = new MapObject();
      values.type = MapObjectType.RIVER.name();
      values.size = (length < 384 ? ObjectSize.STREAM : length > 3000 && width >= 16 ? ObjectSize.GREAT_RIVER : ObjectSize.RIVER).name();
      values.geometry = MapObjectType.Geometry.LINE.name();
      values.line = line;
      values.width = Math.round(width);
      values.rings = field.rings(region, 0.75);
      values.hideDot = true;
      double[] mid = along(line, length / 2.0);
      values.x = Math.round(mid[0]);
      values.y = SEA_LEVEL;
      values.z = Math.round(mid[1]);
      values.source = biomeId(field.biome(seed));
      return new Result(values, null, null);
   }

   static void dumpRiver(int size, BitSet mask, BitSet skel, List<Edge> edges, Set<Edge> used, int seed, String file) {
      int x0 = size;
      int z0 = size;
      int x1 = 0;
      int z1 = 0;
      for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
         x0 = Math.min(x0, i % size);
         z0 = Math.min(z0, i / size);
         x1 = Math.max(x1, i % size);
         z1 = Math.max(z1, i / size);
      }
      java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(x1 - x0 + 1, z1 - z0 + 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
      for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
         image.setRGB(i % size - x0, i / size - z0, 0x305070);
      }
      for (Edge edge : edges) {
         int color = used.contains(edge) ? 0xFF3030 : 0xE0E0E0;
         for (int c : edge.cells) {
            image.setRGB(c % size - x0, c / size - z0, color);
         }
      }
      for (int i = skel.nextSetBit(0); i >= 0; i = skel.nextSetBit(i + 1)) {
         if ((image.getRGB(i % size - x0, i / size - z0) & 0xFFFFFF) == 0x305070) {
            image.setRGB(i % size - x0, i / size - z0, 0x707070);
         }
      }
      image.setRGB(seed % size - x0, seed / size - z0, 0x00FF00);
      try {
         javax.imageio.ImageIO.write(image, "png", new java.io.File(file));
      } catch (java.io.IOException e) {
         debug("dump failed " + e);
      }
   }

   static boolean verbose = Boolean.getBoolean("voxymap.tracerDebug");

   private static void debug(String message) {
      if (verbose) {
         System.out.println("[tracer] " + message);
      }
   }

   private static Edge walk(BitSet skel, int size, int[] node, List<float[]> nodeAt, BitSet walked, int from, int first, float[] dist) {
      int[] cells = new int[64];
      int n = 0;
      cells[n++] = from;
      int prev = from;
      int cur = first;
      while (true) {
         if (n == cells.length) {
            cells = Arrays.copyOf(cells, n * 2);
         }
         cells[n++] = cur;
         if (node[cur] >= 0) {
            break;
         }
         walked.set(cur);
         int next = -1;
         for (int c : Raster.neighbours(skel, size, cur)) {
            if (c == prev) {
               continue;
            }
            if (node[c] >= 0 && (node[c] != node[from] || n > 3)) {
               next = c;
               break;
            }
            if (node[c] < 0 && !walked.get(c) && next < 0) {
               next = c;
            }
         }
         if (next < 0) {
            // ran out without reaching a fork or end: this cell is an end of its own
            node[cur] = nodeAt.size();
            nodeAt.add(new float[]{cur % size, cur / size});
            break;
         }
         prev = cur;
         cur = next;
      }
      Edge edge = new Edge();
      edge.a = node[from];
      edge.b = node[cur];
      edge.cells = Arrays.copyOf(cells, n);
      float[] widths = new float[n];
      for (int i = 0; i < n; i++) {
         widths[i] = dist[edge.cells[i]];
      }
      Arrays.sort(widths);
      edge.width = widths[n / 2];
      edge.widest = widths[n - 1];
      return edge;
   }

   /** Drops short spurs the thinning leaves on a lumpy bank. */
   private static List<Edge> prune(List<Edge> edges, int nodes) {
      int[] degree = new int[nodes];
      for (int round = 0; round < 20; round++) {
         Arrays.fill(degree, 0);
         for (Edge edge : edges) {
            degree[edge.a]++;
            degree[edge.b]++;
         }
         List<Edge> out = new ArrayList<>();
         for (Edge edge : edges) {
            boolean leaf = degree[edge.a] == 1 || degree[edge.b] == 1;
            boolean fork = degree[edge.a] >= 3 || degree[edge.b] >= 3;
            // a spur: a dead-end branch not much longer than the river is wide where it leaves
            if (leaf && fork && edge.cells.length < Math.max(4.0F, Math.min(edge.widest, 40.0F) * 2.5F + 3.0F)) {
               continue;
            }
            out.add(edge);
         }
         if (out.size() == edges.size()) {
            break;
         }
         edges = out;
      }
      return edges;
   }

   /** The stretch the river carries on into at a node, or null where it ends here. */
   private static Edge continuation(Edge incoming, int node, List<Edge> here, Set<Edge> used, List<float[]> nodeAt, int size) {
      List<Edge> others = new ArrayList<>();
      for (Edge edge : here) {
         if (edge != incoming && !used.contains(edge)) {
            others.add(edge);
         }
      }
      if (others.isEmpty()) {
         debug("stop: end node, degree " + here.size());
         return null;
      }
      if (others.size() == 1 && here.size() == 2) {
         // no fork here any more (its spur was pruned): just a bend
         Edge only = others.get(0);
         if (only.claimed) {
            debug("stop: claimed");
            return null;
         }
         return only;
      }
      float[] in = direction(incoming, node, nodeAt, size);
      Edge best = null;
      double bestAlign = -2.0;
      for (Edge edge : others) {
         float[] d = direction(edge, node, nodeAt, size);
         double align = -(in[0] * d[0] + in[1] * d[1]);
         if (align > bestAlign) {
            bestAlign = align;
            best = edge;
         }
      }
      // are we the side branch? the other two run on through each other better than we run into either
      for (int i = 0; i < others.size(); i++) {
         for (int j = i + 1; j < others.size(); j++) {
            float[] a = direction(others.get(i), node, nodeAt, size);
            float[] b = direction(others.get(j), node, nodeAt, size);
            double through = -(a[0] * b[0] + a[1] * b[1]);
            boolean bigger = Math.min(others.get(i).width, others.get(j).width) >= incoming.width * 0.9F;
            if (through > bestAlign + 0.15 && bigger) {
               debug("stop: side branch, through " + through + " vs " + bestAlign);
               return null;
            }
         }
      }
      // flowed into a much bigger river
      if (best.width > incoming.width * 1.6F && best.width - incoming.width >= 1.5F) {
         debug("stop: wider " + best.width + " vs " + incoming.width);
         return null;
      }
      if (best.claimed || bestAlign < 0.0) {
         debug("stop: claimed " + best.claimed + " align " + bestAlign);
         return null;
      }
      debug("on: " + best.cells.length + " cells, width " + best.width + ", align " + bestAlign + ", others " + others.size());
      return best;
   }

   /** Unit direction from a node out along an edge, measured some way along so a bumpy fork does not skew it. */
   private static float[] direction(Edge edge, int node, List<float[]> nodeAt, int size) {
      int[] cells = edge.a == node ? edge.cells : reversed(edge.cells);
      int k = Math.min(cells.length - 1, Math.max(3, (int)(edge.width * 2.0F) + 4));
      float[] origin = nodeAt.get(node);
      float dx = cells[k] % size - origin[0];
      float dz = cells[k] / size - origin[1];
      float len = (float)Math.hypot(dx, dz);
      if (len < 1.0E-3F) {
         return new float[]{0.0F, 0.0F};
      }
      return new float[]{dx / len, dz / len};
   }

   private static int[] reversed(int[] cells) {
      int[] out = new int[cells.length];
      for (int i = 0; i < cells.length; i++) {
         out[i] = cells[cells.length - 1 - i];
      }
      return out;
   }

   /** Mask cells whose nearest centre line cell (through the water) is on one of the chosen stretches. */
   private static BitSet nearestTo(int size, BitSet mask, List<Edge> edges, Set<Edge> chosen) {
      int[] owner = new int[size * size];
      Arrays.fill(owner, -1);
      int[] queue = new int[Math.max(16, mask.cardinality() + 16)];
      int head = 0;
      int tail = 0;
      for (int e = 0; e < edges.size(); e++) {
         for (int c : edges.get(e).cells) {
            if (owner[c] < 0 && mask.get(c)) {
               owner[c] = e;
               queue[tail++] = c;
            }
         }
      }
      // the chosen stretches claim their own cells over neighbours that share a fork cell
      for (int e = 0; e < edges.size(); e++) {
         if (chosen.contains(edges.get(e))) {
            for (int c : edges.get(e).cells) {
               owner[c] = e;
            }
         }
      }
      int[] dx = {1, -1, 0, 0};
      int[] dz = {0, 0, 1, -1};
      while (head < tail) {
         int i = queue[head++];
         int x = i % size;
         int z = i / size;
         for (int d = 0; d < 4; d++) {
            int nx = x + dx[d];
            int nz = z + dz[d];
            if (nx < 0 || nz < 0 || nx >= size || nz >= size) {
               continue;
            }
            int n = nz * size + nx;
            if (owner[n] < 0 && mask.get(n)) {
               owner[n] = owner[i];
               queue[tail++] = n;
            }
         }
      }
      BitSet out = new BitSet(size * size);
      for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
         if (owner[i] >= 0 && chosen.contains(edges.get(owner[i]))) {
            out.set(i);
         }
      }
      return out;
   }

   static double distanceTo(List<double[]> line, double x, double z) {
      double best = Double.MAX_VALUE;
      for (int i = 0; i + 1 < line.size(); i++) {
         double[] a = line.get(i);
         double[] b = line.get(i + 1);
         double dx = b[0] - a[0];
         double dz = b[1] - a[1];
         double len2 = dx * dx + dz * dz;
         double t = len2 < 1.0E-9 ? 0.0 : Math.clamp(((x - a[0]) * dx + (z - a[1]) * dz) / len2, 0.0, 1.0);
         best = Math.min(best, Math.hypot(a[0] + dx * t - x, a[1] + dz * t - z));
      }
      return best;
   }

   private static double[] along(List<double[]> line, double s) {
      for (int i = 0; i + 1 < line.size(); i++) {
         double[] a = line.get(i);
         double[] b = line.get(i + 1);
         double seg = Math.hypot(b[0] - a[0], b[1] - a[1]);
         if (s <= seg || i + 2 == line.size()) {
            double t = seg < 1.0E-9 ? 0.0 : Math.clamp(s / seg, 0.0, 1.0);
            return new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
         }
         s -= seg;
      }
      return line.get(0).clone();
   }

   // ------------------------------------------------------------------ seas

   /**
    * The sea under the click. Ocean cells further than half a strait from land are the open water of each basin;
    * every other ocean cell joins the basin it reaches first, so a channel narrower than {@link #STRAIT} is where one
    * sea ends and the next begins. Basins with only a little open water are bays of their neighbour.
    */
   public static CompletableFuture<Result> sea(Sampler sampler, double x, double z, double reach) {
      return CompletableFuture.supplyAsync(() -> traceSea(sampler, x, z, reach), EXEC);
   }

   private static Result traceSea(Sampler sampler, double x, double z, double reach) {
      Field field = new Field(sampler, x, z, OCEAN_STEP, OCEAN_RADIUS);
      int size = field.size;
      int click = field.cell(x, z);
      int seed = field.near(click, Math.clamp((int)Math.ceil(reach / OCEAN_STEP), 2, 12), i -> field.category(i) == OCEAN);
      if (seed < 0) {
         return Result.fail("screen.voxymapaddon.feature.no_sea");
      }
      BitSet water = Raster.flood(size, seed, i -> field.category(i) == OCEAN, OCEAN_CAP);
      float[] dist = Raster.distance(size, water);
      float half = STRAIT / 2.0F / OCEAN_STEP;
      BitSet open = new BitSet(size * size);
      for (int i = water.nextSetBit(0); i >= 0; i = water.nextSetBit(i + 1)) {
         if (dist[i] > half) {
            open.set(i);
         }
      }
      // basins: separate patches of open water, big enough to count
      int[] basin = new int[size * size];
      Arrays.fill(basin, -1);
      int[] queue = new int[water.cardinality() + 16];
      int head = 0;
      int tail = 0;
      int basins = 0;
      int minimum = Math.max(8, (int)(half * half));
      for (int i = open.nextSetBit(0); i >= 0; i = open.nextSetBit(i + 1)) {
         if (basin[i] >= 0) {
            continue;
         }
         BitSet patch = Raster.flood(size, i, c -> open.get(c) && basin[c] < 0, Integer.MAX_VALUE);
         boolean keep = patch.cardinality() >= minimum;
         for (int c = patch.nextSetBit(0); c >= 0; c = patch.nextSetBit(c + 1)) {
            basin[c] = keep ? basins : Integer.MAX_VALUE;
         }
         if (keep) {
            for (int c = patch.nextSetBit(0); c >= 0; c = patch.nextSetBit(c + 1)) {
               queue[tail++] = c;
            }
            basins++;
         }
      }
      for (int i = 0; i < basin.length; i++) {
         if (basin[i] == Integer.MAX_VALUE) {
            basin[i] = -1;
         }
      }
      BitSet region;
      if (basins == 0) {
         region = water;
      } else {
         // grow the basins through the water together, so each cell joins the nearest one
         int[] dx = {1, -1, 0, 0, 1, 1, -1, -1};
         int[] dz = {0, 0, 1, -1, 1, -1, 1, -1};
         while (head < tail) {
            int i = queue[head++];
            int cx = i % size;
            int cz = i / size;
            for (int d = 0; d < 8; d++) {
               int nx = cx + dx[d];
               int nz = cz + dz[d];
               if (nx < 0 || nz < 0 || nx >= size || nz >= size) {
                  continue;
               }
               int n = nz * size + nx;
               if (basin[n] < 0 && water.get(n)) {
                  basin[n] = basin[i];
                  queue[tail++] = n;
               }
            }
         }
         int mine = basin[seed];
         region = new BitSet(size * size);
         for (int i = water.nextSetBit(0); i >= 0; i = water.nextSetBit(i + 1)) {
            if (basin[i] == mine) {
               region.set(i);
            }
         }
      }
      return new Result(area(field, region, true, field.biome(seed)), null, null);
   }

   /** A WATER or REGION object for a mask, its name at the point furthest inside. */
   private static MapObject area(Field field, BitSet region, boolean water, Holder<Biome> biome) {
      int pole = field.pole(region);
      double blocks = (double)region.cardinality() * field.step * field.step;
      MapObject values = new MapObject();
      values.geometry = MapObjectType.Geometry.AREA.name();
      values.rings = field.rings(region, 0.8);
      values.hideDot = true;
      values.x = Math.round(field.worldX(pole));
      values.y = SEA_LEVEL;
      values.z = Math.round(field.worldZ(pole));
      if (water) {
         values.type = MapObjectType.WATER.name();
         ObjectSize size = blocks > 9_000_000 ? ObjectSize.OCEAN : blocks > 600_000 ? ObjectSize.SEA : ObjectSize.LAKE;
         values.size = size.name();
         values.source = category(biome) == OCEAN && size == ObjectSize.LAKE ? "bay" : biomeId(biome);
      } else {
         values.type = MapObjectType.REGION.name();
         values.size = (blocks > 4_000_000 ? ObjectSize.LAND : ObjectSize.AREA).name();
         values.source = biomeId(biome);
      }
      return values;
   }

   // ------------------------------------------------------------------ peaks

   /** The top of the hill under the click: steps uphill, in ever smaller steps, until nothing around is higher. */
   public static CompletableFuture<Result> peak(Heights heights, double x, double z, List<MapObject> named) {
      return CompletableFuture.supplyAsync(() -> {
         int px = (int)Math.floor(x);
         int pz = (int)Math.floor(z);
         int h = heights.height(px, pz);
         if (h == Integer.MIN_VALUE) {
            return Result.fail("screen.voxymapaddon.feature.unknown");
         }
         int budget = 1500;
         for (int step = 32; step >= 1 && budget > 0; step /= 2) {
            boolean moved = true;
            while (moved && budget > 0) {
               moved = false;
               int bx = px;
               int bz = pz;
               int bh = h;
               for (int d = 0; d < 8; d++) {
                  int nx = px + (d == 0 || d == 4 || d == 5 ? step : d == 1 || d == 6 || d == 7 ? -step : 0);
                  int nz = pz + (d == 2 || d == 4 || d == 6 ? step : d == 3 || d == 5 || d == 7 ? -step : 0);
                  int nh = heights.height(nx, nz);
                  budget--;
                  if (nh > bh) {
                     bh = nh;
                     bx = nx;
                     bz = nz;
                  }
               }
               if (bh > h) {
                  px = bx;
                  pz = bz;
                  h = bh;
                  moved = true;
               }
            }
         }
         for (MapObject other : named) {
            if (other.kind() == MapObjectType.PEAK && Math.hypot(other.x - px, other.z - pz) < 48.0) {
               return Result.fail("screen.voxymapaddon.feature.peak_named", other.name);
            }
         }
         MapObject values = new MapObject();
         values.type = MapObjectType.PEAK.name();
         values.size = (h >= 150 ? ObjectSize.MOUNTAIN : ObjectSize.HILL).name();
         values.x = px;
         values.y = h;
         values.z = pz;
         return new Result(values, null, null);
      }, EXEC);
   }

   // ------------------------------------------------------------------ magic wand
   /**
    * The shape with the same-biome patch under (x, z) added or taken away, for the shape editor. The patch is found on
    * a grid around the click (and the shape), as fine as the shape allows.
    */
   public static CompletableFuture<List<List<double[]>>> wandEdit(Sampler sampler, List<List<double[]>> rings, double x, double z, boolean removes) {
      return CompletableFuture.supplyAsync(() -> {
         double[] box = ShapeOps.bounds(rings);
         double minX = box == null ? x : Math.min(box[0], x);
         double minZ = box == null ? z : Math.min(box[1], z);
         double maxX = box == null ? x : Math.max(box[2], x);
         double maxZ = box == null ? z : Math.max(box[3], z);
         double half = Math.max(maxX - minX, maxZ - minZ) / 2.0 + WAND_RADIUS * WAND_STEP / 2.0;
         int step = WAND_STEP;
         while (half / step > 512 && step < 64) {
            step *= 2;
         }
         int radius = (int)Math.ceil(half / step);
         Field field = new Field(sampler, (minX + maxX) / 2.0, (minZ + maxZ) / 2.0, step, radius);
         int cell = field.cell(x, z);
         if (cell < 0) {
            return null;
         }
         Holder<Biome> at = field.biome(cell);
         if (at == null) {
            return null;
         }
         int category = category(at);
         IntPredicate same = category == LAND ? i -> at.equals(field.biome(i)) : i -> field.category(i) == category;
         BitSet patch = Raster.flood(field.size, cell, same, WAND_CAP);
         BitSet mask = rings == null || rings.isEmpty() ? new BitSet() : Raster.fill(rings, field.ox, field.oz, step, field.size);
         if (removes) {
            mask.andNot(patch);
         } else {
            mask.or(patch);
         }
         return field.rings(mask, 0.8);
      }, EXEC);
   }


   /**
    * A selection built from clicks, like a paint program's magic wand: each click takes the connected patch of the
    * same biome (any ocean counts as the same, any river too), and adds it to the selection or takes it away.
    */
   public static final class Wand {
      private static final int HISTORY = 40;
      private final Sampler sampler;
      private Field field;
      private BitSet selection;
      private List<List<double[]>> startRings;
      private final Deque<BitSet> history = new ArrayDeque<>();
      private Holder<Biome> biome;
      /** Margin in steps of about 8 blocks: positive grows the shape, negative trims it. */
      private volatile int grow;
      /** Clicks below this many in the history are not undone (the shape a form started with). */
      private volatile int floor;

      public Wand(Sampler sampler, double x, double z) {
         this.sampler = sampler;
         this.field = new Field(sampler, x, z, WAND_STEP, WAND_RADIUS);
         this.selection = new BitSet(this.field.size * this.field.size);
      }

      /** A wand that starts from a shape already drawn (its rings), to add to, trim or widen. */
      public Wand(Sampler sampler, List<List<double[]>> rings) {
         this.sampler = sampler;
         this.startRings = rings;
      }

      /** Builds the grid from the starting shape, on the tracer thread. */
      private void prepare() {
         if (this.field != null) {
            return;
         }
         double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
         for (List<double[]> ring : this.startRings) {
            for (double[] p : ring) {
               b[0] = Math.min(b[0], p[0]);
               b[1] = Math.min(b[1], p[1]);
               b[2] = Math.max(b[2], p[0]);
               b[3] = Math.max(b[3], p[1]);
            }
         }
         double half = Math.max(b[2] - b[0], b[3] - b[1]) / 2.0;
         // fine enough for the shape, with room around it to add more
         int step = 4;
         while (half / step + 128 > 512 && step < 64) {
            step *= 2;
         }
         int radius = Math.min(512, (int)Math.ceil(half / step) + 128);
         this.field = new Field(this.sampler, (b[0] + b[2]) / 2.0, (b[1] + b[3]) / 2.0, step, radius);
         this.selection = Raster.fill(this.startRings, this.field.ox, this.field.oz, step, this.field.size);
      }

      /** The margin now, in blocks. */
      public int marginBlocks() {
         int step = this.field == null ? WAND_STEP : this.field.step;
         return this.grow * this.cellsPerStep(step) * step;
      }

      private int cellsPerStep(int step) {
         return Math.max(1, Math.round(8.0F / step));
      }

      /**
       * @param mode 0 replace, 1 add, 2 take away
       * @return the selection as an object to preview and name, or a failure
       */
      public CompletableFuture<Result> click(double x, double z, int mode) {
         return CompletableFuture.supplyAsync(() -> {
            this.prepare();
            int cell = this.field.cell(x, z);
            if (cell < 0) {
               return Result.fail("screen.voxymapaddon.wand.too_far");
            }
            Holder<Biome> at = this.field.biome(cell);
            if (at == null) {
               return Result.fail("screen.voxymapaddon.feature.unknown");
            }
            int category = category(at);
            IntPredicate same = category == LAND ? i -> at.equals(this.field.biome(i)) : i -> this.field.category(i) == category;
            BitSet patch = Raster.flood(this.field.size, cell, same, WAND_CAP);
            this.history.push((BitSet)this.selection.clone());
            while (this.history.size() > HISTORY) {
               this.history.removeLast();
            }
            if (mode == 0) {
               this.selection.clear();
            }
            if (mode == 2) {
               this.selection.andNot(patch);
            } else {
               this.selection.or(patch);
               if (this.biome == null || mode == 0) {
                  this.biome = at;
               }
            }
            return this.result();
         }, EXEC);
      }

      /** Takes back the last click. */
      public CompletableFuture<Result> undo() {
         return CompletableFuture.supplyAsync(() -> {
            this.prepare();
            if (this.history.size() <= this.floor) {
               return Result.fail("screen.voxymapaddon.object.wand.nothing");
            }
            this.selection = this.history.pop();
            return this.result();
         }, EXEC);
      }

      public boolean canUndo() {
         return this.history.size() > this.floor;
      }

      /** What is selected now stays: Undo goes back no further. */
      public void keep() {
         CompletableFuture.runAsync(() -> this.floor = this.history.size(), EXEC).join();
      }

      /** Widens (positive) or trims (negative) the margin around the shape by one step. */
      public CompletableFuture<Result> grow(int delta) {
         this.grow = Math.clamp(this.grow + delta, -16, 48);
         return CompletableFuture.supplyAsync(() -> {
            this.prepare();
            return this.result();
         }, EXEC);
      }

      /** The selection with its margin. */
      private BitSet shaped() {
         int cells = this.grow * this.cellsPerStep(this.field.step);
         if (cells == 0) {
            return this.selection;
         }
         int size = this.field.size;
         if (cells > 0) {
            BitSet outside = new BitSet(size * size);
            outside.set(0, size * size);
            outside.andNot(this.selection);
            float[] d = Raster.distance(size, outside);
            BitSet out = (BitSet)this.selection.clone();
            for (int i = outside.nextSetBit(0); i >= 0; i = outside.nextSetBit(i + 1)) {
               if (d[i] <= cells) {
                  out.set(i);
               }
            }
            return out;
         }
         float[] d = Raster.distance(size, this.selection);
         BitSet out = new BitSet(size * size);
         for (int i = this.selection.nextSetBit(0); i >= 0; i = this.selection.nextSetBit(i + 1)) {
            if (d[i] > -cells) {
               out.set(i);
            }
         }
         return out;
      }

      private Result result() {
         BitSet shape = this.shaped();
         if (shape.isEmpty()) {
            return Result.fail("screen.voxymapaddon.wand.empty");
         }
         int category = category(this.biome);
         return new Result(area(this.field, shape, category == OCEAN || category == RIVER, this.biome), null, null);
      }
   }
}
