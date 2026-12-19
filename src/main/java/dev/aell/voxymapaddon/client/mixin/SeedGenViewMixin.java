package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Voxy SeedGen records the view Voxy draws with (camera, direction, projection) to decide what to generate first, and
 * reads a narrower-than-normal projection as the player zooming in (a spyglass). The 3D map draws from a camera
 * kilometres away with a very narrow field of view, so while it was open SeedGen paused its extended-ring fill and
 * only refined what the map camera pointed at, leaving gaps between the near terrain and the far rings. While the map
 * is open SeedGen keeps the player's own last view.
 */
@Pseudo
@Mixin(targets = "mobius.voxyseedgen.voxy.RenderDetail", remap = false)
public abstract class SeedGenViewMixin {
   @Inject(method = "frustum", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$keepPlayerFrustum(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) ci.cancel();
   }

   @Inject(method = "viewport", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$keepPlayerViewport(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) ci.cancel();
   }

   @Inject(method = "camera", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$keepPlayerCamera(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) ci.cancel();
   }

   @Inject(method = "capture", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$keepPlayerFov(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) ci.cancel();
   }
}
