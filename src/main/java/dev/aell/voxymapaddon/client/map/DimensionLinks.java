package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public final class DimensionLinks {
   private static Object lastConnection;
   private static WaypointText.Dimension lastDimension;
   private static String lastWorldId;
   private static String cachedSourceId;
   private static WaypointText.Dimension cachedTarget;
   private static List<WaypointManager.Waypoint> cachedSource;
   private static List<DimensionLinks.Foreign> cachedForeign = List.of();
   private static int cachedPrefsVersion = -1;
   private static boolean failureLogged;

   private DimensionLinks() {
   }

   public static void tick(Minecraft minecraft) {
      Object connection = minecraft.getConnection();
      if (minecraft.level != null && connection != null) {
         String worldId = MinimapRenderer.currentWorldId(minecraft);
         WaypointText.Dimension dimension = WaypointChatShare.currentDimension(minecraft);
         if (worldId != null) {
            if (connection == lastConnection && lastWorldId != null && dimension != lastDimension) {
               if (lastDimension == WaypointText.Dimension.OVERWORLD && dimension == WaypointText.Dimension.NETHER) {
                  VoxyMapSettings.linkDimensions(lastWorldId, worldId);
               } else if (lastDimension == WaypointText.Dimension.NETHER && dimension == WaypointText.Dimension.OVERWORLD) {
                  VoxyMapSettings.linkDimensions(worldId, lastWorldId);
               }
            }

            lastConnection = connection;
            lastDimension = dimension;
            lastWorldId = worldId;
         }
      } else {
         lastConnection = null;
         lastDimension = null;
         lastWorldId = null;
      }
   }

   public static List<DimensionLinks.Foreign> foreignWaypoints(Minecraft minecraft) {
      if (VoxyMapSettings.otherDimensionWaypoints() && VoxyMapSettings.waypointsEnabled() && minecraft.level != null) {
         WaypointText.Dimension here = WaypointChatShare.currentDimension(minecraft);
         WaypointText.Dimension source = here == WaypointText.Dimension.NETHER
            ? WaypointText.Dimension.OVERWORLD
            : (here == WaypointText.Dimension.OVERWORLD ? WaypointText.Dimension.NETHER : null);
         if (source == null) {
            return List.of();
         } else {
            String sourceId = counterpartWorldId(minecraft.level, MinimapRenderer.currentWorldId(minecraft), here);
            if (sourceId == null) {
               return List.of();
            } else {
               List<WaypointManager.Waypoint> sourceWaypoints = WaypointManager.forWorld(sourceId);
               int prefsVersion = WaypointPrefs.version();
               if (sourceWaypoints == cachedSource && sourceId.equals(cachedSourceId) && here == cachedTarget && prefsVersion == cachedPrefsVersion) {
                  return cachedForeign;
               } else {
                  double factor = WaypointText.scaleFactor(source, here);
                  List<DimensionLinks.Foreign> converted = new ArrayList<>(sourceWaypoints.size());

                  for (WaypointManager.Waypoint waypoint : sourceWaypoints) {
                     if (!WaypointPrefs.hidden(waypoint.id())) {
                        converted.add(
                           new DimensionLinks.Foreign(
                              waypoint,
                              new WaypointManager.Waypoint(
                                 waypoint.id(),
                                 waypoint.name(),
                                 waypoint.x() * factor,
                                 waypoint.y(),
                                 waypoint.z() * factor,
                                 waypoint.color(),
                                 waypoint.shared()
                              ),
                              sourceId,
                              source
                           )
                        );
                     }
                  }

                  cachedSource = sourceWaypoints;
                  cachedSourceId = sourceId;
                  cachedTarget = here;
                  cachedPrefsVersion = prefsVersion;
                  cachedForeign = List.copyOf(converted);
                  return cachedForeign;
               }
            }
         }
      } else {
         return List.of();
      }
   }

   static String counterpartWorldId(Level level, String worldId, WaypointText.Dimension here) {
      if (worldId != null && here != null) {
         String linked = here == WaypointText.Dimension.NETHER
            ? VoxyMapSettings.linkedOverworld(worldId)
            : (here == WaypointText.Dimension.OVERWORLD ? VoxyMapSettings.linkedNether(worldId) : null);
         if (linked != null) {
            return linked;
         } else {
            ResourceKey<Level> target = here == WaypointText.Dimension.NETHER
               ? Level.OVERWORLD
               : (here == WaypointText.Dimension.OVERWORLD ? Level.NETHER : null);
            if (target == null) {
               return null;
            } else {
               try {
                  dev.aell.voxymapaddon.client.bobby.WorldId identifier = dev.aell.voxymapaddon.client.bobby.WorldId.of(level);
                  return identifier == null ? null : identifier.inDimension(target).getWorldId();
               } catch (LinkageError | RuntimeException var6) {
                  if (!failureLogged) {
                     failureLogged = true;
                     VoxyMapClient.LOGGER.warn("[VoxyMap] Could not work out the paired dimension's world id", var6);
                  }

                  return null;
               }
            }
         }
      } else {
         return null;
      }
   }

   public record Foreign(WaypointManager.Waypoint original, WaypointManager.Waypoint local, String sourceWorldId, WaypointText.Dimension source) {
   }
}
