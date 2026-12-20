package dev.aell.voxymapaddon.client.map;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

public final class VoxyMapCameraController {
   private static boolean active;
   private static double cameraX;
   private static double cameraY;
   private static double cameraZ;
   private static float cameraYaw;
   private static float cameraPitch;
   private static float fov;
   private static double centerX;
   private static double centerY;
   private static double centerZ;

   private VoxyMapCameraController() {
   }

   /** How far the map camera may stand from the point it looks at; Voxy's far plane is 48000 blocks. */
   public static final double MAX_RANGE = 40000.0;
   /** Top-down view: the lens the camera uses while it can still stand far enough away (degrees). */
   private static final double TOP_DOWN_FOV = 3.0;
   /** Top-down view: the camera stands at least this high above what it looks at, so relief barely leans. */
   private static final double TOP_DOWN_MIN_RANGE = 4000.0;
   /** 0: the tilted 3D view, 1: straight down with a telephoto lens (reads as an orthographic map). */
   private static double topDown;

   public static void topDown(double blend) {
      topDown = dev.aell.voxymapaddon.client.compat.Clamp.clamp(blend, 0.0, 1.0);
   }

   /** Share of the 2D/3D switch spent turning; the rest changes the lens. */
   private static final double PIVOT_SHARE = 0.75;

   private static double smooth(double x) {
      double t = Math.max(0.0, Math.min(1.0, x));
      return t * t * (3.0 - 2.0 * t);
   }

   public static double topDown() {
      return topDown;
   }

   /** Keep the camera out of the ground (off for flat 2D and for other worlds of a server, where Voxy has no data). */
   private static boolean collision = true;
   /** How far the camera is raised to stay above the ground, eased toward {@link #liftTarget}. */
   private static double lift;
   private static double liftTarget;
   /** Lowest camera height found by the last ground query, and where it was asked. */
   private static double floorY = Double.NEGATIVE_INFINITY;
   private static double floorX = Double.NaN;
   private static double floorZ = Double.NaN;
   private static double floorAskedY = Double.NaN;
   private static long liftNanos;

   public static void collision(boolean on) {
      collision = on;
      if (!on) {
         absorbLift();
      }
   }

   /** The map centre was just taken from where the camera really is (lift included): start over from no lift. */
   public static void absorbLift() {
      lift = 0.0;
      liftTarget = 0.0;
      floorY = Double.NEGATIVE_INFINITY;
      floorX = Double.NaN;
   }

   public static double lift() {
      return lift;
   }

   /** Ask (in the background) how low the camera may go here, and ease the lift toward that. */
   private static void updateLift(Minecraft minecraft, double camX, double camY, double camZ) {
      long now = System.nanoTime();
      double dt = liftNanos == 0L ? 0.016 : Math.min(0.1, (now - liftNanos) / 1.0E9);
      liftNanos = now;
      if (!collision) {
         lift = 0.0;
         return;
      }
      boolean moved = !(Math.abs(camX - floorX) < 0.5 && Math.abs(camZ - floorZ) < 0.5 && Math.abs(camY - floorAskedY) < 0.5);
      if (moved) {
         var query = VoxyMapPicker.cameraFloorAsync(camX, camY, camZ, minecraft.level.getMinY(), minecraft.level.getMinY() + minecraft.level.getHeight());
         if (query != null) {
            double ax = camX;
            double ay = camY;
            double az = camZ;
            query.thenAccept(found -> minecraft.execute(() -> {
               if (found != null) {
                  floorY = found;
                  floorX = ax;
                  floorZ = az;
                  floorAskedY = ay;
               }
            }));
         }
      }
      double target = Double.isFinite(floorY) ? Math.max(0.0, floorY - camY) : 0.0;
      if (dev.aell.voxymapaddon.client.debug.FrameProbe.ON && Math.abs(target - liftTarget) > 0.5) {
         dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.info("[probe] camera lift {} (camera y {}, floor {})", String.format("%.1f", target), String.format("%.1f", camY), String.format("%.1f", floorY));
      }
      liftTarget = target;
      // up quickly (no seeing through the ground), down gently
      double rate = liftTarget > lift ? 18.0 : 4.0;
      lift += (liftTarget - lift) * Math.min(1.0, dt * rate);
      if (Math.abs(lift - liftTarget) < 0.01) {
         lift = liftTarget;
      }
   }

   public static void update(Minecraft minecraft, double centerX, double centerY, double centerZ, double yawRadians, double pitchControl, double blocksPerPixel) {
      if (minecraft != null && minecraft.level != null && minecraft.player != null) {
         boolean endDimension = "minecraft:the_end".equals(minecraft.level.dimension().identifier().toString());
         VoxyMapCameraController.Pose pose = pose(endDimension, centerX, centerY, centerZ, yawRadians, pitchControl, blocksPerPixel, topDown);
         updateLift(minecraft, pose.x(), pose.y(), pose.z());
         // the whole view rises with the lift (camera and the point it looks at), so the picture keeps its angle
         cameraX = pose.x();
         cameraY = pose.y() + lift;
         cameraZ = pose.z();
         fov = pose.fov();
         VoxyMapCameraController.centerX = centerX;
         VoxyMapCameraController.centerY = centerY + lift;
         VoxyMapCameraController.centerZ = centerZ;
         cameraYaw = pose.yaw();
         cameraPitch = pose.pitch();
         active = true;
      } else {
         active = false;
         NetherRoofController.deactivate();
      }
   }

   public static VoxyMapCameraController.Pose pose(
      boolean endDimension, double centerX, double centerY, double centerZ, double yawRadians, double pitchControl, double blocksPerPixel
   ) {
      return pose(endDimension, centerX, centerY, centerZ, yawRadians, pitchControl, blocksPerPixel, 0.0);
   }

   public static VoxyMapCameraController.Pose pose(
      boolean endDimension, double centerX, double centerY, double centerZ, double yawRadians, double pitchControl, double blocksPerPixel, double topDown
   ) {
      float pitchDegrees = dev.aell.voxymapaddon.client.compat.Clamp.clamp((float)(18.0 + pitchControl * 42.0), 18.0F, 72.0F);
      float yawDegrees = (float)Math.toDegrees(yawRadians);
      // в фокусе можно подойти к игроку почти вплотную: угол обзора сужается до 0.1° (обычно не уже 1.5°)
      // (was 1.5° outside focus, which stopped the zoom at ~22 blocks across while the scale kept shrinking to 2 m)
      float minFov = 0.1F;
      // was capped at 8192 blocks, where the field of view had already reached 70°: zooming out further changed only
      // the scale readout
      double desiredRange = dev.aell.voxymapaddon.client.compat.Clamp.clamp(blocksPerPixel * 210.0, closeUp ? 0.5 : 6.0, MAX_RANGE);
      double range;
      float poseFov;
      // The camera really moves in when zooming, with a normal 70° lens. It used to stop 1024 blocks away (512 in the
      // End) and only narrow the lens below that, so under ~zoom 5 everything was seen through a telephoto from a
      // kilometre off: no visible perspective, and faces too close in depth for the depth buffer to tell apart.
      if (endDimension) {
         pitchDegrees = dev.aell.voxymapaddon.client.compat.Clamp.clamp((float)(30.0 + pitchControl * 32.0), 30.0F, 62.0F);
      }
      range = desiredRange;
      poseFov = 70.0F;

      if (topDown > 0.0) {
         // Straight down through a long lens: the same ground span fills the screen, seen from far enough away that
         // hills barely lean (an orthographic look). The blend moves the camera along a path in log distance so the
         // ground under the screen centre stays put while the view turns.
         double span = 2.0 * range * Math.tan(Math.toRadians(poseFov) * 0.5);
         double flatRange = dev.aell.voxymapaddon.client.compat.Clamp.clamp(span / (2.0 * Math.tan(Math.toRadians(TOP_DOWN_FOV) * 0.5)), TOP_DOWN_MIN_RANGE, MAX_RANGE);
         // first a pure pivot about the centre point (same distance and lens), then, already looking straight down,
         // the lens change: from above it only shrinks how much hills lean, so the turn reads as a pivot, not a flight
         // without the orthographic setting the top-down view keeps the 3D lens: the whole switch is the turn
         boolean ortho = VoxyMapSettings.ortho2D();
         double turn = ortho ? smooth(topDown / PIVOT_SHARE) : smooth(topDown);
         double lens = ortho ? smooth((topDown - PIVOT_SHARE) / (1.0 - PIVOT_SHARE)) : 0.0;
         double blendedRange = Math.exp(Math.log(range) + (Math.log(flatRange) - Math.log(range)) * lens);
         float blendedFov = (float)Math.toDegrees(2.0 * Math.atan(span / (2.0 * blendedRange)));
         range = blendedRange;
         poseFov = dev.aell.voxymapaddon.client.compat.Clamp.clamp(blendedFov, 0.02F, 80.0F);
         pitchDegrees = (float)(pitchDegrees + (90.0 - pitchDegrees) * turn);
      }

      double pitchRadians = Math.toRadians(pitchDegrees);
      double horizontalRange = Math.cos(pitchRadians) * range;
      double verticalRange = Math.sin(pitchRadians) * range;
      double forwardX = -Math.sin(yawRadians);
      double forwardZ = Math.cos(yawRadians);
      return new VoxyMapCameraController.Pose(
         centerX - forwardX * horizontalRange, centerY + verticalRange, centerZ - forwardZ * horizontalRange, yawDegrees, pitchDegrees, poseFov
      );
   }

   public static boolean isActive() {
      return active;
   }

   private static volatile boolean closeUp;

   /** Фокус на игроке: разрешить приближение почти вплотную. */
   public static void closeUp(boolean on) {
      closeUp = on;
   }

   /** Самое близкое приближение 3D-карты, блоков на точку экрана. */
   public static double minBlocksPerPixel() {
      return closeUp ? 0.01 : 0.03125;
   }

   public static double cameraX() {
      return cameraX;
   }

   public static double cameraY() {
      return cameraY;
   }

   public static double cameraZ() {
      return cameraZ;
   }

   public static double centerX() {
      return centerX;
   }

   public static double centerY() {
      return centerY;
   }

   public static double centerZ() {
      return centerZ;
   }

   public static float cameraYaw() {
      return cameraYaw;
   }

   public static float cameraPitch() {
      return cameraPitch;
   }

   public static float fov() {
      return fov;
   }

   /**
    * Ближняя плоскость отсечения для камеры карты. (Camera distance now follows the zoom; this was written when it
    * stayed 1024+ blocks away.) Камера висит от 1024 блоков от центра, а 24-битная глубина Voxy при
    * ближней плоскости 0.1 блока на таком расстоянии различает грани лишь через 1–5 блоков — они спорят и мигают при
    * движении камеры. Берём ~3% расстояния до центра, но не дальше зазора до верха мира (выше него рельефа нет).
    */
   public static float depthNear() {
      double dx = cameraX - centerX;
      double dy = cameraY - centerY;
      double dz = cameraZ - centerZ;
      double near = Math.sqrt(dx * dx + dy * dy + dz * dz) * 0.03;
      Minecraft mc = Minecraft.getInstance();
      double top = mc.level != null ? mc.level.getMaxY() : 320.0;
      double gap = cameraY - top;
      near = Math.min(near, gap > 0.0 ? Math.max(4.0, gap * 0.6) : 4.0);
      return (float)dev.aell.voxymapaddon.client.compat.Clamp.clamp(near, 0.1, 1024.0);
   }

   public static void deactivate() {
      active = false;
      NetherRoofController.deactivate();
   }

   public record Pose(double x, double y, double z, float yaw, float pitch, float fov) {
   }
}
