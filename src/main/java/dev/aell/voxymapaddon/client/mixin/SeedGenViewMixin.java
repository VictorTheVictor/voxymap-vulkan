package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Voxy SeedGen records the view Voxy draws with to decide what to refine first. While the 3D map is open the view
 * Voxy traverses with is the map camera, which is what should drive refinement (zooming the map in asks for detail
 * there). The player's own camera keeps reporting a normal field of view every frame, which would overwrite the map's
 * projection and hide the zoom, so those reports are ignored while the map is open. See {@link SeedGenFillMixin} for
 * the parts of the fill that must not treat the map's zoom as a spyglass.
 */
@Pseudo
@Mixin(targets = "mobius.voxyseedgen.voxy.RenderDetail", remap = false)
public abstract class SeedGenViewMixin {
   @Inject(method = "camera", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$keepMapCamera(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) ci.cancel();
   }

   @Inject(method = "capture", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$keepMapFov(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) ci.cancel();
   }
}
