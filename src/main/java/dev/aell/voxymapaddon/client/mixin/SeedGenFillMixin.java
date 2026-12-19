package dev.aell.voxymapaddon.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Voxy SeedGen pauses its extended-ring fill and its near-field detail work while the player looks through a spyglass.
 * The map's narrow projection reads the same way, which left bands of distant terrain unfilled while the map was open.
 * Here the map never counts as a spyglass; view-driven refinement (in CoarseFill) still sees the zoom.
 */
@Pseudo
@Mixin(targets = "mobius.voxyseedgen.voxy.SeedFill", remap = false)
public abstract class SeedGenFillMixin {
   @ModifyExpressionValue(
      method = {"keepUpInner", "lambda$keepUpInner$0", "work", "prepareOneDetail"},
      at = @At(value = "INVOKE", target = "Lmobius/voxyseedgen/voxy/ViewDetail;zoomed()Z"),
      require = 0
   )
   private boolean voxymapaddon$mapIsNoSpyglass(boolean zoomed) {
      return zoomed && !VoxyMapCameraController.isActive();
   }
}
