package dev.aell.voxymapaddon.client.objects;

import java.util.List;
import java.util.Locale;

/** Kinds of map object, each with its sizes and the shape it usually has. */
public enum MapObjectType {
   SETTLEMENT(Geometry.POINT, List.of(ObjectSize.VILLAGE, ObjectSize.TOWN, ObjectSize.CITY)),
   RIVER(Geometry.LINE, List.of(ObjectSize.STREAM, ObjectSize.RIVER, ObjectSize.GREAT_RIVER)),
   WATER(Geometry.AREA, List.of(ObjectSize.LAKE, ObjectSize.SEA, ObjectSize.OCEAN)),
   REGION(Geometry.AREA, List.of(ObjectSize.AREA, ObjectSize.LAND)),
   PEAK(Geometry.POINT, List.of(ObjectSize.HILL, ObjectSize.MOUNTAIN));

   /** How an object is laid on the map. */
   public enum Geometry {
      POINT,
      /** A polyline with a width in blocks (rivers, later streets). */
      LINE,
      /** Polygon rings, filled even-odd, so a ring inside another is a hole (an island in a lake). */
      AREA
   }

   private final Geometry geometry;
   private final List<ObjectSize> sizes;

   MapObjectType(Geometry geometry, List<ObjectSize> sizes) {
      this.geometry = geometry;
      this.sizes = sizes;
   }

   public Geometry geometry() {
      return this.geometry;
   }

   public List<ObjectSize> sizes() {
      return this.sizes;
   }

   public String translationKey() {
      return "screen.voxymapaddon.object.type." + this.name().toLowerCase(Locale.ROOT);
   }

   public static MapObjectType parse(String name) {
      for (MapObjectType type : values()) {
         if (type.name().equals(name)) {
            return type;
         }
      }
      return SETTLEMENT;
   }
}
