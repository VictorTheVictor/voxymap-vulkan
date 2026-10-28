package dev.aell.voxymapaddon.client.map;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

public final class NetherRoofController {
   private static final String NETHER = "minecraft:the_nether";
   private static boolean cuttingSomething;

   private NetherRoofController() {
   }

   public static void updateViewContext(Minecraft minecraft, double viewX, double viewY, double viewZ, double blocksPerPixel, int viewportMinPixels) {
      if (minecraft != null && minecraft.level != null && "minecraft:the_nether".equals(minecraft.level.dimension().identifier().toString())) {
         Level level = minecraft.level;
         NetherRoofPolicy.Aperture aperture = NetherRoofPolicy.aperture(
            level.dimensionType().minY(), level.dimensionType().logicalHeight(), viewY, blocksPerPixel, viewportMinPixels
         );
         NetherRoofState.setAperture(viewX, viewZ, aperture.innerCutoff(), aperture.radius());
      } else {
         NetherRoofState.clearAperture();
      }
   }

   public static void tick(Minecraft minecraft) {
      if (minecraft != null && minecraft.level != null && minecraft.player != null) {
         Level level = minecraft.level;
         // «честная» игра без карты пещер: крышу Нижнего мира не срезаем
         boolean isNether = "minecraft:the_nether".equals(level.dimension().identifier().toString()) && ServerRules.cavesAllowed(true);
         float netherRoofCutoff = isNether ? NetherRoofPolicy.cutoff(level.dimensionType().minY(), level.dimensionType().logicalHeight()) : 1.0E8F;
         cuttingSomething = netherRoofCutoff != 1.0E8F;
         NetherRoofState.setUniformCutoff(netherRoofCutoff);
      } else {
         deactivate();
      }
   }

   public static boolean isActive() {
      return (VoxyMapCameraController.isActive() || WindowMapState.rendering()) && cuttingSomething;
   }

   static boolean isHiddenForMapPick(int x, int y, int z) {
      if (!cuttingSomething) {
         return false;
      } else {
         float global = NetherRoofState.uniformCutoff();
         if (global >= 1.0E8F) {
            return false;
         } else {
            float cutoff = global;
            float radius = NetherRoofState.apertureRadius();
            if (radius > 0.0F) {
               double distance = Math.hypot(x + 0.5 - NetherRoofState.apertureCenterX(), z + 0.5 - NetherRoofState.apertureCenterZ());
               double blend = smoothStep((distance - radius * 0.55) / (radius * 0.45));
               cutoff = (float)(NetherRoofState.apertureInnerCutoff() + (global - NetherRoofState.apertureInnerCutoff()) * blend);
            }

            return y >= cutoff;
         }
      }
   }

   private static double smoothStep(double value) {
      double clamped = Math.max(0.0, Math.min(1.0, value));
      return clamped * clamped * (3.0 - 2.0 * clamped);
   }

   public static void deactivate() {
      cuttingSomething = false;
      NetherRoofState.setUniformCutoff(1.0E8F);
      NetherRoofState.clearAperture();
   }
}
