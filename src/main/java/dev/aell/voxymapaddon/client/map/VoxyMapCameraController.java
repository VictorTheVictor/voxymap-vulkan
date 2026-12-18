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

   public static void update(Minecraft minecraft, double centerX, double centerY, double centerZ, double yawRadians, double pitchControl, double blocksPerPixel) {
      if (minecraft != null && minecraft.level != null && minecraft.player != null) {
         boolean endDimension = "minecraft:the_end".equals(minecraft.level.dimension().identifier().toString());
         VoxyMapCameraController.Pose pose = pose(endDimension, centerX, centerY, centerZ, yawRadians, pitchControl, blocksPerPixel);
         cameraX = pose.x();
         cameraY = pose.y();
         cameraZ = pose.z();
         fov = pose.fov();
         VoxyMapCameraController.centerX = centerX;
         VoxyMapCameraController.centerY = centerY;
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
      float pitchDegrees = dev.aell.voxymapaddon.client.compat.Clamp.clamp((float)(18.0 + pitchControl * 42.0), 18.0F, 72.0F);
      float yawDegrees = (float)Math.toDegrees(yawRadians);
      // в фокусе можно подойти к игроку почти вплотную: угол обзора сужается до 0.1° (обычно не уже 1.5°)
      // (was 1.5° outside focus, which stopped the zoom at ~22 blocks across while the scale kept shrinking to 2 m)
      float minFov = 0.1F;
      double desiredRange = dev.aell.voxymapaddon.client.compat.Clamp.clamp(blocksPerPixel * 210.0, closeUp ? 0.5 : 6.0, 8192.0);
      double range;
      float poseFov;
      if (endDimension) {
         pitchDegrees = dev.aell.voxymapaddon.client.compat.Clamp.clamp((float)(30.0 + pitchControl * 32.0), 30.0F, 62.0F);
         range = Math.max(512.0, desiredRange);
         poseFov = dev.aell.voxymapaddon.client.compat.Clamp.clamp((float)(70.0 * desiredRange / range), minFov, 70.0F);
      } else {
         range = Math.max(1024.0, desiredRange);
         poseFov = dev.aell.voxymapaddon.client.compat.Clamp.clamp((float)(70.0 * desiredRange / range), minFov, 70.0F);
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
    * Ближняя плоскость отсечения для камеры карты. Камера висит от 1024 блоков от центра, а 24-битная глубина Voxy при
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
