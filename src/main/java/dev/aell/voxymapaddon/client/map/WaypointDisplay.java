package dev.aell.voxymapaddon.client.map;

import java.util.Locale;

public enum WaypointDisplay {
   EVERYWHERE,
   MAPS,
   BIG_MAP,
   HIDDEN;

   public boolean shows(WaypointDisplay.Surface surface) {
      return switch (surface) {
         case WORLD -> this == EVERYWHERE;
         case MINIMAP -> this == EVERYWHERE || this == MAPS;
         case MAP -> this != HIDDEN;
      };
   }

   public WaypointDisplay next() {
      WaypointDisplay[] values = values();
      return values[(this.ordinal() + 1) % values.length];
   }

   public String key() {
      return this.name().toLowerCase(Locale.ROOT);
   }

   public String translationKey() {
      return "screen.voxymapaddon.waypoint.display." + this.key();
   }

   public String shortTranslationKey() {
      return this.translationKey() + ".short";
   }

   public String tooltipTranslationKey() {
      return this.translationKey() + ".tooltip";
   }

   public static WaypointDisplay parse(String value) {
      if (value == null) {
         return null;
      } else {
         String normalized = value.trim().toUpperCase(Locale.ROOT);

         for (WaypointDisplay display : values()) {
            if (display.name().equals(normalized)) {
               return display;
            }
         }

         return null;
      }
   }

   public static enum Surface {
      WORLD,
      MINIMAP,
      MAP;
   }
}
