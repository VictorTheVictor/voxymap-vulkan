package dev.aell.voxymapaddon.client.bobby;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Data saved before worlds were told apart sits under one id per dimension, shared by every world. The first world
 * opened after the update takes it over (its places and waypoints), once: after that the shared id is empty.
 */
final class LegacyWorlds {
   private static final Set<String> CHECKED = ConcurrentHashMap.newKeySet();

   private LegacyWorlds() {
   }

   static void claim(WorldId id) {
      if (id.world == null || id.biomeSeed != 0L) {
         return;
      }
      String now = id.getWorldId();
      if (!CHECKED.add(now)) {
         return;
      }
      String legacy = id.legacyWorldId();
      try {
         int objects = dev.aell.voxymapaddon.client.objects.MapObjectStore.moveWorld(legacy, now);
         int waypoints = dev.aell.voxymapaddon.client.map.WaypointManager.moveWorld(legacy, now);
         dev.aell.voxymapaddon.client.map.WaypointSyncSettings.moveWorld(legacy, now);
         if (objects + waypoints > 0) {
            dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.info("[VoxyMap] Moved {} places and {} waypoints saved before worlds were kept apart to {} ({})",
               objects, waypoints, id.world, id.key.identifier());
         }
      } catch (RuntimeException e) {
         dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.warn("[VoxyMap] Could not move old world data", e);
      }
   }
}
