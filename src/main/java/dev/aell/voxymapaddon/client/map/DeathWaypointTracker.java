package dev.aell.voxymapaddon.client.map;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class DeathWaypointTracker {
   private static final int DEATH_COLOR = -7659488;
   private static final int MAX_DEATH_WAYPOINTS = 5;
   private static float lastHealth = -1.0F;
   private static dev.aell.voxymapaddon.client.bobby.WorldId lastWorldId;

   private DeathWaypointTracker() {
   }

   public static void tick(Minecraft minecraft) {
      if (minecraft != null && minecraft.player != null && minecraft.level != null) {
         dev.aell.voxymapaddon.client.bobby.WorldId worldId = dev.aell.voxymapaddon.client.bobby.WorldId.of(minecraft.level);
         if (worldId == null) {
            lastHealth = -1.0F;
            lastWorldId = null;
         } else if (!worldId.equals(lastWorldId)) {
            lastWorldId = worldId;
            lastHealth = minecraft.player.getHealth();
         } else {
            float health = minecraft.player.getHealth();
            if (VoxyMapSettings.deathPointsEnabled() && lastHealth > 0.0F && health <= 0.0F) {
               String name = Component.translatable("screen.voxymapaddon.waypoint.death_name").getString();
               List<WaypointManager.Waypoint> previousDeaths = new ArrayList<>();

               for (WaypointManager.Waypoint wp : WaypointManager.forWorld(worldId.getWorldId())) {
                  if (!wp.shared() && name.equals(wp.name())) {
                     previousDeaths.add(wp);
                  }
               }

               while (previousDeaths.size() >= 5) {
                  WaypointManager.Waypoint oldest = previousDeaths.remove(0);
                  WaypointManager.remove(worldId.getWorldId(), oldest.id());
               }

               WaypointManager.add(worldId.getWorldId(), name, minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(), -7659488, false);
            }

            lastHealth = health;
         }
      } else {
         lastHealth = -1.0F;
         lastWorldId = null;
      }
   }
}
