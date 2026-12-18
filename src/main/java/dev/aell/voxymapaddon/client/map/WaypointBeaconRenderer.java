package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.world.phys.Vec3;

public final class WaypointBeaconRenderer {
   private static final int BEAM_HEIGHT = 1024;
   private static final double MAX_RENDER_DISTANCE_SQ = 262144.0;
   private static boolean warnedOnce = false;

   private WaypointBeaconRenderer() {
   }

   public static void register() {
      // 26.4: после прозрачных фич контекст — это проход рендера без PoseStack; лучи отдаём при сборе, как метки
      LevelRenderEvents.COLLECT_SUBMITS.register(WaypointBeaconRenderer::render);
   }

   private static void render(LevelSubmitContext context) {
      try {
         renderBeams(context);
      } catch (RuntimeException var2) {
         if (!warnedOnce) {
            warnedOnce = true;
            VoxyMapClient.LOGGER.warn("[VoxyMap] Failed to render waypoint beacons in the world", var2);
         }
      }
   }

   private static void renderBeams(LevelSubmitContext context) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.level != null
         && minecraft.player != null
         && VoxyMapSettings.waypointsEnabled()
         && VoxyMapSettings.waypointBeams()
         && !VoxyMapCameraController.isActive()) {
         dev.aell.voxymapaddon.client.bobby.WorldId identifier = dev.aell.voxymapaddon.client.bobby.WorldId.of(minecraft.level);
         String worldId = identifier == null ? null : identifier.getWorldId();
         if (worldId != null) {
            Camera camera = minecraft.gameRenderer.mainCamera();
            Vec3 cameraPos = camera.position();
            PoseStack poseStack = context.poseStack();
            SubmitNodeCollector collector = context.submitNodeCollector();
            float animationTime = (float)Math.floorMod(minecraft.level.getGameTime(), 40L) + minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            VoxyMapSettings.WaypointRange range = VoxyMapSettings.waypointRange();
            double maxDistanceSq = range.unlimited() ? 262144.0 : Math.min(262144.0, (double)range.blocks() * range.blocks());

            for (WaypointManager.Waypoint waypoint : WaypointManager.visibleForWorld(worldId, WaypointDisplay.Surface.WORLD)) {
               double dx = waypoint.x() - cameraPos.x;
               double dy = waypoint.y() - cameraPos.y;
               double dz = waypoint.z() - cameraPos.z;
               if (!(dx * dx + dy * dy + dz * dz > maxDistanceSq) && !MapMarks.isMark(waypoint.id())) {
                  int color = 0xFF000000 | waypoint.color() & 16777215;
                  poseStack.pushPose();
                  poseStack.translate(dx, dy, dz);
                  BeaconRenderer.submitBeaconBeam(poseStack, collector, BeaconRenderer.BEAM_LOCATION, 1.0F, animationTime, 0, 1024, color, 0.2F, 0.25F);
                  poseStack.popPose();
               }
            }
         }
      }
   }
}
