package dev.aell.voxymapaddon.client.mixin;

import me.cortex.voxy.common.world.WorldEngine;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * SeedGen refines what sits nearest the middle of the screen first, which suits a player looking ahead. On the map the
 * whole screen matters equally, so visible sections are refined nearest-to-the-camera first instead.
 */
@Pseudo
@Mixin(targets = "mobius.voxyseedgen.voxy.RenderDetail", remap = false)
public abstract class SeedGenPriorityMixin {
   @Shadow
   static boolean boxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
      throw new AssertionError();
   }

   @Shadow
   static double distanceToBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
      throw new AssertionError();
   }

   @Inject(method = "priority", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$nearestFirst(long position, int minY, int maxY, CallbackInfoReturnable<Double> cir) {
      if (!VoxyMapCameraController.isActive()) return;
      int level = WorldEngine.getLevel(position);
      int size = 32 << level;
      double x = (double) WorldEngine.getX(position) * size;
      double z = (double) WorldEngine.getZ(position) * size;
      if (!boxVisible(x, minY, z, x + size, maxY, z + size)) {
         cir.setReturnValue(Double.POSITIVE_INFINITY);
      } else {
         double d = distanceToBox(x, minY, z, x + size, maxY, z + size);
         cir.setReturnValue(Double.isFinite(d) ? Math.log1p(d) : 0.0);
      }
   }
}
