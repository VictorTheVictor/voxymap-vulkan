package dev.aell.voxymapaddon.client.objects;

import java.util.List;

/** Kinds of map object. Only settlements for now; rivers, streets, regions and borders will follow. */
public enum MapObjectType {
   SETTLEMENT(List.of(ObjectSize.VILLAGE, ObjectSize.TOWN, ObjectSize.CITY));

   private final List<ObjectSize> sizes;

   MapObjectType(List<ObjectSize> sizes) {
      this.sizes = sizes;
   }

   public List<ObjectSize> sizes() {
      return this.sizes;
   }

   public String translationKey() {
      return "screen.voxymapaddon.object.type." + this.name().toLowerCase(java.util.Locale.ROOT);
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
