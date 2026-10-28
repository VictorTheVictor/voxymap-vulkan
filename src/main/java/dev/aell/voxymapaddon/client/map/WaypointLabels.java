package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.gui.WaypointIcons;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class WaypointLabels {
   private static final double AIM_RADIUS_PIXELS = 48.0;
   private static final double MIN_DISTANCE_BLOCKS = 2.0;
   private static final double ANCHOR_HEIGHT_BLOCKS = 1.0;
   private static final double PRECISION_DISTANCE = 1000.0;
   private static final float SCREEN_MARGIN_NDC = 1.02F;
   private static final int LABEL_BACKGROUND_RGB = 198932;
   private static final int LABEL_HEIGHT = 22;
   private static final int LABEL_HEIGHT_NAME_ONLY = 13;
   private static final double FADE_START = 0.8;
   private static final int MAX_LABEL_LIFTS = 3;
   private static final int NAME_COLOR = -1;
   private static final int DISTANCE_COLOR = -4667431;

   private WaypointLabels() {
   }

   public static void extract(GuiGraphicsExtractor g, Minecraft minecraft) {
      VoxyMapSettings.WaypointLabelMode mode = VoxyMapSettings.waypointLabelMode();
      if (mode != VoxyMapSettings.WaypointLabelMode.OFF
         && VoxyMapSettings.waypointsEnabled()
         && minecraft.level != null
         && minecraft.player != null
         && !minecraft.gui.hud.isHidden()
         && !VoxyMapCameraController.isActive()
         && !MinimapRenderer.hiddenByScreen(minecraft)) {
         String worldId = MinimapRenderer.currentWorldId(minecraft);
         if (worldId != null) {
            List<WaypointLabels.Candidate> waypoints = new ArrayList<>();

            for (DimensionLinks.Foreign foreign : DimensionLinks.foreignWaypoints(minecraft)) {
               if (WaypointPrefs.shownOn(foreign.original().id(), WaypointDisplay.Surface.WORLD)) {
                  waypoints.add(new WaypointLabels.Candidate(foreign.local(), dimensionName(foreign.source())));
               }
            }

            for (WaypointManager.Waypoint waypoint : WaypointManager.visibleForWorld(worldId, WaypointDisplay.Surface.WORLD)) {
               // у меток разметки карт в мире — только голограмма блока (MapMarkRenderer)
               if (!MapMarks.isMark(waypoint.id())) {
                  waypoints.add(new WaypointLabels.Candidate(waypoint, null));
               }
            }

            if (!waypoints.isEmpty()) {
               Camera camera = minecraft.gameRenderer.mainCamera();
               Vec3 cameraPos = camera.position();
               Matrix4f viewProjection = camera.getViewRotationProjectionMatrix(new Matrix4f());
               VoxyMapSettings.WaypointRange range = VoxyMapSettings.waypointRange();
               WaypointLabels.Look look = new WaypointLabels.Look(
                  VoxyMapSettings.waypointIconSize().pixels(),
                  VoxyMapSettings.waypointLabelStyle(),
                  VoxyMapSettings.waypointLabelScale().scale(),
                  VoxyMapSettings.waypointDistanceShown()
               );
               int width = g.guiWidth();
               int height = g.guiHeight();
               List<WaypointLabels.Projected> projected = new ArrayList<>();

               for (WaypointLabels.Candidate candidate : waypoints) {
                  WaypointManager.Waypoint waypoint = candidate.waypoint();
                  double dx = waypoint.x() - cameraPos.x;
                  double dy = waypoint.y() + 1.0 - cameraPos.y;
                  double dz = waypoint.z() - cameraPos.z;
                  double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                  float fade = fade(distance, range.blocks());
                  if (!(distance < 2.0) && !(fade <= 0.0F)) {
                     double shrink = distance > 1000.0 ? 1000.0 / distance : 1.0;
                     Vector4f clip = new Vector4f((float)(dx * shrink), (float)(dy * shrink), (float)(dz * shrink), 1.0F).mul(viewProjection);
                     if (!(clip.w <= 0.05F)) {
                        float ndcX = clip.x / clip.w;
                        float ndcY = clip.y / clip.w;
                        if (!(Math.abs(ndcX) > 1.02F) && !(Math.abs(ndcY) > 1.02F)) {
                           projected.add(
                              new WaypointLabels.Projected(
                                 waypoint, (ndcX + 1.0F) * 0.5F * width, (1.0F - ndcY) * 0.5F * height, distance, candidate.dimension(), fade
                              )
                           );
                        }
                     }
                  }
               }

               if (!projected.isEmpty()) {
                  projected.sort(Comparator.comparingDouble(WaypointLabels.Projected::distance).reversed());
                  WaypointLabels.Projected aimed = mode == VoxyMapSettings.WaypointLabelMode.AIMING
                     ? aimedAt(projected, width / 2.0, height / 2.0, 48.0)
                     : null;
                  Font font = minecraft.font;

                  for (WaypointLabels.Projected point : projected) {
                     int alpha = point.dimension() == null ? 255 : 153;
                     WaypointIcons.drawCentered(
                        g,
                        font,
                        Math.round(point.x()),
                        Math.round(point.y()),
                        look.iconSize(),
                        point.waypoint().color(),
                        point.waypoint().initial(),
                        Math.round(alpha * point.fade())
                     );
                  }

                  if (mode == VoxyMapSettings.WaypointLabelMode.ALWAYS) {
                     List<WaypointLabels.Projected> byPriority = new ArrayList<>(projected);
                     byPriority.sort(Comparator.comparingDouble(WaypointLabels.Projected::distance));
                     List<WaypointLabels.Box> placed = new ArrayList<>();

                     for (WaypointLabels.Projected point : byPriority) {
                        WaypointLabels.Box wanted = labelBox(font, point, width, look);
                        Integer lift = liftToFit(placed, wanted, wanted.bottom() - wanted.top() + 2, 3);
                        if (lift != null) {
                           WaypointLabels.Box box = wanted.lifted(lift);
                           placed.add(box);
                           drawLabel(g, font, point, box, look);
                        }
                     }
                  }

                  if (aimed != null) {
                     drawLabel(g, font, aimed, labelBox(font, aimed, width, look), look);
                  }
               }
            }
         }
      }
   }

   static float fade(double distance, int range) {
      if (range <= 0) {
         return 1.0F;
      } else {
         double start = range * 0.8;
         return distance <= start ? 1.0F : (float)Math.max(0.0, (range - distance) / (range - start));
      }
   }

   static WaypointLabels.Projected aimedAt(List<WaypointLabels.Projected> projected, double centerX, double centerY, double radius) {
      WaypointLabels.Projected best = null;
      double bestDistance = radius * radius;

      for (WaypointLabels.Projected point : projected) {
         double dx = point.x() - centerX;
         double dy = point.y() - centerY;
         double screenDistance = dx * dx + dy * dy;
         if (screenDistance <= bestDistance) {
            bestDistance = screenDistance;
            best = point;
         }
      }

      return best;
   }

   static Integer liftToFit(List<WaypointLabels.Box> placed, WaypointLabels.Box wanted, int step, int maxLifts) {
      for (int attempt = 0; attempt <= maxLifts; attempt++) {
         WaypointLabels.Box candidate = wanted.lifted(attempt * step);
         boolean free = true;

         for (WaypointLabels.Box box : placed) {
            if (box.overlaps(candidate)) {
               free = false;
               break;
            }
         }

         if (free) {
            return attempt * step;
         }
      }

      return null;
   }

   private static String distanceLine(WaypointLabels.Projected point) {
      return point.dimension() == null ? distanceText(point.distance()) : distanceText(point.distance()) + " · " + point.dimension();
   }

   private static int labelWidth(Font font, WaypointLabels.Projected point, WaypointLabels.Look look) {
      int textWidth = font.width(point.waypoint().name());
      if (look.distanceShown()) {
         textWidth = Math.max(textWidth, font.width(distanceLine(point)));
      }

      return textWidth + 8;
   }

   private static WaypointLabels.Box labelBox(Font font, WaypointLabels.Projected point, int screenWidth, WaypointLabels.Look look) {
      int boxWidth = (int)Math.ceil(labelWidth(font, point, look) * look.scale());
      int boxHeight = (int)Math.ceil(look.labelHeight() * look.scale());
      int centerX = Math.round(point.x());
      int left = Math.max(2, Math.min(screenWidth - boxWidth - 2, centerX - boxWidth / 2));
      int bottom = Math.round(point.y()) - look.iconSize() / 2 - 3;
      return new WaypointLabels.Box(left, bottom - boxHeight, left + boxWidth, bottom);
   }

   private static void drawLabel(GuiGraphicsExtractor g, Font font, WaypointLabels.Projected point, WaypointLabels.Box box, WaypointLabels.Look look) {
      int alpha = Math.round(255.0F * point.fade());
      int width = labelWidth(font, point, look);
      int height = look.labelHeight();
      g.pose().pushMatrix();
      g.pose().translate(box.left(), box.top());
      g.pose().scale(look.scale(), look.scale());
      int backgroundAlpha = look.style().backgroundAlpha() * alpha / 255;
      if (dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla()) {
         // ваниль: как ник над игроком, фон по настройке доступности
         int plate = Minecraft.getInstance().options.getBackgroundColor(0.25F);
         g.fill(0, 0, width, height, withAlpha(plate, (plate >>> 24) * alpha / 255));
      } else if (backgroundAlpha > 0) {
         g.fill(0, 0, width, height, backgroundAlpha << 24 | 198932);
      }

      g.fill(0, height - 1, width, height, alpha << 24 | point.waypoint().color() & 16777215);
      g.centeredText(font, point.waypoint().name(), width / 2, 3, withAlpha(-1, alpha));
      if (look.distanceShown()) {
         g.centeredText(font, distanceLine(point), width / 2, 12, withAlpha(-4667431, alpha));
      }

      g.pose().popMatrix();
   }

   private static int withAlpha(int argb, int alpha) {
      return alpha << 24 | argb & 16777215;
   }

   public static String dimensionName(WaypointText.Dimension dimension) {
      return Component.translatable(switch (dimension) {
         case NETHER -> "screen.voxymapaddon.waypoints.tag.from_nether";
         case END -> "screen.voxymapaddon.waypoints.tag.from_end";
         case OVERWORLD -> "screen.voxymapaddon.waypoints.tag.from_overworld";
      }).getString();
   }

   public static String distanceText(double blocks) {
      return WaypointText.useKilometres(blocks)
         ? Component.translatable("overlay.voxymapaddon.waypoint.distance_km", new Object[]{WaypointText.kilometres(blocks)}).getString()
         : Component.translatable("screen.voxymapaddon.waypoints.distance", new Object[]{Math.round(blocks)}).getString();
   }

   record Box(int left, int top, int right, int bottom) {
      boolean overlaps(WaypointLabels.Box other) {
         return this.left < other.right && other.left < this.right && this.top < other.bottom && other.top < this.bottom;
      }

      WaypointLabels.Box lifted(int amount) {
         return new WaypointLabels.Box(this.left, this.top - amount, this.right, this.bottom - amount);
      }
   }

   private record Candidate(WaypointManager.Waypoint waypoint, String dimension) {
   }

   private record Look(int iconSize, VoxyMapSettings.WaypointLabelStyle style, float scale, boolean distanceShown) {
      int labelHeight() {
         return this.distanceShown ? 22 : 13;
      }
   }

   record Projected(WaypointManager.Waypoint waypoint, float x, float y, double distance, String dimension, float fade) {
      Projected(WaypointManager.Waypoint waypoint, float x, float y, double distance) {
         this(waypoint, x, y, distance, null, 1.0F);
      }
   }
}
