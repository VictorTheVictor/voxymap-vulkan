package dev.aell.voxymapaddon.client.objects;

/**
 * A named place laid over the map (a settlement for now). Objects nest: {@code parentId} names the object this one
 * belongs to (a village in a city's area, later streets in a town), so they can be managed as a tree.
 *
 * <p>The label is drawn at the point by default. With {@code labelA} and {@code labelB} set (world x, y, z) it runs
 * from A to B instead, and with {@code labelC} as well it bends through C, so a name can follow a mountain range.
 */
public final class MapObject {
   public String id;
   public String worldId;
   public String type;
   public String size;
   public String name;
   public double x;
   public double y;
   public double z;
   /** The object this one is part of, or null. */
   public String parentId;
   /** Label text size, multiplying the size's own scale. */
   public float labelScale = 1.0F;
   /** Draw only the name, no dot. */
   public boolean hideDot;
   public double[] labelA;
   public double[] labelB;
   public double[] labelC;
   /** Found by the mod (a village from the seed...) rather than placed by hand. */
   public boolean auto;
   /** What it was made from, unique per world for found objects: "village@12,-40", "river@...". */
   public String key;
   /** Detail of the source, such as the village structure ("minecraft:village_desert"). */
   public String source;
   /** Shape: null or "POINT", "LINE", "AREA" (see {@link MapObjectType.Geometry}). */
   public String geometry;
   /** LINE: points as {x, z}, and the width in blocks. */
   public java.util.List<double[]> line;
   public double width;
   /** AREA: rings of {x, z} points, filled even-odd. */
   public java.util.List<java.util.List<double[]>> rings;

   public MapObject() {
   }

   public MapObjectType kind() {
      return MapObjectType.parse(this.type);
   }

   public ObjectSize objectSize() {
      return ObjectSize.parse(this.size);
   }

   public MapObjectType.Geometry shape() {
      if ("LINE".equals(this.geometry) && this.line != null && this.line.size() >= 2) {
         return MapObjectType.Geometry.LINE;
      }
      if ("AREA".equals(this.geometry) && this.rings != null && !this.rings.isEmpty()) {
         return MapObjectType.Geometry.AREA;
      }
      return MapObjectType.Geometry.POINT;
   }

   /** {minX, minZ, maxX, maxZ} of the shape (the point itself for a point). */
   public double[] bounds() {
      double[] b = {this.x, this.z, this.x, this.z};
      switch (this.shape()) {
         case LINE -> grow(b, this.line);
         case AREA -> this.rings.forEach(ring -> grow(b, ring));
         default -> {
         }
      }
      return b;
   }

   private static void grow(double[] b, java.util.List<double[]> points) {
      for (double[] p : points) {
         b[0] = Math.min(b[0], p[0]);
         b[1] = Math.min(b[1], p[1]);
         b[2] = Math.max(b[2], p[0]);
         b[3] = Math.max(b[3], p[1]);
      }
   }

   private static java.util.List<double[]> copyPoints(java.util.List<double[]> points) {
      if (points == null) {
         return null;
      }
      java.util.List<double[]> out = new java.util.ArrayList<>(points.size());
      for (double[] p : points) {
         out.add(p.clone());
      }
      return out;
   }

   private static java.util.List<java.util.List<double[]>> copyRings(java.util.List<java.util.List<double[]>> rings) {
      if (rings == null) {
         return null;
      }
      java.util.List<java.util.List<double[]>> out = new java.util.ArrayList<>(rings.size());
      for (java.util.List<double[]> ring : rings) {
         out.add(copyPoints(ring));
      }
      return out;
   }

   public boolean hasPath() {
      return this.labelA != null && this.labelB != null;
   }

   public float scale() {
      return this.objectSize().textScale * (this.labelScale > 0.0F ? this.labelScale : 1.0F);
   }

   public MapObject copy() {
      MapObject out = new MapObject();
      out.id = this.id;
      out.worldId = this.worldId;
      out.type = this.type;
      out.size = this.size;
      out.name = this.name;
      out.x = this.x;
      out.y = this.y;
      out.z = this.z;
      out.parentId = this.parentId;
      out.labelScale = this.labelScale;
      out.hideDot = this.hideDot;
      out.labelA = this.labelA == null ? null : this.labelA.clone();
      out.labelB = this.labelB == null ? null : this.labelB.clone();
      out.labelC = this.labelC == null ? null : this.labelC.clone();
      out.auto = this.auto;
      out.key = this.key;
      out.source = this.source;
      out.geometry = this.geometry;
      out.line = copyPoints(this.line);
      out.width = this.width;
      out.rings = copyRings(this.rings);
      return out;
   }

   /** Copies everything but id and world from {@code from}. */
   void takeValues(MapObject from) {
      this.type = from.type;
      this.size = from.size;
      this.name = from.name;
      this.x = from.x;
      this.y = from.y;
      this.z = from.z;
      this.parentId = from.parentId;
      this.labelScale = from.labelScale;
      this.hideDot = from.hideDot;
      this.labelA = from.labelA == null ? null : from.labelA.clone();
      this.labelB = from.labelB == null ? null : from.labelB.clone();
      this.labelC = from.labelC == null ? null : from.labelC.clone();
      this.geometry = from.geometry;
      this.line = copyPoints(from.line);
      this.width = from.width;
      this.rings = copyRings(from.rings);
   }
}
