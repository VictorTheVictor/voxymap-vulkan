package dev.aell.voxymapaddon.client.map;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public enum RadarCategory {
   HOSTILE(true, true, -43691),
   NEUTRAL(true, true, -14003),
   PASSIVE(true, true, -8586130),
   ITEMS(false, false, -1445121),
   PLAYERS(true, false, -40236);

   public static final List<RadarCategory> MARKER_DRAW_ORDER = List.of(ITEMS, PASSIVE, NEUTRAL, HOSTILE);
   private final boolean defaultShown;
   private final boolean mob;
   private final int color;

   private RadarCategory(boolean defaultShown, boolean mob, int color) {
      this.defaultShown = defaultShown;
      this.mob = mob;
      this.color = color;
   }

   public boolean mob() {
      return this.mob;
   }

   public int color() {
      return this.color;
   }

   public static Set<RadarCategory> defaults() {
      EnumSet<RadarCategory> shown = EnumSet.noneOf(RadarCategory.class);

      for (RadarCategory category : values()) {
         if (category.defaultShown) {
            shown.add(category);
         }
      }

      return shown;
   }
}
