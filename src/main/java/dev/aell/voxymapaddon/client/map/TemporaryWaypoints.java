package dev.aell.voxymapaddon.client.map;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;

public final class TemporaryWaypoints {
   private static final double REACH_BLOCKS = 512.0;
   private static final int COLOR = -14003;

   private TemporaryWaypoints() {
   }

   public static Vec3 lookTarget(Minecraft minecraft) {
      Player player = minecraft.player;
      if (player != null && minecraft.level != null) {
         Vec3 eye = player.getEyePosition();
         Vec3 end = eye.add(player.getViewVector(1.0F).scale(512.0));
         BlockHitResult hit = minecraft.level.clip(new ClipContext(eye, end, Block.OUTLINE, Fluid.ANY, player));
         return hit.getType() != Type.BLOCK ? null : Vec3.atBottomCenterOf(hit.getBlockPos().above());
      } else {
         return null;
      }
   }

   public static void placeAtLookTarget(Minecraft minecraft) {
      String worldId = MinimapRenderer.currentWorldId(minecraft);
      Vec3 target = lookTarget(minecraft);
      if (worldId != null) {
         if (target == null) {
            minecraft.gui.hud.setOverlayMessage(Component.translatable("message.voxymapaddon.waypoint.nothing_in_sight"), false);
         } else {
            if (place(worldId, target.x, target.y, target.z) != null) {
               minecraft.gui
                  .hud
                  .setOverlayMessage(
                     Component.translatable(
                        "message.voxymapaddon.waypoint.temporary_placed",
                        new Object[]{(int)Math.floor(target.x), (int)Math.floor(target.y), (int)Math.floor(target.z)}
                     ),
                     false
                  );
            }
         }
      }
   }

   public static WaypointManager.Waypoint place(String worldId, double x, double y, double z) {
      String name = Component.translatable("screen.voxymapaddon.waypoint.temporary_name").getString();
      return WaypointManager.addTemporary(worldId, name, x, y, z, -14003);
   }

   public static void tick(Minecraft minecraft) {
      if (minecraft.player != null) {
         String worldId = MinimapRenderer.currentWorldId(minecraft);
         if (worldId != null) {
            List<WaypointManager.Waypoint> arrived = WaypointManager.removeArrived(worldId, minecraft.player.getX(), minecraft.player.getZ());
            if (!arrived.isEmpty()) {
               minecraft.gui.hud.setOverlayMessage(Component.translatable("message.voxymapaddon.waypoint.arrived", new Object[]{arrived.getFirst().name()}), false);
            }
         }
      }
   }
}
