package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.WaypointText;

final class MapGoto {
   private MapGoto() {
   }

   static MapGoto.Target parse(String text) {
      if (text == null) {
         return null;
      } else {
         String[] parts = text.trim().split("[\\s,;]+");
         if (parts.length == 2) {
            Integer x = WaypointText.parseCoordinate(parts[0]);
            Integer z = WaypointText.parseCoordinate(parts[1]);
            return x != null && z != null ? new MapGoto.Target(x, null, z) : null;
         } else if (parts.length != 3) {
            return null;
         } else {
            Integer x = WaypointText.parseCoordinate(parts[0]);
            Integer y = WaypointText.parseCoordinate(parts[1]);
            Integer z = WaypointText.parseCoordinate(parts[2]);
            return x != null && y != null && z != null ? new MapGoto.Target(x, y, z) : null;
         }
      }
   }

   static boolean allowedCharacter(int codePoint) {
      return Character.isDigit(codePoint) || codePoint == 45 || codePoint == 32 || codePoint == 44 || codePoint == 59;
   }

   record Target(int x, Integer y, int z) {
   }
}
